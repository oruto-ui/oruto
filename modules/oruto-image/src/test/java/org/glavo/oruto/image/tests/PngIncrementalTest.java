package org.glavo.oruto.image.tests;

import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.image.AlphaMode.*;
import static org.glavo.oruto.image.DecodeStepKind.*;
import static org.glavo.oruto.image.tests.PngFixtures.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Native PNG events over cumulative prefixes.
@NotNullByDefault
class PngIncrementalTest {
    /// Palette and transparency are visible as soon as the IDAT length and type arrive.
    @Test
    void earlyHeader() {
        byte[] data = image(1, 1, 3, 1, bytes(0, 0), chunk("sRGB", bytes(0)),
                chunk("PLTE", bytes(1, 2, 3)), chunk("tRNS", bytes(4)));
        try (var session = CODECS.openIncremental(DecodeOptions.defaults())) {
            assertNull(session.header());
            session.updateData(MemorySegment.ofArray(data).asSlice(0, 81), false);
            assertEquals(NEED_MORE_DATA, session.stepDecode().kind());
            session.updateData(MemorySegment.ofArray(data).asSlice(0, 82), false);
            var step = session.stepDecode();
            assertEquals(HEADER_READY, step.kind());
            assertSame(session.header(), step.header());
            assertEquals(STRAIGHT, Objects.requireNonNull(step.header()).alphaMode());
            assertEquals(NEED_MORE_DATA, session.stepDecode().kind());
            session.updateData(MemorySegment.ofArray(data), true);
            var complete = session.stepDecode();
            assertEquals(FRAME_COMPLETE, complete.kind());
            try (var frame = Objects.requireNonNull(complete.frame())) {
                assertArrayEquals(bytes(1, 2, 3, 4), frame.pixels().segment().toArray(JAVA_BYTE));
            }
        }
    }

    /// Every nonempty early pass supplies an independently owned preview.
    @Test
    void progressive() {
        assertEquals(List.of(0, 1, 2, 3, 4, 5), feed(adam(17, 13), true, 3));
        assertEquals(List.of(0, 4, 5), feed(adam(2, 3), true, 1));
        assertEquals(List.of(0), feed(adam(1, 1), true, 2));
        assertEquals(List.of(0, 1, 2, 3, 4, 5), feed(adam(17, 13), true, 1000));
    }

    /// New scanlines can be consumed before the IDAT checksum or IEND arrives.
    @Test
    void serial() {
        byte[] raw = new byte[260];
        new Random(21).nextBytes(raw);
        for (int i = 0; i < raw.length; i += 13) {
            raw[i] = 0;
        }
        assertFalse(feed(image(12, 20, 0, 8, raw), false, 1).isEmpty());
    }

    /// Replaces backing arrays between steps to detect retained prefix views.
    private static List<Integer> feed(byte[] data, boolean adam, int stepSize) {
        var passes = new ArrayList<Integer>();
        boolean header = false;
        int rows = 0;
        try (var expected = CODECS.decode(MemorySegment.ofArray(data));
             var session = CODECS.openIncremental(DecodeOptions.defaults())) {
            for (int n = 1; ; n = Math.min(data.length, n + stepSize)) {
                var prefix = MemorySegment.ofArray(Arrays.copyOf(data, n));
                session.updateData(prefix, n == data.length);
                while (true) {
                    var event = session.stepDecode();
                    if (event.kind() == NEED_MORE_DATA) {
                        assertTrue(n < data.length);
                        break;
                    }
                    if (event.kind() == HEADER_READY) {
                        assertFalse(header);
                        header = true;
                        continue;
                    }
                    assertTrue(header);
                    try (var frame = Objects.requireNonNull(event.frame())) {
                        var actual = frame.pixels();
                        if (event.kind() == FRAME_COMPLETE) {
                            assertEquals(-1, expected.segment().mismatch(actual.segment()));
                            assertFalse(event.roughPass());
                            assertEquals(END_OF_IMAGE, session.stepDecode().kind());
                            return passes;
                        }
                        assertEquals(PARTIAL_FRAME_READY, event.kind());
                        passes.add(event.passIndex());
                        assertEquals(adam, event.roughPass());
                        if (adam) {
                            assertEquals(expected.height(), event.decodedRows());
                            if (event.passIndex() == 0) {
                                for (int y = 0; y < actual.height(); y++) {
                                    for (int x = 0; x < actual.width(); x++) {
                                        assertEquals(gray(x & ~7, y & ~7),
                                                actual.segment().get(JAVA_BYTE, actual.rowOffset(y) + x) & 255);
                                    }
                                }
                            }
                        } else {
                            assertEquals(0, event.passIndex());
                            assertTrue(event.decodedRows() > rows && event.decodedRows() < expected.height());
                            rows = event.decodedRows();
                            long size = (long) rows * actual.strideBytes();
                            assertEquals(-1, actual.segment().asSlice(0, size).mismatch(expected.segment().asSlice(0, size)));
                        }
                        actual.segment().fill((byte) 0);
                    }
                }
            }
        }
    }

    /// A late CRC failure frees working storage without invalidating a previously published preview.
    @Test
    void lateChecksumFailure() {
        byte[] data = adam(1, 1);
        data[data.length - 13] ^= 1;
        var allocated = new ArrayList<PixelBuffer>();
        var options = DecodeOptions.builder().allocator((w, h, f, a, c) -> {
            var buffer = PixelBufferAllocator.offHeap().allocate(w, h, f, a, c);
            allocated.add(buffer);
            return buffer;
        }).build();
        try (var session = CODECS.openIncremental(options)) {
            var input = MemorySegment.ofArray(data);
            session.updateData(input.asSlice(0, data.length - 16), false);
            assertEquals(HEADER_READY, session.stepDecode().kind());
            var event = session.stepDecode();
            assertEquals(PARTIAL_FRAME_READY, event.kind());
            try (var preview = Objects.requireNonNull(event.frame())) {
                session.updateData(input, true);
                assertThrows(CorruptImageException.class, session::stepDecode);
                assertTrue(allocated.getFirst().isClosed());
                assertEquals(gray(0, 0), preview.pixels().segment().get(JAVA_BYTE, 0));
            }
        }
        assertTrue(allocated.stream().allMatch(PixelBuffer::isClosed));
    }

    /// The automatic registry wrapper must close an active native decoder on cancellation.
    @Test
    void cancellationAndTruncation() {
        var cancellation = new CancellationSource();
        var allocated = new AtomicReference<PixelBuffer>();
        var options = DecodeOptions.builder().cancellationToken(cancellation.token()).allocator((w, h, f, a, c) -> {
            var buffer = PixelBufferAllocator.offHeap().allocate(w, h, f, a, c);
            allocated.set(buffer);
            return buffer;
        }).build();
        var data = MemorySegment.ofArray(image(1, 1, 0, 8, bytes(0, 42)));
        try (var session = CODECS.openIncremental(options)) {
            session.updateData(data.asSlice(0, data.byteSize() - 12), false);
            assertEquals(HEADER_READY, session.stepDecode().kind());
            assertEquals(NEED_MORE_DATA, session.stepDecode().kind());
            assertFalse(allocated.get().isClosed());
            cancellation.cancel();
            assertThrows(ImageDecodeCancelledException.class, session::stepDecode);
            assertTrue(allocated.get().isClosed());
        }
        try (var session = CODECS.openIncremental(ImageFormat.PNG, DecodeOptions.defaults())) {
            session.updateData(data.asSlice(0, data.byteSize() - 1), true);
            assertEquals(HEADER_READY, session.stepDecode().kind());
            assertThrows(CorruptImageException.class, session::stepDecode);
        }
        // BufferedDecodeSession must close its wrapped session on cancellation and decode errors.
        var bufCancel = new CancellationSource();
        var bufSession = CODECS.openIncremental(ImageFormat.QOI,
                DecodeOptions.builder().cancellationToken(bufCancel.token()).build());
        bufCancel.cancel();
        assertThrows(ImageDecodeCancelledException.class, () -> bufSession.updateData(data, true));
        assertThrows(IllegalStateException.class, bufSession::stepDecode);
    }
}
