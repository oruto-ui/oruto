package org.glavo.oruto.image.png.tests;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.image.AlphaMode.*;
import static org.glavo.oruto.image.PixelFormat.*;
import static org.glavo.oruto.image.png.tests.PNGFixtures.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Static PNG wire representations and pixel conversions.
@NotNullByDefault
class PNGTest {
    /// Compares packed active rows independently of input padding or channel order.
    @Test
    void roundTrips() {
        for (var format : List.of(R8_UNORM, RGBA8_UNORM, BGRA8_UNORM, RGBA16_UNORM)) {
            for (var alpha : AlphaMode.values()) {
                if (format == R8_UNORM && alpha != OPAQUE) {
                    continue;
                }
                for (int level : new int[]{0, 6}) {
                    for (int width : new int[]{1, 17}) {
                        roundTrip(format, alpha, level, width, width == 1 ? 1 : 9);
                    }
                }
            }
        }
        roundTrip(RGBA8_UNORM, STRAIGHT, 6, 301, 111);
    }

    /// Generates valid premultiplied inputs including fully transparent pixels.
    private static void roundTrip(PixelFormat format, AlphaMode alpha, int level, int width, int height) {
        int bytes = width * format.bytesPerPixel();
        var random = new Random(1357);
        try (var source = PixelBuffer.allocateHeap(width, height, bytes + 3, format, alpha, ColorSpace.SRGB)) {
            var segment = source.segment();
            byte[] data = new byte[(int) source.byteSize()];
            random.nextBytes(data);
            segment.copyFrom(MemorySegment.ofArray(data));
            int size = format == RGBA16_UNORM ? 2 : 1;
            int max = size == 2 ? 65535 : 255;
            if (format != R8_UNORM) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int a = alpha == OPAQUE ? max : x == 0 ? 0 : random.nextInt(max + 1);
                        for (int i = 0; i < 4; i++) {
                            long pos = source.rowOffset(y) + (4L * x + i) * size;
                            int v = i == 3 ? a : random.nextInt((alpha == PREMULTIPLIED ? a : max) + 1);
                            if (size == 1) {
                                segment.set(JAVA_BYTE, pos, (byte) v);
                            } else {
                                segment.set(JAVA_SHORT_UNALIGNED, pos, (short) v);
                            }
                        }
                    }
                }
            }
            var wire = CODECS.encodeToBytes(ImageFormat.PNG, source, EncodeOptions.builder().compressionLevel(level).build());
            assertEquals(format == R8_UNORM ? 0 : alpha == OPAQUE ? 2 : 6, wire[25]);
            assertEquals(size * 8, wire[24]);
            var options = DecodeOptions.builder().preferredPixelFormat(format).preferredAlphaMode(alpha)
                    .allocator(PixelBufferAllocator.offHeapAligned(32)).build();
            try (var decoded = CODECS.decode(MemorySegment.ofArray(wire), options)) {
                assertEquals(format, decoded.pixelFormat());
                assertEquals(alpha, decoded.alphaMode());
                for (int y = 0; y < height; y++) {
                    assertEquals(-1, segment.asSlice(source.rowOffset(y), bytes)
                            .mismatch(decoded.segment().asSlice(decoded.rowOffset(y), bytes)));
                }
            }
        }
    }

    /// Returns one tightly packed decoded image.
    private static byte[] decode(byte[] wire) {
        try (var image = CODECS.decode(MemorySegment.ofArray(wire))) {
            return image.segment().toArray(JAVA_BYTE);
        }
    }

    /// Packed grayscale and indexed rows use the high bits first.
    @Test
    void packedSamples() {
        for (int depth : new int[]{1, 2, 4, 8}) {
            int max = (1 << depth) - 1;
            int next = depth == 1 ? 1 : 1 << (depth - 2);
            byte[] gray = depth == 8 ? bytes(0, 0, next, max)
                    : depth == 4 ? bytes(0, 4, 240) : depth == 2 ? bytes(0, 28) : bytes(0, 96);
            assertArrayEquals(bytes(0, next * 255 / max, 255), decode(image(3, 1, 0, depth, gray)));
            byte[] key = chunk("tRNS", bytes(0, max));
            byte[] one = bytes(0, max << (8 - depth));
            assertArrayEquals(bytes(255, 255, 255, 0), decode(image(1, 1, 0, depth, one, key)));
            byte[] indices = depth == 8 ? bytes(0, 0, 1) : bytes(0, 1 << (8 - 2 * depth));
            byte[] palette = chunk("PLTE", bytes(1, 2, 3, 4, 5, 6));
            byte[] wire = image(2, 1, 3, depth, indices, palette, chunk("tRNS", bytes(72)));
            assertArrayEquals(bytes(1, 2, 3, 72, 4, 5, 6, 255), decode(wire));
        }
    }

    /// Transparency is compared at source depth and 16-bit output uses native order.
    @Test
    void trueColorAndGrayAlpha() {
        assertArrayEquals(bytes(7, 7, 7, 89), decode(image(1, 1, 4, 8, bytes(0, 7, 89))));
        assertArrayEquals(bytes(1, 2, 3, 0), decode(image(1, 1, 2, 8, bytes(0, 1, 2, 3),
                chunk("tRNS", bytes(0, 1, 0, 2, 0, 3)))));
        var rgb = bytes(18, 52, 86, 120, 154, 188);
        var trns = chunk("tRNS", rgb);
        var wire = image(1, 1, 2, 16, join(bytes(0), rgb), trns);
        assertArrayEquals(nativeRGBA(0x1234, 0x5678, 0x9abc, 0), decode(wire));
        rgb[1]++;
        assertArrayEquals(nativeRGBA(0x1235, 0x5678, 0x9abc, 65535),
                decode(image(1, 1, 2, 16, join(bytes(0), rgb), trns)));
        var gray = image(1, 1, 0, 16, bytes(0, 0x12, 0xff));
        assertArrayEquals(nativeRGBA(0x12ff, 0x12ff, 0x12ff, 65535), decode(gray));
        assertArrayEquals(nativeRGBA(0x12ff, 0x12ff, 0x12ff, 0),
                decode(image(1, 1, 0, 16, bytes(0, 18, 255), chunk("tRNS", bytes(18, 255)))));
        assertArrayEquals(nativeRGBA(0x12ff, 0x12ff, 0x12ff, 0xf00d),
                decode(image(1, 1, 4, 16, bytes(0, 18, 255, 240, 13))));
        try (var result = CODECS.decode(MemorySegment.ofArray(gray),
                DecodeOptions.builder().preferredPixelFormat(R8_UNORM).build())) {
            assertEquals(19, result.segment().get(JAVA_BYTE, 0));
        }
        var low = image(1, 1, 6, 8, bytes(0, 1, 2, 3, 128));
        try (var result = CODECS.decode(MemorySegment.ofArray(low),
                DecodeOptions.builder().preferredPixelFormat(RGBA16_UNORM).build())) {
            assertArrayEquals(nativeRGBA(257, 514, 771, 32896), result.segment().toArray(JAVA_BYTE));
        }
    }

    /// Packs expected native-short channels independently of the codec.
    private static byte[] nativeRGBA(int r, int g, int b, int a) {
        return ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putShort((short) r).putShort((short) g)
                .putShort((short) b).putShort((short) a).array();
    }

    /// Hand-computed residuals reconstruct the same two rows for each filter.
    @Test
    void filtersAndSplitData() {
        byte[][] residuals = {bytes(90, 40, 75), bytes(90, -50, 35), bytes(80, -10, -25),
                bytes(85, -30, 5), bytes(80, -50, -25)};
        for (int filter = 0; filter < 5; filter++) {
            byte[] data = zip(join(bytes(0, 10, 50, 100, filter), residuals[filter]));
            byte[] wire = join(start(3, 2, 0, 8, 0), chunk("IDAT", Arrays.copyOf(data, 1)),
                    chunk("IDAT", bytes()), chunk("IDAT", Arrays.copyOfRange(data, 1, data.length)), end());
            assertArrayEquals(bytes(10, 50, 100, 90, 40, 75), decode(wire));
        }
    }

    /// Empty passes consume no bytes and crops preserve the full-image coordinates.
    @Test
    void interlaceAndCrop() {
        for (int[] size : new int[][]{{1, 1}, {2, 3}, {7, 9}, {17, 13}}) {
            int width = size[0], height = size[1];
            byte[] wire = adam(width, height);
            byte[] expected = new byte[width * height];
            byte[] plain = new byte[(width + 1) * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    expected[y * width + x] = plain[y * (width + 1) + x + 1] = (byte) gray(x, y);
                }
            }
            assertArrayEquals(expected, decode(wire));
            int left = width / 3, top = height / 3;
            var crop = new IntRect(left, top, width - left, height - top);
            for (var encoded : List.of(wire, image(width, height, 0, 8, plain))) {
                var options = DecodeOptions.builder().sourceRegion(crop).build();
                try (var result = CODECS.decode(MemorySegment.ofArray(encoded), options)) {
                    assertEquals(crop.width(), result.width());
                    assertEquals(crop.height(), result.height());
                    for (int y = 0; y < result.height(); y++) {
                        for (int x = 0; x < result.width(); x++) {
                            assertEquals(gray(x + left, y + top), result.segment().get(JAVA_BYTE, result.rowOffset(y) + x) & 255);
                        }
                    }
                }
            }
        }
    }
}
