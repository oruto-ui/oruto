package org.glavo.oruto.image.png.tests;

import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.image.AlphaMode.*;
import static org.glavo.oruto.image.PixelFormat.*;
import static org.glavo.oruto.image.png.tests.PNGFixtures.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// PNG structural failures, allocation limits and cleanup.
@NotNullByDefault
class PNGValidationTest {
    /// Verifies malformed input is reported as a codec error.
    private static void corrupt(byte[]... fragments) {
        var source = MemorySegment.ofArray(join(fragments));
        assertThrows(CorruptImageException.class, () -> CODECS.decode(source));
    }

    /// Mandatory chunks, lengths, order and checksums are enforced.
    @Test
    void structure() {
        byte[] head = start(1, 1, 0, 8, 0);
        byte[] data = chunk("IDAT", zip(bytes(0, 1)));
        byte[] ancillary = chunk("abCD", bytes(1, 2));
        byte[] wire = join(head, ancillary, data, end());
        var source = MemorySegment.ofArray(wire);
        try (var decoded = CODECS.decode(source)) {
            assertEquals(1, decoded.segment().get(JAVA_BYTE, 0));
        }
        wire[0] = 0;
        assertNull(CODECS.probe(source));
        assertThrows(CorruptImageException.class,
                () -> Objects.requireNonNull(CODECS.findDecoder(ImageFormat.PNG)).readHeader(source));
        corrupt(head, chunk("AbCD", bytes()), data, end());
        corrupt(head, data, ancillary, data, end());
        corrupt(head, Arrays.copyOfRange(head, 8, head.length), data, end());
        corrupt(head, end());
        corrupt(head, data);
        corrupt(head, data, chunk("IEND", bytes(0)));
        corrupt(head, data, end(), bytes(0));
        corrupt(head, Arrays.copyOf(data, data.length - 5));
        corrupt(start(1, 1, 0, 8, 2), data, end());
        corrupt(start(0, 1, 0, 8, 0), data, end());
        corrupt(start(1, 1, 2, 4, 0), data, end());
        corrupt(start(1, 1, 3, 16, 0), data, end());
        ancillary[9]++;
        corrupt(head, ancillary, data, end());
        data[data.length - 1]++;
        corrupt(head, data, end());
        head[8] = -1;
        corrupt(head, end());
    }

    /// Palette indices, transparency and color chunk constraints are validated.
    @Test
    void metadata() {
        var palette = chunk("PLTE", bytes(1, 2, 3));
        var alpha = chunk("tRNS", bytes(13));
        var row = bytes(0, 0);
        corrupt(image(1, 1, 3, 1, row));
        corrupt(image(1, 1, 3, 1, bytes(0, 128), palette));
        corrupt(image(1, 1, 3, 1, row, chunk("PLTE", bytes(1, 2))));
        corrupt(image(1, 1, 3, 1, row, alpha, palette));
        corrupt(image(1, 1, 3, 1, row, palette, chunk("tRNS", bytes(1, 2))));
        corrupt(image(1, 1, 0, 8, row, palette));
        corrupt(image(1, 1, 0, 8, row, alpha));
        corrupt(image(1, 1, 2, 8, bytes(0, 1, 2, 3), alpha));
        corrupt(image(1, 1, 4, 8, bytes(0, 1, 2), alpha));
        corrupt(image(1, 1, 6, 8, bytes(0, 1, 2, 3, 4), alpha));
        corrupt(image(1, 1, 0, 8, row, chunk("cICP", bytes(1))));
        corrupt(image(1, 1, 0, 8, row, chunk("cHRM", bytes(1))));
        corrupt(image(1, 1, 0, 8, row, chunk("sRGB", bytes(4))));
        corrupt(image(1, 1, 0, 8, row, chunk("gAMA", bytes(1))));
        corrupt(image(1, 1, 0, 8, row, chunk("iCCP", bytes(0, 0, 1))));
    }

    /// Raw scanline size and compressed stream termination are independent constraints.
    @Test
    void zlib() {
        var prefix = start(1, 1, 0, 8, 0);
        var good = zip(bytes(0, 33));
        corrupt(prefix, chunk("IDAT", join(good, bytes(0))), end());
        corrupt(prefix, chunk("IDAT", good), chunk("IDAT", bytes(0)), end());
        corrupt(prefix, chunk("IDAT", Arrays.copyOf(good, good.length - 1)), end());
        good[good.length - 1]++;
        corrupt(prefix, chunk("IDAT", good), end());
        corrupt(image(1, 1, 0, 8, bytes(0)));
        corrupt(image(1, 1, 0, 8, bytes(5, 1)));
        corrupt(image(1, 1, 0, 8, new byte[4 * 1024 * 1024]));
        corrupt(join(start(1, 1, 0, 8, 1), chunk("IDAT", zip(bytes(0, 10, 0))), end()));
        var profile = chunk("iCCP", join(bytes('p', 0, 0), zip(new byte[4 * 1024 * 1024 + 1])));
        var bomb = MemorySegment.ofArray(image(1, 1, 0, 8, bytes(0, 0), profile));
        assertThrows(ImageLimitExceededException.class, () -> CODECS.readHeader(bomb));
    }

    /// Limits apply before allocation and after unknown allocator padding.
    @Test
    void budgets() {
        var noAllocation = DecodeOptions.builder().sourceRegion(new IntRect(0, 0, 1, 1))
                .allocator((w, h, f, a, c) -> fail("Unexpected allocation")).build();
        for (int width : new int[]{-1, Integer.MAX_VALUE, 16384}) {
            var source = MemorySegment.ofArray(image(width, 16384, 6, 16, bytes(0)));
            assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(source, noAllocation));
        }
        var input = MemorySegment.ofArray(adam(7, 9));
        var padded = DecodeOptions.builder().allocator(PixelBufferAllocator.offHeapAligned(64))
                .maxPixelBytes(63).build();
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(input, padded));
        var allocated = new AtomicReference<PixelBuffer>();
        var custom = DecodeOptions.builder().maxPixelBytes(63).allocator((w, h, f, a, c) -> {
            var buffer = PixelBuffer.allocateOffHeap(w, h, 20, f, a, c);
            allocated.set(buffer);
            return buffer;
        }).build();
        assertThrows(ImageLimitExceededException.class, () -> CODECS.decode(input, custom));
        assertTrue(allocated.get().isClosed());
    }

    /// Unsupported output and input semantics are rejected explicitly.
    @Test
    void formats() {
        var wire = MemorySegment.ofArray(image(1, 1, 6, 8, bytes(0, 1, 2, 3, 4)));
        for (var options : List.of(DecodeOptions.builder().preferredPixelFormat(R8_UNORM).build(),
                DecodeOptions.builder().preferredPixelFormat(RGBA16_FLOAT).build(),
                DecodeOptions.builder().preferredAlphaMode(OPAQUE).build())) {
            assertThrows(UnsupportedImageFormatException.class, () -> CODECS.decode(wire, options));
        }
        for (var format : List.of(R8_UNORM, RGBA16_FLOAT)) {
            try (var pixels = PixelBuffer.allocateHeap(1, 1, format, STRAIGHT, ColorSpace.SRGB)) {
                assertThrows(UnsupportedImageFormatException.class,
                        () -> CODECS.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults()));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> CODECS.decode(wire,
                DecodeOptions.builder().sourceRegion(IntRect.EMPTY).build()));
    }

    /// Cancellation during allocation closes output. Cancellation during IDAT writes stops the encoder.
    @Test
    void cancellation() {
        var cancel = new CancellationSource();
        var allocated = new AtomicReference<PixelBuffer>();
        var options = DecodeOptions.builder().cancellationToken(cancel.token()).allocator((w, h, f, a, c) -> {
            var buffer = PixelBufferAllocator.offHeap().allocate(w, h, f, a, c);
            allocated.set(buffer);
            cancel.cancel();
            return buffer;
        }).build();
        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.decode(MemorySegment.ofArray(adam(7, 9)), options));
        assertTrue(allocated.get().isClosed());
        var stop = new CancellationSource();
        var encoding = EncodeOptions.builder().compressionLevel(0).cancellationToken(stop.token()).build();
        try (var pixels = PixelBuffer.allocateHeap(512, 512, RGBA8_UNORM, OPAQUE, ColorSpace.SRGB)) {
            assertThrows(ImageDecodeCancelledException.class, () -> CODECS.encode(ImageFormat.PNG, pixels, encoding,
                    new CancellingStream(stop)));
        }
    }

    /// Requests cancellation after receiving compressed payload.
    @NotNullByDefault
    private static final class CancellingStream extends OutputStream {
        /// Encoder cancellation source.
        private final CancellationSource stop;

        /// Connects this sink to the encoder.
        CancellingStream(CancellationSource stop) {
            this.stop = stop;
        }

        /// Ignores individual header bytes.
        @Override
        public void write(int value) {
        }

        /// Cancels during a full data chunk.
        @Override
        public void write(byte[] data, int offset, int length) {
            if (length == 32768) {
                stop.cancel();
            }
        }
    }
}
