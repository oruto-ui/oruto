package org.glavo.oruto.image.gif.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.gif.AnimatedGIFEncoder;
import org.glavo.oruto.image.gif.GIFFrame;
import org.glavo.oruto.image.gif.GIFPaletteQuantizer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Tests exact lossless palette round-trips, median-cut quantization with Floyd-Steinberg dithering,
/// LZW code-width boundaries, and animated GIF dirty-subrect optimization and disposal transitions.
@NotNullByDefault
final class GIFEncodeAndRoundTripTest {
    /// Shared default codec registry.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    /// Verifies exact bit-for-bit lossless round-trip for <= 256-color opaque pixel art.
    @Test
    void losslessRoundTripFor256ColorOpaquePixelArt() {
        try (var src = PixelBuffer.allocateHeap(16, 16, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int idx = y * 16 + x;
                    setRGBA(src, x, y, idx, (idx * 7) & 0xFF, (255 - idx), 255);
                }
            }
            var quantized = GIFPaletteQuantizer.quantize(src, true);
            assertTrue(quantized.exact());
            assertEquals(-1, quantized.transparentIndex());
            assertEquals(256, quantized.colorTableSize());

            byte[] encoded = CODECS.encodeToBytes(ImageFormat.GIF, src, EncodeOptions.defaults());
            try (var decoded = CODECS.decode(encoded)) {
                assertEquals(16, decoded.width());
                assertEquals(16, decoded.height());
                assertEquals(AlphaMode.OPAQUE, decoded.alphaMode());
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        assertEquals(rgba(src, x, y), rgba(decoded, x, y), "Mismatch at (" + x + ", " + y + ")");
                    }
                }
            }
        }
    }

    /// Verifies exact lossless round-trip for <= 255 opaque colors plus 1-bit transparency.
    @Test
    void losslessRoundTripWithTransparency() {
        try (var src = PixelBuffer.allocateHeap(16, 16, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    if (x == 0 && y == 0 || (x + y) % 5 == 0) {
                        setRGBA(src, x, y, 0, 0, 0, 0);
                    } else {
                        int c = ((y * 16 + x) * 3) & 0xFF;
                        setRGBA(src, x, y, c, 255 - c, (x * 16) & 0xFF, 255);
                    }
                }
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.GIF, src, EncodeOptions.defaults());
            try (var decoded = CODECS.decode(encoded)) {
                assertEquals(AlphaMode.STRAIGHT, decoded.alphaMode());
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int expected = (rgba(src, x, y) & 0xFF) == 0 ? 0x00000000 : rgba(src, x, y);
                        assertEquals(expected, rgba(decoded, x, y), "Mismatch at (" + x + ", " + y + ")");
                    }
                }
            }
        }
    }

    /// Verifies large multi-thousand-pixel streams exercise LZW width growth through 12 bits
    /// and mid-stream clear resets losslessly.
    @Test
    void roundTripsLargeNoisyStreamAcrossLZWClearResets() {
        int w = 128, h = 128;
        int[][] palette = {
                {20, 40, 60}, {220, 30, 50}, {30, 210, 90}, {240, 220, 40},
                {110, 60, 200}, {15, 190, 230}, {245, 130, 25}, {250, 250, 250}
        };
        try (var src = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            int state = 0x12345678;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    state ^= (state << 13);
                    state ^= (state >>> 17);
                    state ^= (state << 5);
                    int[] c = palette[(state >>> 2) & 7];
                    setRGBA(src, x, y, c[0], c[1], c[2], 255);
                }
            }
            byte[] encoded = CODECS.encodeToBytes(ImageFormat.GIF, src, EncodeOptions.defaults());
            try (var decoded = CODECS.decode(encoded)) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        assertEquals(rgba(src, x, y), rgba(decoded, x, y), "Mismatch at (" + x + ", " + y + ")");
                    }
                }
            }
        }
    }

    /// Verifies median-cut quantization and Floyd-Steinberg dithering preserve smooth gradients accurately.
    @Test
    void medianCutAndFloydSteinbergPreserveSmoothGradient() {
        int w = 64, h = 64; // 4096 distinct RGB colors
        try (var src = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = x * 4;
                    int g = y * 4;
                    int b = (x + y) * 2;
                    setRGBA(src, x, y, r, g, b, 255);
                }
            }
            byte[] ditheredBytes = CODECS.encodeToBytes(
                    ImageFormat.GIF, src, EncodeOptions.builder().lossless(false).quality(80).build());
            byte[] crispBytes = CODECS.encodeToBytes(
                    ImageFormat.GIF, src, EncodeOptions.builder().lossless(true).quality(100).build());

            try (var dithered = CODECS.decode(ditheredBytes);
                 var crisp = CODECS.decode(crispBytes)) {
                double ditherMSE = meanSquaredError(src, dithered);
                double crispMSE = meanSquaredError(src, crisp);
                assertTrue(crispMSE < 100.0, "Crisp median-cut MSE too high: " + crispMSE);
                assertTrue(ditherMSE < 180.0, "Dithered median-cut MSE too high: " + ditherMSE);
            }
        }
    }

    /// Verifies {@link AnimatedGIFEncoder} round-trips multi-frame animations with exact pixels,
    /// loop count, durations, opaque-to-transparent transitions, and dirty sub-rect optimization.
    @Test
    void animatedGIFRoundTripsWithSubRectOptimizationAndTransparencyTransition() {
        int w = 64, h = 64;
        try (var f0 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
             var f1 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
             var f2 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
             var f3 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
             var f4 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            // Frame 0: solid dark blue background + red square at (10..13, 10..13).
            fillRect(f0, 0, 0, w, h, 10, 20, 60, 255);
            fillRect(f0, 10, 10, 4, 4, 255, 0, 0, 255);

            // Frame 1: only small 4x4 region changed (green at (20..23, 20..23)).
            f0.copyTo(f1);
            fillRect(f1, 20, 20, 4, 4, 0, 255, 0, 255);

            // Frame 2: identical to frame 1 (minimal 1x1 transparent frame preserving timing).
            f1.copyTo(f2);

            // Frame 3: identical to frame 2, expanded to full canvas with RESTORE_BACKGROUND for frame 4's hole.
            f2.copyTo(f3);

            // Frame 4: opaque->transparent transition (center hole becomes transparent!).
            f3.copyTo(f4);
            fillRect(f4, 10, 10, 4, 4, 0, 0, 0, 0);

            byte[] encoded = AnimatedGIFEncoder.encodeAnimationToBytes(List.of(
                    new GIFFrame(f0, 50_000_000L),
                    new GIFFrame(f1, 120_000_000L),
                    new GIFFrame(f2, 80_000_000L),
                    new GIFFrame(f3, 90_000_000L),
                    new GIFFrame(f4, 150_000_000L)
            ), 3, EncodeOptions.defaults());

            try (var session = CODECS.open(MemorySegment.ofArray(encoded), DecodeOptions.defaults())) {
                var header = session.header();
                assertEquals(ContainerKind.ANIMATED, header.containerKind());
                assertEquals(5, header.frameCount());
                assertEquals(3, header.loopCount());
                assertEquals(AlphaMode.STRAIGHT, header.alphaMode());

                // Frame 1 should have been cropped to the tight 4x4 dirty sub-rect!
                assertEquals(4, header.entries().get(1).width());
                assertEquals(4, header.entries().get(1).height());
                // Frame 2 is identical (and frame 3 doesn't turn opaque->transparent) -> minimal 1x1 frame.
                assertEquals(1, header.entries().get(2).width());
                assertEquals(1, header.entries().get(2).height());
                // Frame 3 precedes an opaque->transparent transition -> full-canvas RESTORE_BACKGROUND.
                assertEquals(w, header.entries().get(3).width());
                assertEquals(h, header.entries().get(3).height());

                PixelBuffer[] expected = {f0, f1, f2, f3, f4};
                long[] durations = {50_000_000L, 120_000_000L, 80_000_000L, 90_000_000L, 150_000_000L};
                for (int i = 0; i < expected.length; i++) {
                    try (var decoded = Objects.requireNonNull(session.decodeNextFrame())) {
                        assertEquals(durations[i], decoded.durationNanos(), "duration frame " + i);
                        assertExactMatch(expected[i], decoded.pixels(), "frame " + i);
                    }
                }
            }
        }
    }

    /// Asserts animated sub-rect optimization reduces encoded size compared to repeating full frames.
    @Test
    void dirtySubRectOptimizationShrinksEncodedSize() {
        int w = 96, h = 96;
        try (var f0 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var f1 = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int idx = ((x / 4) * 13 + (y / 4) * 7) & 0x7F;
                    setRGBA(f0, x, y, idx * 2, (idx * 5) & 0xFF, (255 - idx * 2), 255);
                }
            }
            f0.copyTo(f1);
            fillRect(f1, 44, 44, 4, 4, 255, 255, 255, 255);

            byte[] singleFull = CODECS.encodeToBytes(ImageFormat.GIF, f0, EncodeOptions.defaults());
            byte[] twoFrames = AnimatedGIFEncoder.encodeAnimationToBytes(List.of(
                    new GIFFrame(f0, 100_000_000L),
                    new GIFFrame(f1, 100_000_000L)
            ), 0, EncodeOptions.defaults());

            assertTrue(twoFrames.length < singleFull.length + 256,
                    "Expected dirty sub-rect overhead < 256B, single=" + singleFull.length + ", anim=" + twoFrames.length);
        }
    }

    /// Fills a rectangle with a constant RGBA8 color.
    private static void fillRect(PixelBuffer buf, int x0, int y0, int w, int h, int r, int g, int b, int a) {
        for (int y = y0; y < y0 + h; y++) {
            for (int x = x0; x < x0 + w; x++) {
                setRGBA(buf, x, y, r, g, b, a);
            }
        }
    }

    /// Sets one RGBA8 pixel.
    private static void setRGBA(PixelBuffer buf, int x, int y, int r, int g, int b, int a) {
        var seg = buf.segment();
        long off = buf.rowOffset(y) + (long) x * 4L;
        seg.set(JAVA_BYTE, off, (byte) r);
        seg.set(JAVA_BYTE, off + 1, (byte) g);
        seg.set(JAVA_BYTE, off + 2, (byte) b);
        seg.set(JAVA_BYTE, off + 3, (byte) a);
    }

    /// Reads one RGBA8 pixel as packed {@code 0xRRGGBBAA}.
    private static int rgba(PixelBuffer buf, int x, int y) {
        var seg = buf.segment();
        long off = buf.rowOffset(y) + (long) x * 4L;
        return ((seg.get(JAVA_BYTE, off) & 0xFF) << 24)
                | ((seg.get(JAVA_BYTE, off + 1) & 0xFF) << 16)
                | ((seg.get(JAVA_BYTE, off + 2) & 0xFF) << 8)
                | (seg.get(JAVA_BYTE, off + 3) & 0xFF);
    }

    /// Asserts exact match across all pixels (treating alpha=0 as {@code 0x00000000}).
    private static void assertExactMatch(PixelBuffer expected, PixelBuffer actual, String label) {
        for (int y = 0; y < expected.height(); y++) {
            for (int x = 0; x < expected.width(); x++) {
                int exp = rgba(expected, x, y);
                if ((exp & 0xFF) == 0) exp = 0;
                assertEquals(exp, rgba(actual, x, y), label + " at (" + x + ", " + y + ")");
            }
        }
    }

    /// Computes RGB mean squared error across two equal-sized RGBA8 buffers.
    private static double meanSquaredError(PixelBuffer a, PixelBuffer b) {
        long sum = 0;
        int n = a.width() * a.height();
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                int pa = rgba(a, x, y);
                int pb = rgba(b, x, y);
                int dr = ((pa >>> 24) & 0xFF) - ((pb >>> 24) & 0xFF);
                int dg = ((pa >>> 16) & 0xFF) - ((pb >>> 16) & 0xFF);
                int db = ((pa >>> 8) & 0xFF) - ((pb >>> 8) & 0xFF);
                sum += (long) dr * dr + (long) dg * dg + (long) db * db;
            }
        }
        return (double) sum / (n * 3.0);
    }
}
