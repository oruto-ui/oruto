package org.glavo.oruto.image.png.tests;

import static org.glavo.oruto.image.png.tests.PNGFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.png.APNGFrame;
import org.glavo.oruto.image.png.APNGImageEncoder;
import org.junit.jupiter.api.Test;

/// Verifies full APNG encoding, canvas compositing, dispose/blend ops, cover fallback, and malformed rejection.
final class APNGDecodeAndEncodeTest {
    private static PixelBuffer solid(int w, int h, int r, int g, int b, int a) {
        var buf = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        var seg = buf.segment();
        for (int y = 0; y < h; y++) {
            long row = buf.rowOffset(y);
            for (int x = 0; x < w; x++) {
                long off = row + x * 4L;
                seg.set(ValueLayout.JAVA_BYTE, off, (byte) r);
                seg.set(ValueLayout.JAVA_BYTE, off + 1, (byte) g);
                seg.set(ValueLayout.JAVA_BYTE, off + 2, (byte) b);
                seg.set(ValueLayout.JAVA_BYTE, off + 3, (byte) a);
            }
        }
        return buf;
    }

    private static int rgba(PixelBuffer p, int x, int y) {
        long off = p.rowOffset(y) + x * 4L;
        var s = p.segment();
        return ((s.get(ValueLayout.JAVA_BYTE, off) & 255) << 24)
                | ((s.get(ValueLayout.JAVA_BYTE, off + 1) & 255) << 16)
                | ((s.get(ValueLayout.JAVA_BYTE, off + 2) & 255) << 8)
                | (s.get(ValueLayout.JAVA_BYTE, off + 3) & 255);
    }

    private static byte[] actl(int numFrames, int numPlays) {
        return chunk("acTL", ByteBuffer.allocate(8).putInt(numFrames).putInt(numPlays).array());
    }

    private static byte[] fctl(int seq, int w, int h, int x, int y, int delayNum, int delayDen,
                               int disposeOp, int blendOp) {
        return chunk("fcTL", ByteBuffer.allocate(26)
                .putInt(seq).putInt(w).putInt(h).putInt(x).putInt(y)
                .putShort((short) delayNum).putShort((short) delayDen)
                .put((byte) disposeOp).put((byte) blendOp).array());
    }

    private static byte[] fdat(int seq, byte[] compressed) {
        byte[] payload = new byte[4 + compressed.length];
        ByteBuffer.wrap(payload).putInt(seq).put(compressed);
        return chunk("fdAT", payload);
    }

    @Test
    void roundTripsFourFrameAnimationWithAllDisposeAndBlendOpsAndRandomSeek() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var f0 = solid(4, 4, 255, 0, 0, 255);
             var f1 = solid(2, 2, 0, 0, 255, 255);
             var f2 = solid(2, 2, 0, 255, 0, 255);
             var f3 = solid(2, 2, 0, 0, 255, 128)) {
            APNGImageEncoder.encodeAnimation(List.of(
                    // Frame 0: full red canvas, NONE, SOURCE, delayDen=0 -> 1/100s * 5 = 50ms
                    new APNGFrame(f0, 0, 0, 5, 0, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                    // Frame 1: blue 2x2 at (1,1), PREVIOUS, SOURCE
                    new APNGFrame(f1, 1, 1, 1, 10, APNGFrame.DISPOSE_PREVIOUS, APNGFrame.BLEND_SOURCE),
                    // Frame 2: green 2x2 at (0,0), BACKGROUND, SOURCE (after PREVIOUS restored (1,1) to red!)
                    new APNGFrame(f2, 0, 0, 2, 10, APNGFrame.DISPOSE_BACKGROUND, APNGFrame.BLEND_SOURCE),
                    // Frame 3: semi-transparent blue over (0,0) (cleared to transparent!) and (1,1) (still red!)
                    new APNGFrame(f3, 0, 0, 3, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_OVER)
            ), 3, EncodeOptions.defaults(), out);
        }

        var wire = MemorySegment.ofArray(out.toByteArray());
        try (var session = CODECS.open(wire, DecodeOptions.defaults())) {
            var header = session.header();
            assertEquals(ContainerKind.ANIMATED, header.containerKind());
            assertEquals(4, header.frameCount());
            assertEquals(3, header.loopCount());
            assertEquals(4, header.entries().size());

            // Sequential decode.
            byte[][] expected = new byte[4][];
            try (var fr0 = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(50_000_000L, fr0.durationNanos());
                assertEquals(0xFF0000FF, rgba(fr0.pixels(), 1, 1));
                expected[0] = fr0.pixels().segment().toArray(ValueLayout.JAVA_BYTE);
            }
            try (var fr1 = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(100_000_000L, fr1.durationNanos());
                assertEquals(0x0000FFFF, rgba(fr1.pixels(), 1, 1));
                assertEquals(0xFF0000FF, rgba(fr1.pixels(), 0, 0));
                expected[1] = fr1.pixels().segment().toArray(ValueLayout.JAVA_BYTE);
            }
            try (var fr2 = Objects.requireNonNull(session.decodeNextFrame())) {
                // Frame 1's DISPOSE_PREVIOUS restored (1,1) back to red before frame 2 painted green at (0,0).
                assertEquals(0x00FF00FF, rgba(fr2.pixels(), 0, 0));
                assertEquals(0xFF0000FF, rgba(fr2.pixels(), 2, 2));
                expected[2] = fr2.pixels().segment().toArray(ValueLayout.JAVA_BYTE);
            }
            try (var fr3 = Objects.requireNonNull(session.decodeNextFrame())) {
                // Frame 2's DISPOSE_BACKGROUND cleared (0,0) to transparent; semi-blue OVER transparent -> (0,0,255,128).
                assertEquals(0x0000FF80, rgba(fr3.pixels(), 0, 0));
                // (1,1) was cleared to transparent too; (2,2) stays red.
                assertEquals(0xFF0000FF, rgba(fr3.pixels(), 2, 2));
                expected[3] = fr3.pixels().segment().toArray(ValueLayout.JAVA_BYTE);
            }
            assertNull(session.decodeNextFrame());

            // Random access backward & forward must match sequential pixels identically.
            for (int idx : new int[]{3, 1, 2, 0}) {
                try (var fr = session.decodeFrame(idx)) {
                    assertArrayEquals(expected[idx], fr.pixels().segment().toArray(ValueLayout.JAVA_BYTE));
                }
            }
        }
    }

    @Test
    void separateFallbackCoverIDATIsExcludedFromAnimationSequence() {
        // Fallback cover IDAT is green; animation frame 0 (fcTL seq=0 after IDAT) is red; frame 1 is blue.
        byte[] greenCover = zip(bytes(0, 0, 255, 0, 255));
        byte[] redFrame = zip(bytes(0, 255, 0, 0, 255));
        byte[] blueFrame = zip(bytes(0, 0, 0, 255, 255));

        byte[] wire = join(
                start(1, 1, 6, 8, 0),
                actl(2, 0),
                chunk("IDAT", greenCover),
                fctl(0, 1, 1, 0, 0, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                fdat(1, redFrame),
                fctl(2, 1, 1, 0, 0, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                fdat(3, blueFrame),
                end()
        );
        try (var session = CODECS.open(MemorySegment.ofArray(wire), DecodeOptions.defaults())) {
            assertEquals(ContainerKind.ANIMATED, session.header().containerKind());
            assertEquals(2, session.header().frameCount());
            assertEquals(0, session.header().loopCount());
            try (var f0 = session.decodeFrame(0)) {
                assertEquals(0xFF0000FF, rgba(f0.pixels(), 0, 0));
            }
            try (var f1 = session.decodeFrame(1)) {
                assertEquals(0x0000FFFF, rgba(f1.pixels(), 0, 0));
            }
        }
    }

    @Test
    void decodesIndexedPaletteAndSixteenBitAPNG() throws IOException {
        // Indexed palette + tRNS APNG (2 frames, 1x1).
        byte[] wireIdx = join(
                start(1, 1, 3, 8, 0),
                chunk("PLTE", bytes(255, 0, 0, 0, 0, 255)),
                chunk("tRNS", bytes(128, 255)),
                actl(2, 0),
                fctl(0, 1, 1, 0, 0, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                chunk("IDAT", zip(bytes(0, 0))),
                fctl(1, 1, 1, 0, 0, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                fdat(2, zip(bytes(0, 1))),
                end()
        );
        try (var session = CODECS.open(MemorySegment.ofArray(wireIdx), DecodeOptions.defaults())) {
            try (var f0 = session.decodeFrame(0)) {
                assertEquals(0xFF000080, rgba(f0.pixels(), 0, 0));
            }
            try (var f1 = session.decodeFrame(1)) {
                assertEquals(0x0000FFFF, rgba(f1.pixels(), 0, 0));
            }
        }

        // 16-bit RGBA APNG round-trip.
        var out16 = new ByteArrayOutputStream();
        try (var b0 = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
             var b1 = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA16_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            b0.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 0, (short) 40000);
            b0.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 6, (short) 65535);
            b1.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 4, (short) 50000);
            b1.segment().set(ValueLayout.JAVA_SHORT_UNALIGNED, 6, (short) 65535);
            APNGImageEncoder.encodeAnimation(List.of(
                    APNGFrame.of(b0, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE),
                    APNGFrame.of(b1, 1, 10, APNGFrame.DISPOSE_NONE, APNGFrame.BLEND_SOURCE)
            ), 0, EncodeOptions.defaults(), out16);
        }
        try (var session = CODECS.open(MemorySegment.ofArray(out16.toByteArray()), DecodeOptions.defaults())) {
            assertEquals(PixelFormat.RGBA16_UNORM, session.header().naturalPixelFormat());
            try (var f0 = session.decodeFrame(0)) {
                assertEquals(40000, Short.toUnsignedInt(f0.pixels().segment().get(ValueLayout.JAVA_SHORT_UNALIGNED, 0)));
            }
            try (var f1 = session.decodeFrame(1)) {
                assertEquals(50000, Short.toUnsignedInt(f1.pixels().segment().get(ValueLayout.JAVA_SHORT_UNALIGNED, 4)));
            }
        }
    }

    @Test
    void rejectsMalformedAPNGAndZipBombTextChunks() {
        byte[] px = zip(bytes(0, 255, 0, 0, 255));
        // Sequence gap: 0 -> 2.
        byte[] gap = join(start(1, 1, 6, 8, 0), actl(2, 0),
                fctl(0, 1, 1, 0, 0, 1, 10, 0, 0), chunk("IDAT", px),
                fctl(2, 1, 1, 0, 0, 1, 10, 0, 0), fdat(3, px), end());
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(gap)));

        // Subframe exceeds canvas bounds.
        byte[] oob = join(start(2, 2, 6, 8, 0), actl(2, 0),
                fctl(0, 2, 2, 0, 0, 1, 10, 0, 0), chunk("IDAT", zip(new byte[2 * (1 + 8)])),
                fctl(1, 2, 1, 1, 0, 1, 10, 0, 0), fdat(2, px), end());
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(oob)));

        // numFrames == 0.
        byte[] zeroFrames = join(start(1, 1, 6, 8, 0), actl(0, 0), chunk("IDAT", px), end());
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(zeroFrames)));

        // Unknown disposeOp / blendOp.
        byte[] badDispose = join(start(1, 1, 6, 8, 0), actl(1, 0),
                fctl(0, 1, 1, 0, 0, 1, 10, 3, 0), chunk("IDAT", px), end());
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badDispose)));

        byte[] badBlend = join(start(1, 1, 6, 8, 0), actl(1, 0),
                fctl(0, 1, 1, 0, 0, 1, 10, 0, 2), chunk("IDAT", px), end());
        assertThrows(CorruptImageException.class, () -> CODECS.readHeader(MemorySegment.ofArray(badBlend)));

        // Oversized zTXt zip bomb (> 1 MiB expanded).
        byte[] bomb = new byte[1024 * 1024 + 64];
        byte[] ztxtData = join(bytes('K', 0, 0), zip(bomb));
        byte[] bombWire = join(start(1, 1, 6, 8, 0), chunk("zTXt", ztxtData), chunk("IDAT", px), end());
        assertThrows(ImageLimitExceededException.class, () -> CODECS.readHeader(MemorySegment.ofArray(bombWire)));
    }
}
