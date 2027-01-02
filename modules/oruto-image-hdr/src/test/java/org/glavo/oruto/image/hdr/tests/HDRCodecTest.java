package org.glavo.oruto.image.hdr.tests;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.hdr.HDRImageCodecProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;
import static org.junit.jupiter.api.Assertions.*;

/// Unit and malformed-input tests for the pure-Java Radiance HDR (RGBE and XYZE) codec.
@NotNullByDefault
class HDRCodecTest {
    /// Default codec registry discovering {@link HDRImageCodecProvider}.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    /// Reads one binary16 channel from an {@link PixelFormat#RGBA16_FLOAT} buffer.
    private static float readHalf(PixelBuffer buffer, int x, int y, int channel) {
        long offset = buffer.rowOffset(y) + (long) x * 8L + (long) channel * 2L;
        return Float.float16ToFloat(buffer.segment().get(JAVA_SHORT_UNALIGNED, offset));
    }

    /// Writes one binary16 RGBA pixel into an {@link PixelFormat#RGBA16_FLOAT} buffer.
    private static void writeHalfPixel(PixelBuffer buffer, int x, int y, float r, float g, float b, float a) {
        long offset = buffer.rowOffset(y) + (long) x * 8L;
        buffer.segment().set(JAVA_SHORT_UNALIGNED, offset, Float.floatToFloat16(r));
        buffer.segment().set(JAVA_SHORT_UNALIGNED, offset + 2, Float.floatToFloat16(g));
        buffer.segment().set(JAVA_SHORT_UNALIGNED, offset + 4, Float.floatToFloat16(b));
        buffer.segment().set(JAVA_SHORT_UNALIGNED, offset + 6, Float.floatToFloat16(a));
    }

    /// Encodes a float RGB tuple into a 4-byte RGBE array matching standard Radiance scaling.
    private static byte[] rgbe(float r, float g, float b) {
        float max = Math.max(r, Math.max(g, b));
        if (max < 1e-32f) {
            return new byte[]{0, 0, 0, 0};
        }
        int exponent = Math.getExponent(max) + 1;
        float scale = Math.scalb(1.0f, 8 - exponent);
        return new byte[]{
                (byte) Math.min(255, (int) (r * scale + 0.5f)),
                (byte) Math.min(255, (int) (g * scale + 0.5f)),
                (byte) Math.min(255, (int) (b * scale + 0.5f)),
                (byte) (exponent + 128)
        };
    }

    /// Concatenates an ASCII header string and raw scanline bytes.
    private static MemorySegment buildHDR(String header, byte[] pixels) {
        byte[] head = header.getBytes(StandardCharsets.US_ASCII);
        byte[] combined = new byte[head.length + pixels.length];
        System.arraycopy(head, 0, combined, 0, head.length);
        System.arraycopy(pixels, 0, combined, head.length, pixels.length);
        return MemorySegment.ofArray(combined);
    }

    /// Asserts two linear HDR values match within RGBE quantization tolerance.
    private static void assertHDRClose(float expected, float actual, String label) {
        if (expected == 0.0f) {
            assertEquals(0.0f, actual, 0.0f, label);
        } else {
            float tol = Math.max(1e-4f, Math.abs(expected) * 0.015f);
            assertEquals(expected, actual, tol, label);
        }
    }

    /// Verifies ServiceLoader discovery and priority registration for {@link HDRImageCodecProvider}.
    @Test
    void providerDiscoveryAndPriority() {
        var provider = new HDRImageCodecProvider();
        assertEquals("hdr", provider.id());
        assertEquals(100, provider.priority());
        assertEquals(1, provider.decoders().size());
        assertEquals(1, provider.encoders().size());

        var radiancePrefix = MemorySegment.ofArray("#?RADIANCE".getBytes(StandardCharsets.US_ASCII));
        var rgbePrefix = MemorySegment.ofArray("#?RGBE".getBytes(StandardCharsets.US_ASCII));
        assertEquals(ImageFormat.HDR, CODECS.probe(radiancePrefix));
        assertEquals(ImageFormat.HDR, CODECS.probe(rgbePrefix));
        assertNull(CODECS.probe(MemorySegment.ofArray("#?RAD".getBytes(StandardCharsets.US_ASCII))));
    }

    /// Round-trips HDR linear values across {@code 0.001..500.0} using uncompressed RGBE ({@code width = 4}).
    @Test
    void roundTripUncompressedNarrow() {
        float[] samples = {0.0f, 0.001f, 0.18f, 1.0f, 12.5f, 128.0f, 500.0f, 2.5f};
        try (var src = PixelBuffer.allocateHeap(4, 2, PixelFormat.RGBA16_FLOAT,
                AlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB)) {
            for (int y = 0; y < 2; y++) {
                for (int x = 0; x < 4; x++) {
                    float v = samples[y * 4 + x];
                    writeHalfPixel(src, x, y, v, v, v, 1.0f);
                }
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.HDR, src, EncodeOptions.defaults());
            assertEquals(ImageFormat.HDR, CODECS.probe(encoded));
            try (var decoded = CODECS.decode(encoded)) {
                assertEquals(4, decoded.width());
                assertEquals(2, decoded.height());
                assertEquals(PixelFormat.RGBA16_FLOAT, decoded.pixelFormat());
                assertEquals(ColorSpace.EXTENDED_LINEAR_SRGB, decoded.colorSpace());
                assertEquals(AlphaMode.OPAQUE, decoded.alphaMode());
                for (int y = 0; y < 2; y++) {
                    for (int x = 0; x < 4; x++) {
                        float expected = samples[y * 4 + x];
                        assertHDRClose(expected, readHalf(decoded, x, y, 0), "r(" + x + "," + y + ")");
                        assertHDRClose(expected, readHalf(decoded, x, y, 1), "g(" + x + "," + y + ")");
                        assertHDRClose(expected, readHalf(decoded, x, y, 2), "b(" + x + "," + y + ")");
                        assertEquals(1.0f, readHalf(decoded, x, y, 3), 0.0f);
                    }
                }
            }
        }
    }

    /// Round-trips HDR linear values across {@code 0.001..500.0} using adaptive new RLE ({@code width = 32})
    /// mixing constant runs and varying literal runs.
    @Test
    void roundTripAdaptiveNewRLEWide() {
        float[] palette = {0.0f, 0.001f, 0.18f, 1.0f, 12.5f, 128.0f, 500.0f};
        try (var src = PixelBuffer.allocateHeap(32, 2, PixelFormat.RGBA16_FLOAT,
                AlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB)) {
            for (int x = 0; x < 32; x++) {
                // Row 0: long constant runs to trigger RLE runs.
                float r0 = x < 16 ? 12.5f : 500.0f;
                writeHalfPixel(src, x, 0, r0, r0, r0, 1.0f);
                // Row 1: varying literal sequence spanning the full HDR range.
                float v = palette[x % palette.length];
                float b = palette[(x + 3) % palette.length];
                writeHalfPixel(src, x, 1, v, v * 0.5f, b, 1.0f);
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.HDR, src, EncodeOptions.defaults());
            try (var decoded = CODECS.decode(encoded)) {
                assertEquals(32, decoded.width());
                assertEquals(2, decoded.height());
                assertEquals(PixelFormat.RGBA16_FLOAT, decoded.pixelFormat());
                assertEquals(ColorSpace.EXTENDED_LINEAR_SRGB, decoded.colorSpace());
                for (int x = 0; x < 32; x++) {
                    float r0 = x < 16 ? 12.5f : 500.0f;
                    assertHDRClose(r0, readHalf(decoded, x, 0, 0), "row0 r x=" + x);
                    assertHDRClose(r0, readHalf(decoded, x, 0, 1), "row0 g x=" + x);
                    assertHDRClose(r0, readHalf(decoded, x, 0, 2), "row0 b x=" + x);

                    float srcR = readHalf(src, x, 1, 0);
                    float srcG = readHalf(src, x, 1, 1);
                    float srcB = readHalf(src, x, 1, 2);
                    float max = Math.max(srcR, Math.max(srcG, srcB));
                    float sharedTol = Math.max(1e-4f, max * 0.015f);
                    assertEquals(srcR, readHalf(decoded, x, 1, 0), sharedTol, "row1 r x=" + x);
                    assertEquals(srcG, readHalf(decoded, x, 1, 1), sharedTol, "row1 g x=" + x);
                    assertEquals(srcB, readHalf(decoded, x, 1, 2), sharedTol, "row1 b x=" + x);
                    assertEquals(1.0f, readHalf(decoded, x, 1, 3), 0.0f);
                }
            }
        }
    }

    /// Decodes a hand-crafted legacy flat RLE scanline including a multi-byte shifted repeat count.
    @Test
    void decodeLegacyFlatRLEAndMultiByteShift() {
        int width = 260;
        var out = new ByteArrayOutputStream();
        byte[] red = rgbe(4.0f, 0.0f, 0.0f);
        byte[] blue = rgbe(0.0f, 0.0f, 2.0f);
        // Pixel 0: red, followed by 258 repeats via (1,1,1,2) + (1,1,1,1) => 2 + (1 << 8) = 258.
        out.writeBytes(red);
        out.writeBytes(new byte[]{1, 1, 1, 2});
        out.writeBytes(new byte[]{1, 1, 1, 1});
        // Pixel 259: blue.
        out.writeBytes(blue);

        var data = buildHDR("#?RGBE\r\nFORMAT=32-bit_rle_rgbe\r\n\r\n-Y 1 +X " + width + "\r\n", out.toByteArray());
        try (var decoded = CODECS.decode(data)) {
            assertEquals(width, decoded.width());
            assertEquals(1, decoded.height());
            for (int x = 0; x < 259; x++) {
                assertHDRClose(4.0f, readHalf(decoded, x, 0, 0), "red x=" + x);
                assertEquals(0.0f, readHalf(decoded, x, 0, 1), 0.0f);
                assertEquals(0.0f, readHalf(decoded, x, 0, 2), 0.0f);
            }
            assertEquals(0.0f, readHalf(decoded, 259, 0, 0), 0.0f);
            assertEquals(0.0f, readHalf(decoded, 259, 0, 1), 0.0f);
            assertHDRClose(2.0f, readHalf(decoded, 259, 0, 2), "blue x=259");
        }
    }

    /// Verifies single and cumulative multiplicative {@code EXPOSURE} header scaling.
    @Test
    void decodeExposureScaling() {
        byte[] one = rgbe(1.0f, 1.0f, 1.0f);
        byte[] two = rgbe(2.0f, 2.0f, 2.0f);
        var payload = new byte[]{one[0], one[1], one[2], one[3], two[0], two[1], two[2], two[3]};

        var single = buildHDR("#?RADIANCE\n# comment\nFORMAT=32-bit_rle_rgbe\nEXPOSURE=2.0\n\n-Y 1 +X 2\n", payload);
        try (var decoded = CODECS.decode(single)) {
            assertHDRClose(0.5f, readHalf(decoded, 0, 0, 0), "1.0 / 2.0");
            assertHDRClose(1.0f, readHalf(decoded, 1, 0, 0), "2.0 / 2.0");
        }

        var chained = buildHDR(
                "#?RADIANCE\nFORMAT=32-bit_rle_rgbe\nEXPOSURE=2.0\nEXPOSURE=0.5\n\n-Y 1 +X 2\n", payload);
        try (var decoded = CODECS.decode(chained)) {
            assertHDRClose(1.0f, readHalf(decoded, 0, 0, 0), "1.0 / (2.0 * 0.5)");
            assertHDRClose(2.0f, readHalf(decoded, 1, 0, 0), "2.0 / (2.0 * 0.5)");
        }
    }

    /// Decodes a {@code FORMAT=32-bit_rle_xyze} D65 white pixel and verifies linear sRGB conversion.
    @Test
    void decodeXYZE() {
        byte[] d65White = rgbe(0.95047f, 1.0f, 1.08883f);
        var data = buildHDR(
                "#?RADIANCE\nFORMAT=32-bit_rle_xyze\nGAMMA=1.0\n\n-Y 1 +X 1\n", d65White);
        try (var decoded = CODECS.decode(data)) {
            assertHDRClose(1.0f, readHalf(decoded, 0, 0, 0), "D65 R");
            assertHDRClose(1.0f, readHalf(decoded, 0, 0, 1), "D65 G");
            assertHDRClose(1.0f, readHalf(decoded, 0, 0, 2), "D65 B");
            assertEquals(1.0f, readHalf(decoded, 0, 0, 3), 0.0f);
        }
    }

    /// Verifies {@code +Y H -X W} orientation handling with {@code applyOrientation = true} and {@code false}.
    @Test
    void decodeOrientationFlipped() {
        byte[] p0 = rgbe(1.0f, 0.0f, 0.0f);
        byte[] p1 = rgbe(2.0f, 0.0f, 0.0f);
        byte[] p2 = rgbe(4.0f, 0.0f, 0.0f);
        byte[] p3 = rgbe(8.0f, 0.0f, 0.0f);
        byte[] payload = {
                p0[0], p0[1], p0[2], p0[3], p1[0], p1[1], p1[2], p1[3],
                p2[0], p2[1], p2[2], p2[3], p3[0], p3[1], p3[2], p3[3]
        };
        var data = buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n+Y 2 -X 2\n", payload);

        var rawOptions = DecodeOptions.builder().applyOrientation(false).build();
        try (var session = CODECS.open(data, rawOptions);
             var frame = Objects.requireNonNull(session.decodeNextFrame())) {
            assertEquals(ImageOrientation.ROTATE_180, session.header().orientation());
            assertHDRClose(1.0f, readHalf(frame.pixels(), 0, 0, 0), "raw (0,0)");
            assertHDRClose(8.0f, readHalf(frame.pixels(), 1, 1, 0), "raw (1,1)");
        }

        try (var oriented = CODECS.decode(data, DecodeOptions.builder().applyOrientation(true).build())) {
            assertHDRClose(8.0f, readHalf(oriented, 0, 0, 0), "oriented (0,0)");
            assertHDRClose(4.0f, readHalf(oriented, 1, 0, 0), "oriented (1,0)");
            assertHDRClose(2.0f, readHalf(oriented, 0, 1, 0), "oriented (0,1)");
            assertHDRClose(1.0f, readHalf(oriented, 1, 1, 0), "oriented (1,1)");
        }
    }

    /// Supports explicit {@link PixelFormat#RGBA8_UNORM} and {@link PixelFormat#BGRA8_UNORM} decode conversion.
    @Test
    void decodePreferred8BitFormat() {
        byte[] bright = rgbe(5.0f, 0.0f, 1.0f);
        var data = buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 1 +X 1\n", bright);

        try (var rgba = CODECS.decode(data, DecodeOptions.builder()
                .preferredPixelFormat(PixelFormat.RGBA8_UNORM).build())) {
            assertEquals(PixelFormat.RGBA8_UNORM, rgba.pixelFormat());
            assertEquals(ColorSpace.SRGB, rgba.colorSpace());
            assertEquals(255, rgba.segment().get(JAVA_BYTE, 0) & 0xFF);
            assertEquals(0, rgba.segment().get(JAVA_BYTE, 1) & 0xFF);
            assertEquals(255, rgba.segment().get(JAVA_BYTE, 2) & 0xFF);
            assertEquals(255, rgba.segment().get(JAVA_BYTE, 3) & 0xFF);
        }

        try (var bgra = CODECS.decode(data, DecodeOptions.builder()
                .preferredPixelFormat(PixelFormat.BGRA8_UNORM).build())) {
            assertEquals(PixelFormat.BGRA8_UNORM, bgra.pixelFormat());
            assertEquals(255, bgra.segment().get(JAVA_BYTE, 0) & 0xFF);
            assertEquals(0, bgra.segment().get(JAVA_BYTE, 1) & 0xFF);
            assertEquals(255, bgra.segment().get(JAVA_BYTE, 2) & 0xFF);
            assertEquals(255, bgra.segment().get(JAVA_BYTE, 3) & 0xFF);
        }
    }

    /// Encodes an sRGB {@link PixelFormat#RGBA8_UNORM} buffer to linear HDR RGBE.
    @Test
    void encodeFromSRGB8() {
        try (var src = PixelBuffer.allocateHeap(2, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            src.segment().set(JAVA_BYTE, 0, (byte) 255);
            src.segment().set(JAVA_BYTE, 3, (byte) 255);
            src.segment().set(JAVA_BYTE, 4, (byte) 128);
            src.segment().set(JAVA_BYTE, 5, (byte) 128);
            src.segment().set(JAVA_BYTE, 6, (byte) 128);
            src.segment().set(JAVA_BYTE, 7, (byte) 255);
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.HDR, src, EncodeOptions.defaults());
            try (var decoded = CODECS.decode(encoded)) {
                assertHDRClose(1.0f, readHalf(decoded, 0, 0, 0), "white/red R");
                assertEquals(0.0f, readHalf(decoded, 0, 0, 1), 0.0f);
                assertHDRClose(0.21586f, readHalf(decoded, 1, 0, 0), "mid-gray linear");
            }
        }
    }

    /// Rejects malformed headers, corrupt RLE streams, dimension bombs, and cancelled tokens safely.
    @Test
    void malformedLimitsAndCancellation() {
        // Truncated header (no blank line / resolution line).
        assertThrows(CorruptImageException.class,
                () -> CODECS.decode(buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n", new byte[0])));
        // Missing resolution line.
        assertThrows(CorruptImageException.class,
                () -> CODECS.decode(buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n", new byte[0])));
        // Unsupported FORMAT.
        assertThrows(CorruptImageException.class,
                () -> CODECS.decode(buildHDR("#?RADIANCE\nFORMAT=16-bit_raw\n\n-Y 1 +X 1\n", new byte[4])));

        // Truncated adaptive RLE run (width 8, claims run of 10 copies without value byte).
        assertThrows(CorruptImageException.class, () -> CODECS.decode(
                buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 1 +X 8\n",
                        new byte[]{2, 2, 0, 8, (byte) 138})));

        // Adaptive RLE run overflowing scanline width (width 8, claims run of 9).
        assertThrows(CorruptImageException.class, () -> CODECS.decode(
                buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 1 +X 8\n",
                        new byte[]{2, 2, 0, 8, (byte) 137, 0})));

        // Zero-length adaptive RLE chunk.
        assertThrows(CorruptImageException.class, () -> CODECS.decode(
                buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 1 +X 8\n",
                        new byte[]{2, 2, 0, 8, 0})));

        // Dimension bomb rejected before allocation.
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(
                buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 100000 +X 100000\n", new byte[0]),
                DecodeOptions.builder().maxDimension(16_384).build()));

        // Pre-cancelled token.
        var cancellation = new CancellationSource();
        cancellation.cancel();
        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.decode(
                buildHDR("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y 1 +X 1\n", rgbe(1.0f, 1.0f, 1.0f)),
                DecodeOptions.builder().cancellationToken(cancellation.token()).build()));
    }
}
