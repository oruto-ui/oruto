package org.glavo.oruto.image.bmp.tests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageColorInfo;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelBufferAllocator;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.glavo.oruto.image.bmp.BMPDIBCodec;
import org.glavo.oruto.image.bmp.BMPImageCodecProvider;
import org.glavo.oruto.image.bmp.BMPImageDecoder;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;
import static org.junit.jupiter.api.Assertions.*;

/// Unit and malformed-input tests for the pure-Java BMP and DIB codec.
@NotNullByDefault
class BMPCodecTest {
    /// Registry populated through standard {@link ServiceLoader} discovery.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();
    /// Unaligned little-endian 32-bit layout.
    private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Helper assembling little-endian BMP/DIB test fixtures.
    @NotNullByDefault
    private static final class LEBuffer {
        /// Accumulating output bytes.
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        /// Appends a single byte.
        LEBuffer u8(int v) {
            out.write(v & 0xFF);
            return this;
        }

        /// Appends a little-endian 16-bit integer.
        LEBuffer u16(int v) {
            out.write(v & 0xFF);
            out.write((v >>> 8) & 0xFF);
            return this;
        }

        /// Appends a little-endian 32-bit integer.
        LEBuffer i32(int v) {
            out.write(v & 0xFF);
            out.write((v >>> 8) & 0xFF);
            out.write((v >>> 16) & 0xFF);
            out.write((v >>> 24) & 0xFF);
            return this;
        }

        /// Appends raw bytes.
        LEBuffer bytes(int... values) {
            for (int v : values) {
                out.write(v & 0xFF);
            }
            return this;
        }

        /// Appends zero padding bytes.
        LEBuffer zeros(int count) {
            for (int i = 0; i < count; i++) {
                out.write(0);
            }
            return this;
        }

        /// Prepends a 14-byte `BITMAPFILEHEADER` with the specified pixel offset.
        byte[] wrapAsBMP(int bfOffBits) {
            byte[] body = out.toByteArray();
            LEBuffer file = new LEBuffer();
            file.u8('B').u8('M').i32(14 + body.length).u16(0).u16(0).i32(bfOffBits);
            file.out.writeBytes(body);
            return file.out.toByteArray();
        }

        /// Returns the raw accumulated bytes.
        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    /// Reads an RGBA pixel packed as `0xRRGGBBAA` for concise assertions.
    private static int rgba(PixelBuffer buffer, int x, int y) {
        long off = buffer.rowOffset(y) + x * 4L;
        MemorySegment seg = buffer.segment();
        int r = seg.get(JAVA_BYTE, off) & 0xFF;
        int g = seg.get(JAVA_BYTE, off + 1) & 0xFF;
        int b = seg.get(JAVA_BYTE, off + 2) & 0xFF;
        int a = seg.get(JAVA_BYTE, off + 3) & 0xFF;
        return (r << 24) | (g << 16) | (b << 8) | a;
    }

    /// Writes an RGBA pixel packed as `0xRRGGBBAA`.
    private static void setRGBA(PixelBuffer buffer, int x, int y, int value) {
        long off = buffer.rowOffset(y) + x * 4L;
        MemorySegment seg = buffer.segment();
        seg.set(JAVA_BYTE, off, (byte) (value >>> 24));
        seg.set(JAVA_BYTE, off + 1, (byte) (value >>> 16));
        seg.set(JAVA_BYTE, off + 2, (byte) (value >>> 8));
        seg.set(JAVA_BYTE, off + 3, (byte) value);
    }

    /// Appends a 40-byte `BITMAPINFOHEADER`.
    private static void writeInfoHeader(LEBuffer buf, int width, int height, int bpp, int compression,
                                        int imageSize, int colorsUsed) {
        buf.i32(40).i32(width).i32(height).u16(1).u16(bpp).i32(compression)
                .i32(imageSize).i32(2835).i32(2835).i32(colorsUsed).i32(0);
    }

    /// Verifies `ServiceLoader` discovery, provider metadata, and priority.
    @Test
    void serviceProviderDiscovery() {
        BMPImageCodecProvider found = null;
        for (ImageCodecProvider provider : ServiceLoader.load(ImageCodecProvider.class)) {
            if (provider instanceof BMPImageCodecProvider bmp) {
                found = bmp;
                break;
            }
        }
        assertNotNull(found);
        assertEquals("bmp", found.id());
        assertEquals(100, found.priority());
        assertEquals(1, found.decoders().size());
        assertEquals(1, found.encoders().size());
        assertEquals(ImageFormat.BMP, found.decoders().getFirst().format());
        assertEquals(ImageFormat.BMP, found.encoders().getFirst().format());
        assertSame(BMPImageDecoder.INSTANCE, found.decoders().getFirst());
    }

    /// Round-trips odd-width 24-bit opaque BMPs verifying exact 4-byte row padding and file header fields.
    @Test
    void roundTrip24BitOpaqueOddWidth() {
        try (PixelBuffer src = PixelBuffer.allocateHeap(3, 5, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int y = 0; y < 5; y++) {
                for (int x = 0; x < 3; x++) {
                    int r = (x * 80 + y * 20) & 0xFF;
                    int g = (y * 50 + 15) & 0xFF;
                    int b = (255 - x * 70 - y * 10) & 0xFF;
                    setRGBA(src, x, y, (r << 24) | (g << 16) | (b << 8) | 0xFF);
                }
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.BMP, src, EncodeOptions.defaults());
            MemorySegment seg = MemorySegment.ofArray(encoded);
            assertEquals(ImageFormat.BMP, CODECS.probe(seg));
            // 3 px * 3 bytes = 9 bytes -> padded to 12 bytes/row * 5 rows = 60 bytes; offset = 14 + 40 = 54.
            assertEquals(114, encoded.length);
            assertEquals(114, seg.get(LE_INT, 2));
            assertEquals(54, seg.get(LE_INT, 10));
            assertEquals(40, seg.get(LE_INT, 14));
            assertEquals(24, seg.get(ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN), 28));

            try (PixelBuffer decoded = CODECS.decode(seg)) {
                assertEquals(3, decoded.width());
                assertEquals(5, decoded.height());
                assertEquals(AlphaMode.OPAQUE, decoded.alphaMode());
                assertEquals(PixelFormat.RGBA8_UNORM, decoded.pixelFormat());
                assertEquals(ColorSpace.SRGB, decoded.colorSpace());
                for (int y = 0; y < 5; y++) {
                    for (int x = 0; x < 3; x++) {
                        assertEquals(rgba(src, x, y), rgba(decoded, x, y));
                    }
                }
            }
        }
    }

    /// Round-trips odd-width 32-bit translucent BMPs using `BITMAPV4HEADER` `BI_BITFIELDS` BGRA.
    @Test
    void roundTrip32BitTranslucentAndPremultiplied() {
        try (PixelBuffer src = PixelBuffer.allocateHeap(7, 3, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 7; x++) {
                    int a = (x == 0 && y == 0) ? 0 : Math.min(255, x * 35 + y * 20);
                    setRGBA(src, x, y, ((x * 30) << 24) | ((y * 90) << 16) | (((x + y) * 25) << 8) | a);
                }
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.BMP, src, EncodeOptions.defaults());
            MemorySegment seg = MemorySegment.ofArray(encoded);
            // 14 + 108 = 122 header offset; 7 * 4 * 3 = 84 pixel bytes.
            assertEquals(206, encoded.length);
            assertEquals(206, seg.get(LE_INT, 2));
            assertEquals(122, seg.get(LE_INT, 10));
            assertEquals(108, seg.get(LE_INT, 14));

            try (PixelBuffer decoded = CODECS.decode(seg)) {
                assertEquals(AlphaMode.STRAIGHT, decoded.alphaMode());
                for (int y = 0; y < 3; y++) {
                    for (int x = 0; x < 7; x++) {
                        assertEquals(rgba(src, x, y), rgba(decoded, x, y));
                    }
                }
            }

            // BGRA8 output and PREMULTIPLIED decode + un-premultiplying re-encode.
            DecodeOptions opts = DecodeOptions.builder()
                    .preferredPixelFormat(PixelFormat.BGRA8_UNORM)
                    .preferredAlphaMode(AlphaMode.PREMULTIPLIED)
                    .build();
            try (PixelBuffer premul = CODECS.decode(seg, opts)) {
                assertEquals(PixelFormat.BGRA8_UNORM, premul.pixelFormat());
                assertEquals(AlphaMode.PREMULTIPLIED, premul.alphaMode());
                byte[] reEncoded = CODECS.encodeToBytes(ImageFormat.BMP, premul, EncodeOptions.defaults());
                try (PixelBuffer round = CODECS.decode(MemorySegment.ofArray(reEncoded))) {
                    // Check non-zero opaque pixel is preserved verbatim.
                    assertEquals(rgba(src, 6, 2), rgba(round, 6, 2));
                    // Check alpha=0 pixel becomes black transparent.
                    assertEquals(0, rgba(round, 0, 0) & 0xFF);
                }
            }
        }
    }

    /// Encodes `R8_UNORM`, `RGBA16_UNORM`, `RGBA16_FLOAT`, and `BGRA8_UNORM` buffers to BMP cleanly.
    @Test
    void encodeAllSupportedPixelFormats() {
        try (PixelBuffer r8 = PixelBuffer.allocateHeap(2, 1, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            r8.segment().set(JAVA_BYTE, 0, (byte) 10);
            r8.segment().set(JAVA_BYTE, 1, (byte) 200);
            try (PixelBuffer out = CODECS.decode(MemorySegment.ofArray(CODECS.encodeToBytes(ImageFormat.BMP, r8, EncodeOptions.defaults())))) {
                assertEquals(0x0A0A0AFF, rgba(out, 0, 0));
                assertEquals(0xC8C8C8FF, rgba(out, 1, 0));
            }
        }

        try (PixelBuffer rgba16 = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            rgba16.segment().set(JAVA_SHORT_UNALIGNED, 0, (short) 65535);
            rgba16.segment().set(JAVA_SHORT_UNALIGNED, 2, (short) 32896);
            rgba16.segment().set(JAVA_SHORT_UNALIGNED, 4, (short) 0);
            rgba16.segment().set(JAVA_SHORT_UNALIGNED, 6, (short) 32896);
            try (PixelBuffer out = CODECS.decode(MemorySegment.ofArray(CODECS.encodeToBytes(ImageFormat.BMP, rgba16, EncodeOptions.defaults())))) {
                assertEquals(0xFF800080, rgba(out, 0, 0));
            }
        }

        try (PixelBuffer rgba16f = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_FLOAT, AlphaMode.STRAIGHT, ColorSpace.LINEAR_SRGB)) {
            rgba16f.segment().set(JAVA_SHORT_UNALIGNED, 0, Float.floatToFloat16(1.0f));
            rgba16f.segment().set(JAVA_SHORT_UNALIGNED, 2, Float.floatToFloat16(0.5f));
            rgba16f.segment().set(JAVA_SHORT_UNALIGNED, 4, Float.floatToFloat16(0.0f));
            rgba16f.segment().set(JAVA_SHORT_UNALIGNED, 6, Float.floatToFloat16(1.0f));
            try (PixelBuffer out = CODECS.decode(MemorySegment.ofArray(CODECS.encodeToBytes(ImageFormat.BMP, rgba16f, EncodeOptions.defaults())))) {
                assertEquals(ColorSpace.LINEAR_SRGB, out.colorSpace());
                assertEquals(0xFF8000FF, rgba(out, 0, 0));
            }
        }
    }

    /// Decodes 1-bit, 4-bit, and 8-bit paletted BMPs including 12-byte `BITMAPCOREHEADER`.
    @Test
    void decodePalettedAndCoreHeader() {
        // 1-bit BITMAPCOREHEADER (12 B) 2x2: bottom row = [1, 0], top row = [0, 1]
        LEBuffer core1 = new LEBuffer();
        core1.i32(12).u16(2).u16(2).u16(1).u16(1);
        core1.bytes(0, 0, 255, 255, 0, 0); // BGR palette: index 0 = red, index 1 = blue
        core1.bytes(0x40, 0, 0, 0); // bottom row: 0100_0000 -> [0, 1]
        core1.bytes(0x80, 0, 0, 0); // top row: 1000_0000 -> [1, 0]
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(core1.wrapAsBMP(14 + 12 + 6)))) {
            assertEquals(2, img.width());
            assertEquals(2, img.height());
            assertEquals(0x0000FFFF, rgba(img, 0, 0));
            assertEquals(0xFF0000FF, rgba(img, 1, 0));
            assertEquals(0xFF0000FF, rgba(img, 0, 1));
            assertEquals(0x0000FFFF, rgba(img, 1, 1));
        }

        // 4-bit BITMAPINFOHEADER 3x1
        LEBuffer info4 = new LEBuffer();
        writeInfoHeader(info4, 3, 1, 4, 0, 4, 4);
        info4.bytes(0, 0, 255, 0, 0, 255, 0, 0, 255, 0, 0, 0, 255, 255, 255, 0);
        info4.bytes(0x01, 0x20, 0, 0); // indices [0, 1, 2]
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(info4.wrapAsBMP(14 + 40 + 16)))) {
            assertEquals(0xFF0000FF, rgba(img, 0, 0));
            assertEquals(0x00FF00FF, rgba(img, 1, 0));
            assertEquals(0x0000FFFF, rgba(img, 2, 0));
        }

        // 8-bit BITMAPCOREHEADER (12 B) 2x1
        LEBuffer core8 = new LEBuffer();
        core8.i32(12).u16(2).u16(1).u16(1).u16(8);
        core8.bytes(10, 20, 30, 40, 50, 60).zeros(254 * 3);
        core8.bytes(1, 0, 0, 0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(core8.wrapAsBMP(14 + 12 + 256 * 3)))) {
            assertEquals(0x3C3228FF, rgba(img, 0, 0));
            assertEquals(0x1E140AFF, rgba(img, 1, 0));
        }
    }

    /// Decodes 16-bit `BI_RGB` (555) and `BI_BITFIELDS` (565).
    @Test
    void decode16BitRGB555And565() {
        LEBuffer rgb555 = new LEBuffer();
        writeInfoHeader(rgb555, 3, 1, 16, 0, 8, 0);
        // X1R5G5B5: pure red=0x7C00, pure green=0x03E0, pure blue=0x001F
        rgb555.u16(0x7C00).u16(0x03E0).u16(0x001F).u16(0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(rgb555.wrapAsBMP(14 + 40)))) {
            assertEquals(0xFF0000FF, rgba(img, 0, 0));
            assertEquals(0x00FF00FF, rgba(img, 1, 0));
            assertEquals(0x0000FFFF, rgba(img, 2, 0));
        }

        LEBuffer rgb565 = new LEBuffer();
        writeInfoHeader(rgb565, 3, 1, 16, 3, 8, 0);
        rgb565.i32(0xF800).i32(0x07E0).i32(0x001F);
        rgb565.u16(0xF800).u16(0x07E0).u16(0x001F).u16(0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(rgb565.wrapAsBMP(14 + 40 + 12)))) {
            assertEquals(0xFF0000FF, rgba(img, 0, 0));
            assertEquals(0x00FF00FF, rgba(img, 1, 0));
            assertEquals(0x0000FFFF, rgba(img, 2, 0));
        }
    }

    /// Decodes top-down 24-bit BMPs (`height < 0`).
    @Test
    void decodeTopDown24Bit() {
        LEBuffer topDown = new LEBuffer();
        writeInfoHeader(topDown, 2, -2, 24, 0, 16, 0);
        // Row 0 (top): red, green
        topDown.bytes(0, 0, 255, 0, 255, 0, 0, 0);
        // Row 1 (bottom): blue, white
        topDown.bytes(255, 0, 0, 255, 255, 255, 0, 0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(topDown.wrapAsBMP(54)))) {
            assertEquals(0xFF0000FF, rgba(img, 0, 0));
            assertEquals(0x00FF00FF, rgba(img, 1, 0));
            assertEquals(0x0000FFFF, rgba(img, 0, 1));
            assertEquals(0xFFFFFFFF, rgba(img, 1, 1));
        }
    }

    /// Verifies 32-bit `BI_RGB` opaque-zero alpha heuristic and `V3`/`V4`/`V5` explicit alpha / linear metadata.
    @Test
    void decode32BitAlphaHeuristicAndV5Linear() {
        // 32-bit BI_RGB with all alpha == 0 -> treated as OPAQUE (255).
        LEBuffer allZero = new LEBuffer();
        writeInfoHeader(allZero, 2, 1, 32, 0, 8, 0);
        allZero.bytes(10, 20, 30, 0, 40, 50, 60, 0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(allZero.wrapAsBMP(54)))) {
            assertEquals(AlphaMode.OPAQUE, img.alphaMode());
            assertEquals(0x1E140AFF, rgba(img, 0, 0));
            assertEquals(0x3C3228FF, rgba(img, 1, 0));
        }

        // 32-bit BI_RGB with one non-zero alpha -> straight alpha preserved.
        LEBuffer someAlpha = new LEBuffer();
        writeInfoHeader(someAlpha, 2, 1, 32, 0, 8, 0);
        someAlpha.bytes(10, 20, 30, 0, 40, 50, 60, 128);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(someAlpha.wrapAsBMP(54)))) {
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(0x1E140A00, rgba(img, 0, 0));
            assertEquals(0x3C322880, rgba(img, 1, 0));
        }

        // BITMAPV5HEADER with explicit alpha mask (all zero alpha must stay transparent!) and gamma 1.0 linear sRGB.
        LEBuffer v5 = new LEBuffer();
        v5.i32(124).i32(1).i32(1).u16(1).u16(32).i32(3).i32(4).i32(0).i32(0).i32(0).i32(0);
        v5.i32(0x00FF0000).i32(0x0000FF00).i32(0x000000FF).i32(0xFF000000);
        v5.i32(0); // LCS_CALIBRATED_RGB
        v5.zeros(36); // CIEXYZTRIPLE
        v5.i32(0x00010000).i32(0x00010000).i32(0x00010000); // gamma = 1.0
        v5.i32(0).i32(0).i32(0).i32(0); // V5 trailing fields
        v5.bytes(50, 100, 150, 0);
        MemorySegment v5Seg = MemorySegment.ofArray(v5.wrapAsBMP(14 + 124));
        assertEquals(ImageColorInfo.LINEAR_SRGB, CODECS.readHeader(v5Seg).colorInfo());
        assertEquals(AlphaMode.STRAIGHT, CODECS.readHeader(v5Seg).alphaMode());
        try (PixelBuffer img = CODECS.decode(v5Seg)) {
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(ColorSpace.LINEAR_SRGB, img.colorSpace());
            assertEquals(0x96643200, rgba(img, 0, 0));
        }

        // BI_ALPHABITFIELDS (6) with 40-byte header
        LEBuffer abf = new LEBuffer();
        writeInfoHeader(abf, 1, 1, 32, 6, 4, 0);
        abf.i32(0x000000FF).i32(0x0000FF00).i32(0x00FF0000).i32(0xFF000000);
        abf.bytes(11, 22, 33, 44);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(abf.wrapAsBMP(14 + 40 + 16)))) {
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(0x0B16212C, rgba(img, 0, 0));
        }

        // BITMAPV2INFOHEADER (52 B) inline RGB masks
        LEBuffer v2 = new LEBuffer();
        v2.i32(52).i32(1).i32(1).u16(1).u16(16).i32(3).i32(4).i32(0).i32(0).i32(0).i32(0);
        v2.i32(0xF800).i32(0x07E0).i32(0x001F);
        v2.u16(0x07E0).u16(0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(v2.wrapAsBMP(14 + 52)))) {
            assertEquals(AlphaMode.OPAQUE, img.alphaMode());
            assertEquals(0x00FF00FF, rgba(img, 0, 0));
        }

        // BITMAPV3INFOHEADER (56 B) inline RGBA masks
        LEBuffer v3 = new LEBuffer();
        v3.i32(56).i32(1).i32(1).u16(1).u16(32).i32(3).i32(4).i32(0).i32(0).i32(0).i32(0);
        v3.i32(0x00FF0000).i32(0x0000FF00).i32(0x000000FF).i32(0xFF000000);
        v3.bytes(10, 20, 30, 0);
        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(v3.wrapAsBMP(14 + 56)))) {
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(0x1E140A00, rgba(img, 0, 0));
        }
    }

    /// Decodes `BI_RLE8` exercising encoded runs, absolute mode with odd padding, EOL, delta jump, and EOB.
    @Test
    void decodeRLE8() {
        LEBuffer rle = new LEBuffer();
        // 4x4 bottom-up (y=2 left skipped by delta jump (+1, +1) from (0, 2) -> (1, 3))
        writeInfoHeader(rle, 4, 4, 8, 1, 0, 4);
        // Palette: 0=black, 1=red, 2=green, 3=blue
        rle.bytes(0, 0, 0, 0, 0, 0, 255, 0, 0, 255, 0, 0, 255, 0, 0, 0);
        // Bottom row (y=0): encoded 3x red, 1x green, EOL -> (0, 1)
        rle.bytes(3, 1, 1, 2, 0, 0);
        // Row y=1: absolute 3 pixels [1, 2, 3] + 1 padding byte, EOL -> (0, 2)
        rle.bytes(0, 3, 1, 2, 3, 0, 0, 0);
        // Delta jump (+1, +1) -> (1, 3): encoded 2x blue, EOB
        rle.bytes(0, 2, 1, 1, 2, 3, 0, 1);

        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(rle.wrapAsBMP(14 + 40 + 16)))) {
            // Top visual row (bottom-up y=3): [black, blue, blue, black]
            assertEquals(0x000000FF, rgba(img, 0, 0));
            assertEquals(0x0000FFFF, rgba(img, 1, 0));
            assertEquals(0x0000FFFF, rgba(img, 2, 0));
            assertEquals(0x000000FF, rgba(img, 3, 0));
            // Skipped row (bottom-up y=2): all black
            for (int x = 0; x < 4; x++) {
                assertEquals(0x000000FF, rgba(img, x, 1));
            }
            // Row bottom-up y=1: [red, green, blue, black]
            assertEquals(0xFF0000FF, rgba(img, 0, 2));
            assertEquals(0x00FF00FF, rgba(img, 1, 2));
            assertEquals(0x0000FFFF, rgba(img, 2, 2));
            assertEquals(0x000000FF, rgba(img, 3, 2));
            // Bottom visual row (bottom-up y=0): [red, red, red, green]
            assertEquals(0xFF0000FF, rgba(img, 0, 3));
            assertEquals(0xFF0000FF, rgba(img, 1, 3));
            assertEquals(0xFF0000FF, rgba(img, 2, 3));
            assertEquals(0x00FF00FF, rgba(img, 3, 3));
        }
    }

    /// Decodes `BI_RLE4` exercising alternating nibble runs, odd-byte word-padded absolute runs, EOL, delta, and EOB.
    @Test
    void decodeRLE4() {
        LEBuffer rle = new LEBuffer();
        // 5x3 bottom-up
        writeInfoHeader(rle, 5, 3, 4, 2, 0, 4);
        rle.bytes(0, 0, 0, 0, 0, 0, 255, 0, 0, 255, 0, 0, 255, 0, 0, 0);
        // Bottom row (y=0): encoded 5 pixels alternating 1 (red) and 2 (green), EOL -> (0, 1)
        rle.bytes(5, 0x12, 0, 0);
        // Row y=1: absolute 5 pixels [3, 1, 2, 1, 3] -> 3 bytes [0x31, 0x21, 0x30] + 1 pad byte, EOL -> (0, 2)
        rle.bytes(0, 5, 0x31, 0x21, 0x30, 0, 0, 0);
        // Top row (y=2): delta (+2, 0) -> (2, 2), encoded 2x [2, 3], EOB
        rle.bytes(0, 2, 2, 0, 2, 0x23, 0, 1);

        try (PixelBuffer img = CODECS.decode(MemorySegment.ofArray(rle.wrapAsBMP(14 + 40 + 16)))) {
            // Top visual row (y=2 bottom-up): [black, black, green, blue, black]
            assertEquals(0x000000FF, rgba(img, 0, 0));
            assertEquals(0x000000FF, rgba(img, 1, 0));
            assertEquals(0x00FF00FF, rgba(img, 2, 0));
            assertEquals(0x0000FFFF, rgba(img, 3, 0));
            assertEquals(0x000000FF, rgba(img, 4, 0));
            // Middle visual row (y=1 bottom-up): [blue, red, green, red, blue]
            assertEquals(0x0000FFFF, rgba(img, 0, 1));
            assertEquals(0xFF0000FF, rgba(img, 1, 1));
            assertEquals(0x00FF00FF, rgba(img, 2, 1));
            assertEquals(0xFF0000FF, rgba(img, 3, 1));
            assertEquals(0x0000FFFF, rgba(img, 4, 1));
            // Bottom visual row (y=0 bottom-up): [red, green, red, green, red]
            assertEquals(0xFF0000FF, rgba(img, 0, 2));
            assertEquals(0x00FF00FF, rgba(img, 1, 2));
            assertEquals(0xFF0000FF, rgba(img, 2, 2));
            assertEquals(0x00FF00FF, rgba(img, 3, 2));
            assertEquals(0xFF0000FF, rgba(img, 4, 2));
        }
    }

    /// Tests {@link BMPDIBCodec#decodeDIB}, {@link BMPDIBCodec#decodeICODIB}, and {@link BMPDIBCodec#encodeDIB}.
    @Test
    void dibAndICODIBHelpers() throws IOException {
        // 24-bit ICO DIB (double height 4 for logical 2x2) + 1-bit AND mask.
        LEBuffer ico24 = new LEBuffer();
        writeInfoHeader(ico24, 2, 4, 24, 0, 0, 0);
        // Bottom row: red, green (+ 2 pad bytes)
        ico24.bytes(0, 0, 255, 0, 255, 0, 0, 0);
        // Top row: blue, white (+ 2 pad bytes)
        ico24.bytes(255, 0, 0, 255, 255, 255, 0, 0);
        // AND mask bottom-up (stride 4 bytes): bottom row [opaque, transparent] = 0x40; top row [transparent, opaque] = 0x80
        ico24.bytes(0x40, 0, 0, 0);
        ico24.bytes(0x80, 0, 0, 0);
        try (PixelBuffer img = BMPDIBCodec.decodeICODIB(MemorySegment.ofArray(ico24.toByteArray()), DecodeOptions.defaults())) {
            assertEquals(2, img.width());
            assertEquals(2, img.height());
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(0x0000FF00, rgba(img, 0, 0));
            assertEquals(0xFFFFFFFF, rgba(img, 1, 0));
            assertEquals(0xFF0000FF, rgba(img, 0, 1));
            assertEquals(0x00FF0000, rgba(img, 1, 1));
        }

        // 32-bit ICO DIB with all-zero alpha applies the 1-bit AND mask.
        LEBuffer ico32Zero = new LEBuffer();
        writeInfoHeader(ico32Zero, 2, 2, 32, 0, 0, 0);
        ico32Zero.bytes(0, 0, 255, 0, 255, 0, 0, 0);
        ico32Zero.bytes(0x80, 0, 0, 0); // first pixel transparent, second opaque
        try (PixelBuffer img = BMPDIBCodec.decodeICODIB(MemorySegment.ofArray(ico32Zero.toByteArray()), DecodeOptions.defaults())) {
            assertEquals(AlphaMode.STRAIGHT, img.alphaMode());
            assertEquals(0xFF000000, rgba(img, 0, 0));
            assertEquals(0x0000FFFF, rgba(img, 1, 0));
        }

        // 32-bit ICO DIB with embedded alpha ignores AND mask.
        LEBuffer ico32 = new LEBuffer();
        writeInfoHeader(ico32, 2, 2, 32, 0, 0, 0);
        ico32.bytes(0, 0, 255, 128, 255, 0, 0, 255);
        // AND mask marks both transparent, must be ignored because embedded alpha is non-zero.
        ico32.bytes(0xC0, 0, 0, 0);
        try (PixelBuffer img = BMPDIBCodec.decodeICODIB(MemorySegment.ofArray(ico32.toByteArray()), DecodeOptions.defaults())) {
            assertEquals(0xFF000080, rgba(img, 0, 0));
            assertEquals(0x0000FFFF, rgba(img, 1, 0));
        }

        // encodeDIB with includeANDMask = true round-trips via decodeICODIB.
        try (PixelBuffer src = PixelBuffer.allocateHeap(3, 2, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            setRGBA(src, 0, 0, 0xFF000000);
            setRGBA(src, 1, 0, 0x00FF0080);
            setRGBA(src, 2, 0, 0x0000FFFF);
            setRGBA(src, 0, 1, 0x112233FF);
            setRGBA(src, 1, 1, 0x44556600);
            setRGBA(src, 2, 1, 0x77889940);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            BMPDIBCodec.encodeDIB(src, true, out);
            try (PixelBuffer decoded = BMPDIBCodec.decodeICODIB(MemorySegment.ofArray(out.toByteArray()), DecodeOptions.defaults())) {
                for (int y = 0; y < 2; y++) {
                    for (int x = 0; x < 3; x++) {
                        assertEquals(rgba(src, x, y), rgba(decoded, x, y));
                    }
                }
            }

            // Standalone CF_DIB round-trip without AND mask.
            ByteArrayOutputStream dibOut = new ByteArrayOutputStream();
            BMPDIBCodec.encodeDIB(src, false, dibOut);
            try (PixelBuffer decoded = BMPDIBCodec.decodeDIB(MemorySegment.ofArray(dibOut.toByteArray()), DecodeOptions.defaults())) {
                assertEquals(3, decoded.width());
                assertEquals(2, decoded.height());
                assertEquals(0x00FF0080, rgba(decoded, 1, 0));
            }
        }
    }

    /// Rejects malformed headers, dimension overflows, invalid bitfield masks, and out-of-bounds RLE streams.
    @Test
    void rejectsMalformedAndCorruptInputs() {
        // Truncated file header / DIB header
        assertThrows(CorruptImageException.class, () -> BMPImageDecoder.INSTANCE.readHeader(MemorySegment.ofArray(new byte[]{'B', 'M', 0})));
        assertThrows(CorruptImageException.class, () -> BMPImageDecoder.INSTANCE.readHeader(MemorySegment.ofArray(new byte[]{'B', 'M', 0, 0, 0, 0, 0, 0, 0, 0, 54, 0, 0, 0, 40, 0, 0, 0})));

        // height == Integer.MIN_VALUE
        LEBuffer minHeight = new LEBuffer();
        writeInfoHeader(minHeight, 2, Integer.MIN_VALUE, 24, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(minHeight.wrapAsBMP(54))));

        // width <= 0
        LEBuffer badWidth = new LEBuffer();
        writeInfoHeader(badWidth, 0, 2, 24, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badWidth.wrapAsBMP(54))));

        // bfOffBits out of bounds
        LEBuffer badOffset = new LEBuffer();
        writeInfoHeader(badOffset, 1, 1, 24, 0, 4, 0);
        badOffset.bytes(0, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badOffset.wrapAsBMP(999))));
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badOffset.wrapAsBMP(20))));

        // Truncated pixel data
        LEBuffer truncPixels = new LEBuffer();
        writeInfoHeader(truncPixels, 4, 4, 24, 0, 48, 0);
        truncPixels.bytes(0, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.decode(MemorySegment.ofArray(truncPixels.wrapAsBMP(54))));

        // Unsupported compression (BI_JPEG = 4)
        LEBuffer jpegComp = new LEBuffer();
        writeInfoHeader(jpegComp, 1, 1, 24, 4, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(jpegComp.wrapAsBMP(54))));

        // Non-contiguous BI_BITFIELDS mask
        LEBuffer badMask = new LEBuffer();
        writeInfoHeader(badMask, 1, 1, 32, 3, 4, 0);
        badMask.i32(0x00F0F000).i32(0x0000FF00).i32(0x000000FF).bytes(0, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badMask.wrapAsBMP(14 + 40 + 12))));

        // Out-of-bounds BI_RLE8 delta jump
        LEBuffer badRle8Delta = new LEBuffer();
        writeInfoHeader(badRle8Delta, 4, 2, 8, 1, 0, 2);
        badRle8Delta.bytes(0, 0, 0, 0, 255, 255, 255, 0);
        badRle8Delta.bytes(0, 2, 10, 0, 0, 1);
        assertThrows(CorruptImageException.class, () -> CODECS.decode(MemorySegment.ofArray(badRle8Delta.wrapAsBMP(14 + 40 + 8))));

        // Out-of-bounds BI_RLE8 encoded run
        LEBuffer badRle8Run = new LEBuffer();
        writeInfoHeader(badRle8Run, 4, 2, 8, 1, 0, 2);
        badRle8Run.bytes(0, 0, 0, 0, 255, 255, 255, 0);
        badRle8Run.bytes(5, 1, 0, 1);
        assertThrows(CorruptImageException.class, () -> CODECS.decode(MemorySegment.ofArray(badRle8Run.wrapAsBMP(14 + 40 + 8))));

        // Out-of-bounds BI_RLE4 delta jump
        LEBuffer badRle4Delta = new LEBuffer();
        writeInfoHeader(badRle4Delta, 4, 2, 4, 2, 0, 2);
        badRle4Delta.bytes(0, 0, 0, 0, 255, 255, 255, 0);
        badRle4Delta.bytes(0, 2, 0, 5, 0, 1);
        assertThrows(CorruptImageException.class, () -> CODECS.decode(MemorySegment.ofArray(badRle4Delta.wrapAsBMP(14 + 40 + 8))));

        // Odd height ICO DIB
        LEBuffer oddIco = new LEBuffer();
        writeInfoHeader(oddIco, 2, 3, 24, 0, 0, 0);
        assertThrows(CorruptImageException.class, () -> BMPDIBCodec.decodeICODIB(MemorySegment.ofArray(oddIco.toByteArray()), DecodeOptions.defaults()));
    }

    /// Enforces `maxDimension`, `maxPixelBytes`, padded allocator limits, and cancellation.
    @Test
    void limitsCancellationAndSessionLifecycle() {
        LEBuffer valid = new LEBuffer();
        writeInfoHeader(valid, 4, 4, 24, 0, 48, 0);
        valid.zeros(48);
        MemorySegment seg = MemorySegment.ofArray(valid.wrapAsBMP(54));

        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(seg, DecodeOptions.builder().maxDimension(3).build()));
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(seg, DecodeOptions.builder().maxPixelBytes(63).build()));

        AtomicReference<PixelBuffer> allocated = new AtomicReference<>();
        DecodeOptions padded = DecodeOptions.builder().maxPixelBytes(64).allocator((w, h, f, a, c) -> {
            PixelBuffer buf = PixelBuffer.allocateOffHeap(w, h, 64, f, a, c);
            allocated.set(buf);
            return buf;
        }).build();
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(seg, padded));
        assertTrue(allocated.get().isClosed());

        CancellationSource cancel = new CancellationSource();
        cancel.cancel();
        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.decode(seg, DecodeOptions.builder().cancellationToken(cancel.token()).build()));
        assertThrows(ImageDecodeCancelledException.class, () -> BMPDIBCodec.decodeICODIB(seg, DecodeOptions.builder().cancellationToken(cancel.token()).build()));

        try (PixelBuffer buf = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            assertThrows(OperationCancelledException.class,
                    () -> CODECS.encodeToBytes(ImageFormat.BMP, buf, EncodeOptions.builder().cancellationToken(cancel.token()).build()));
        }

        assertThrows(UnsupportedImageFormatException.class,
                () -> CODECS.decode(seg, DecodeOptions.builder().preferredPixelFormat(PixelFormat.R8_UNORM).build()));

        try (var session = CODECS.open(seg, DecodeOptions.defaults());
             var frame = Objects.requireNonNull(session.decodeNextFrame())) {
            assertEquals(4, frame.pixels().width());
            assertNull(session.decodeNextFrame());
            session.reset();
            try (var again = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(4, again.pixels().height());
            }
            assertThrows(IndexOutOfBoundsException.class, () -> session.decodeFrame(1));
        }

        try (PixelBuffer offHeap = CODECS.decode(seg, DecodeOptions.builder().allocator(PixelBufferAllocator.offHeapAligned(32)).build())) {
            assertEquals(32, offHeap.strideBytes());
        }
    }
}
