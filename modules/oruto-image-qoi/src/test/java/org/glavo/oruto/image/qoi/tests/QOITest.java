package org.glavo.oruto.image.qoi.tests;

import org.glavo.oruto.base.*;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import java.lang.foreign.*;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.base.color.ColorSpace.*;
import static org.glavo.oruto.image.AlphaMode.*;
import static org.glavo.oruto.image.DecodeStepKind.*;
import static org.glavo.oruto.image.ImageFormat.QOI;
import static org.glavo.oruto.image.PixelFormat.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// QOI wire vectors, storage conversions and safety limits.
@NotNullByDefault
class QOITest {
    /// Built-ins only, independent of discovered providers.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();
    /// Big-endian packed channels.
    private static final ValueLayout.OfInt INT = JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Seven by ten with RUN, DIFF, LUMA, RGB, RGBA, INDEX and a final run.
    private static final String VECTOR = "716f6966000000070000000a0400"
            + "fd7faa88fe7f0000ffff00008004c2" + "0000000000000001";

    /// Creates writable independent samples.
    private static MemorySegment sample() {
        return MemorySegment.ofArray(HexFormat.of().parseHex(VECTOR));
    }

    /// Verifies exact wire bytes against independently specified pixels.
    @Test
    void allChunks() {
        var input = sample();
        assertEquals(QOI, CODECS.probe(input));
        try (var session = CODECS.open(input, DecodeOptions.defaults());
             var frame = Objects.requireNonNull(session.decodeNextFrame())) {
            assertEquals(7, session.header().width());
            assertEquals(10, session.header().height());
            var pixels = frame.pixels();
            for (int i = 0; i < 70; i++) {
                int expected = switch (i) {
                    case 63 -> 0x0b0b0bff;
                    case 64 -> 0x7f0000ff;
                    case 65 -> 0xff000080;
                    default -> i < 62 ? 255 : 0x010101ff;
                };
                assertEquals(expected, pixels.segment().get(INT, i * 4L));
            }
            assertEquals(VECTOR, HexFormat.of().formatHex(CODECS.encodeToBytes(QOI, pixels, EncodeOptions.defaults())));
            assertNull(session.decodeNextFrame());
            session.reset();
            try (var again = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(-1, pixels.segment().mismatch(again.pixels().segment()));
            }
            assertThrows(IndexOutOfBoundsException.class, () -> session.decodeFrame(1));
        }
    }

    /// A collision must replace the previous entry, including across row boundaries.
    @Test
    void collisionAndPadding() {
        try (var pixels = PixelBuffer.allocateHeap(3, 2, 15, BGRA8_UNORM, OPAQUE, LINEAR_SRGB)) {
            for (int y = 0; y < 2; y++) {
                for (int x = 0; x < 3; x++) {
                    pixels.segment().set(INT, pixels.rowOffset(y) + x * 4L, x == 1 ? 0x010141ff : 0x010101ff);
                }
            }
            var input = MemorySegment.ofArray(CODECS.encodeToBytes(QOI, pixels, EncodeOptions.defaults()));
            assertEquals(3, input.get(JAVA_BYTE, 12));
            assertEquals(1, input.get(JAVA_BYTE, 13));
            assertEquals(0xfe, input.get(JAVA_BYTE, 19) & 255);
            var options = DecodeOptions.builder().preferredPixelFormat(BGRA8_UNORM)
                    .allocator(PixelBufferAllocator.offHeapAligned(32)).build();
            try (var result = CODECS.decode(input, options)) {
                assertEquals(LINEAR_SRGB, result.colorSpace());
                assertEquals(OPAQUE, result.alphaMode());
                for (int y = 0; y < 2; y++) {
                    assertEquals(-1, result.segment().asSlice(result.rowOffset(y), 12)
                            .mismatch(pixels.segment().asSlice(pixels.rowOffset(y), 12)));
                }
            }
        }
    }

    /// Cropping allocates only selected pixels, still interpreting prior chunks.
    @Test
    void cropAndPremultiply() {
        var options = DecodeOptions.builder().sourceRegion(new IntRect(2, 9, 1, 1))
                .preferredAlphaMode(PREMULTIPLIED).preferredPixelFormat(BGRA8_UNORM).build();
        try (var pixel = CODECS.decode(sample(), options)) {
            assertEquals(4, pixel.byteSize());
            assertEquals(0x00008080, pixel.segment().get(INT, 0));
            var encoded = CODECS.encodeToBytes(QOI, pixel, EncodeOptions.defaults());
            try (var result = CODECS.decode(MemorySegment.ofArray(encoded))) {
                assertEquals(STRAIGHT, result.alphaMode());
                assertEquals(0xff000080, result.segment().get(INT, 0));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> CODECS.decode(sample(),
                DecodeOptions.builder().sourceRegion(new IntRect(6, 0, 2, 1)).build()));
        assertThrows(IllegalArgumentException.class, () -> CODECS.decode(sample(),
                DecodeOptions.builder().sourceRegion(IntRect.EMPTY).build()));
        assertThrows(UnsupportedImageFormatException.class, () -> CODECS.decode(sample(),
                DecodeOptions.builder().preferredPixelFormat(R8_UNORM).build()));
    }

    /// Random RGBA crosses staging block boundaries.
    @Test
    void randomPixels() {
        try (var pixels = PixelBuffer.allocateHeap(101, 71, RGBA8_UNORM, STRAIGHT, SRGB)) {
            byte[] bytes = new byte[(int) pixels.byteSize()];
            new Random(17).nextBytes(bytes);
            pixels.segment().copyFrom(MemorySegment.ofArray(bytes));
            var wire = CODECS.encodeToBytes(QOI, pixels, EncodeOptions.defaults());
            try (var result = CODECS.decode(MemorySegment.ofArray(wire))) {
                assertArrayEquals(bytes, result.segment().toArray(JAVA_BYTE));
            }
        }
    }

    /// Bad signatures, malformed chunks, excess runs and invalid trailers are rejected.
    @Test
    void corruption() {
        var bad = sample();
        bad.set(JAVA_BYTE, 0, (byte) 0);
        assertNull(CODECS.probe(bad));
        assertThrows(UnsupportedImageFormatException.class, () -> CODECS.decode(bad));
        assertThrows(CorruptImageException.class, () -> CODECS.findDecoder(QOI).readHeader(bad));
        for (int offset : new int[]{12, 13, 14, 28, 29}) {
            var data = sample();
            data.set(JAVA_BYTE, offset, (byte) 0xff);
            assertThrows(CorruptImageException.class, () -> CODECS.decode(data));
        }
        var overrun = sample();
        overrun.set(JAVA_BYTE, 28, (byte) 0xc3);
        assertThrows(CorruptImageException.class, () -> CODECS.decode(overrun));
        var data = sample();
        for (int i = 4; i < data.byteSize(); i++) {
            var prefix = data.asSlice(0, i);
            assertThrows(CorruptImageException.class, () -> CODECS.decode(prefix));
        }
        data.set(INT, 8, 0);
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(data));
    }

    /// Full-image bounds precede allocation, even with a small crop.
    @Test
    void limits() {
        var huge = sample();
        huge.set(INT, 4, -1);
        assertThrows(ImageLimitExceededException.class, () -> CODECS.readHeader(huge));
        huge.set(INT, 4, Integer.MAX_VALUE);
        huge.set(INT, 8, Integer.MAX_VALUE);
        var options = DecodeOptions.builder().maxDimension(Integer.MAX_VALUE).maxPixelBytes(Long.MAX_VALUE)
                .allocator((w, h, f, a, c) -> fail("Unexpected allocation")).build();
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(huge, options));
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(huge));
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(sample(), DecodeOptions.builder()
                .maxPixelBytes(279).sourceRegion(new IntRect(0, 0, 1, 1)).build()));
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(sample(), DecodeOptions.builder()
                .maxPixelBytes(280).allocator(PixelBufferAllocator.offHeapAligned(64)).build()));
        var allocated = new AtomicReference<PixelBuffer>();
        var padded = DecodeOptions.builder().maxPixelBytes(280).allocator((w, h, f, a, c) -> {
            var buffer = PixelBuffer.allocateOffHeap(w, h, 64, f, a, c);
            allocated.set(buffer);
            return buffer;
        }).build();
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(sample(), padded));
        assertTrue(allocated.get().isClosed());
    }

    /// Cancellation after allocation releases native memory before escaping.
    @Test
    void cancellation() {
        var source = new CancellationSource();
        var allocated = new AtomicReference<PixelBuffer>();
        var options = DecodeOptions.builder().cancellationToken(source.token()).allocator((w, h, f, a, c) -> {
            var buffer = PixelBufferAllocator.offHeap().allocate(w, h, f, a, c);
            allocated.set(buffer);
            source.cancel();
            return buffer;
        }).build();
        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.decode(sample(), options));
        assertTrue(allocated.get().isClosed());
        var readOnlyAllocated = new AtomicReference<PixelBuffer>();
        var readOnlyOptions = DecodeOptions.builder().allocator((w, h, f, a, c) -> {
            int stride = (int) f.minStrideBytes(w);
            var buffer = PixelBuffer.wrapBorrowed(
                    MemorySegment.ofArray(new byte[stride * h]).asReadOnly(), w, h, stride, f, a, c);
            readOnlyAllocated.set(buffer);
            return buffer;
        }).build();
        assertThrows(IllegalArgumentException.class, () -> CODECS.decode(sample(), readOnlyOptions));
        assertTrue(readOnlyAllocated.get().isClosed());
        try (var pixels = CODECS.decode(sample())) {
            assertThrows(OperationCancelledException.class, () -> CODECS.encodeToBytes(QOI, pixels,
                    EncodeOptions.builder().cancellationToken(source.token()).build()));
        }
    }

    /// Cumulative prefixes drive both automatic and explicit fallback sessions.
    @Test
    void incremental() {
        var input = sample();
        var options = DecodeOptions.defaults();
        var random = new Random(42);
        for (int mode = 0; mode < 3; mode++) {
            try (var session = mode == 2 ? CODECS.openIncremental(QOI, options) : CODECS.openIncremental(options);
                 var expected = CODECS.decode(input)) {
                assertNull(session.header());
                for (int offset = 0; offset < input.byteSize(); offset += mode == 0 ? 1 : random.nextInt(1, 8)) {
                    session.updateData(input.asSlice(0, offset), false);
                    assertEquals(NEED_MORE_DATA, session.stepDecode().kind());
                }
                session.updateData(input, true);
                assertEquals(HEADER_READY, session.stepDecode().kind());
                assertEquals(CODECS.readHeader(input), session.header());
                var step = session.stepDecode();
                assertEquals(FRAME_COMPLETE, step.kind());
                assertEquals(10, step.decodedRows());
                try (var frame = Objects.requireNonNull(step.frame())) {
                    assertEquals(-1, expected.segment().mismatch(frame.pixels().segment()));
                }
                assertEquals(END_OF_IMAGE, session.stepDecode().kind());
                assertEquals(END_OF_IMAGE, session.stepDecode().kind());
            }
        }
        // BufferedDecodeSession must close its wrapped session on cancellation and decode errors.
        var bufCancel = new CancellationSource();
        var bufSession = CODECS.openIncremental(QOI,
                DecodeOptions.builder().cancellationToken(bufCancel.token()).build());
        bufCancel.cancel();
        assertThrows(ImageDecodeCancelledException.class, () -> bufSession.updateData(input, true));
        assertThrows(IllegalStateException.class, bufSession::stepDecode);
    }
}
