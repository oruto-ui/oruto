package org.glavo.oruto.image.gif.tests;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CorruptImageException;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.DecodeStepKind;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.gif.AnimatedGIFEncoder;
import org.glavo.oruto.image.gif.GIFFrame;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Tests streaming incremental GIF decoding, cooperative cancellation, corruption rejection,
/// and resource-limit defenses against malicious LZW/frame bombs.
@NotNullByDefault
final class GIFIncrementalAndSecurityTest {
    /// Shared default codec registry.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    /// Feeds a multi-frame GIF in 17-byte chunks and asserts progressive events and exact pixels.
    @Test
    void incrementalSessionDecodesMultiFrameStreamProgressively() {
        byte[] wire;
        byte[][] expectedBytes = new byte[3][];
        try (var f0 = solid(8, 8, 255, 0, 0, 255);
             var f1 = solid(8, 8, 0, 255, 0, 255);
             var f2 = solid(8, 8, 0, 0, 255, 255)) {
            expectedBytes[0] = f0.segment().toArray(JAVA_BYTE);
            expectedBytes[1] = f1.segment().toArray(JAVA_BYTE);
            expectedBytes[2] = f2.segment().toArray(JAVA_BYTE);
            wire = AnimatedGIFEncoder.encodeAnimationToBytes(List.of(
                    new GIFFrame(f0, 40_000_000L),
                    new GIFFrame(f1, 60_000_000L),
                    new GIFFrame(f2, 80_000_000L)
            ), 2, EncodeOptions.defaults());
        }

        boolean sawHeader = false;
        boolean sawNeedMore = false;
        boolean sawEnd = false;
        var decodedFrames = new ArrayList<byte[]>();
        var durations = new ArrayList<Long>();

        try (var session = CODECS.openIncremental(ImageFormat.GIF, DecodeOptions.defaults())) {
            for (int len = 17; ; len = Math.min(wire.length, len + 17)) {
                boolean eos = len == wire.length;
                session.updateData(MemorySegment.ofArray(Arrays.copyOf(wire, len)), eos);
                while (true) {
                    var step = session.stepDecode();
                    if (step.kind() == DecodeStepKind.NEED_MORE_DATA) {
                        sawNeedMore = true;
                        break;
                    }
                    if (step.kind() == DecodeStepKind.HEADER_READY) {
                        sawHeader = true;
                        assertNotNull(step.header());
                        assertEquals(8, step.header().width());
                        assertEquals(8, step.header().height());
                    } else if (step.kind() == DecodeStepKind.FRAME_COMPLETE) {
                        try (var frame = Objects.requireNonNull(step.frame())) {
                            decodedFrames.add(frame.pixels().segment().toArray(JAVA_BYTE));
                            durations.add(frame.durationNanos());
                        }
                    } else if (step.kind() == DecodeStepKind.END_OF_IMAGE) {
                        sawEnd = true;
                        assertNotNull(step.header());
                        assertEquals(3, step.header().frameCount());
                        assertEquals(2, step.header().loopCount());
                        break;
                    }
                }
                if (eos) {
                    break;
                }
            }
        }

        assertTrue(sawNeedMore, "Expected NEED_MORE_DATA while streaming");
        assertTrue(sawHeader, "Expected HEADER_READY");
        assertTrue(sawEnd, "Expected END_OF_IMAGE");
        assertEquals(3, decodedFrames.size());
        assertEquals(List.of(40_000_000L, 60_000_000L, 80_000_000L), durations);
        for (int i = 0; i < 3; i++) {
            assertArrayEquals(expectedBytes[i], decodedFrames.get(i), "Incremental frame " + i);
        }
    }

    /// Verifies cooperative cancellation stops decoding cleanly in both regular and incremental sessions.
    @Test
    void cancellationTokenAbortsRegularAndIncrementalDecoding() {
        byte[] wire;
        try (var f0 = solid(4, 4, 255, 128, 0, 255)) {
            wire = CODECS.encodeToBytes(ImageFormat.GIF, f0, EncodeOptions.defaults());
        }
        var cancel = new CancellationSource();
        cancel.cancel();
        var opts = DecodeOptions.builder().cancellationToken(cancel.token()).build();

        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.decode(wire, opts));
        assertThrows(ImageDecodeCancelledException.class, () -> CODECS.openIncremental(ImageFormat.GIF, opts)
                .updateData(MemorySegment.ofArray(wire), true));
    }

    /// Rejects truncated headers, truncated sub-blocks, and premature EOF cleanly.
    @Test
    void rejectsTruncatedHeadersAndSubBlocks() {
        byte[] valid;
        try (var f0 = solid(4, 4, 10, 20, 30, 255)) {
            valid = CODECS.encodeToBytes(ImageFormat.GIF, f0, EncodeOptions.defaults());
        }
        assertThrows(CorruptImageException.class,
                () -> CODECS.readHeader(Arrays.copyOf(valid, 8)));
        assertThrows(CorruptImageException.class,
                () -> CODECS.decode(Arrays.copyOf(valid, valid.length - 3)));

        // Incremental session must fail on truncated sealed input.
        byte[] truncated = Arrays.copyOf(valid, valid.length - 3);
        try (var session = CODECS.openIncremental(ImageFormat.GIF, DecodeOptions.defaults())) {
            session.updateData(MemorySegment.ofArray(truncated), true);
            assertThrows(CorruptImageException.class, () -> {
                while (session.stepDecode().kind() != DecodeStepKind.END_OF_IMAGE) {
                    // Drain until error.
                }
            });
        }
    }

    /// Rejects illegal LZW minimum code sizes (0, 1, 9, 255).
    @Test
    void rejectsInvalidLZWMinCodeSize() {
        for (int bad : new int[]{0, 1, 9, 255}) {
            var out = new ByteArrayOutputStream();
            out.writeBytes("GIF89a".getBytes(StandardCharsets.US_ASCII));
            out.writeBytes(new byte[]{1, 0, 1, 0, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0});
            out.writeBytes(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, (byte) bad, 1, 0, 0, 0x3B});
            assertThrows(CorruptImageException.class,
                    () -> CODECS.decode(out.toByteArray()),
                    "minCodeSize=" + bad);
        }
    }

    /// Rejects out-of-range LZW codes and KwKwK without a previous code.
    @Test
    void rejectsCorruptLZWCodes() {
        // Out-of-range code (7 when clear=4, eoi=5, nextCode=6).
        byte[] badRange = buildSinglePixelGIF(2, new byte[]{0x04 | (0x07 << 3), 0x00});
        assertThrows(CorruptImageException.class, () -> CODECS.decode(badRange));

        // KwKwK (code 6 == nextCode) with prevCode == -1 immediately after clearCode (4).
        byte[] badKwKwK = buildSinglePixelGIF(2, new byte[]{0x04 | (0x06 << 3), 0x00});
        assertThrows(CorruptImageException.class, () -> CODECS.decode(badKwKwK));
    }

    /// Enforces {@code maxDimension}, {@code maxPixelBytes}, and {@code maxFrameCount} limits.
    @Test
    void enforcesDimensionPixelByteAndFrameCountLimits() {
        byte[] bombHeader = {
                'G', 'I', 'F', '8', '9', 'a',
                (byte) 0xE8, 0x03, // 1000 width
                (byte) 0xE8, 0x03, // 1000 height
                0x00, 0x00, 0x00,
                0x3B
        };
        var dimLimit = DecodeOptions.builder().maxDimension(500).build();
        assertThrows(ImageLimitExceededException.class,
                () -> CODECS.open(MemorySegment.ofArray(bombHeader), dimLimit));

        var byteLimit = DecodeOptions.builder().maxPixelBytes(1024).build();
        assertThrows(ImageLimitExceededException.class,
                () -> CODECS.open(MemorySegment.ofArray(bombHeader), byteLimit));

        // 4-frame animation rejected by maxFrameCount = 2.
        byte[] anim;
        try (var f = solid(2, 2, 100, 150, 200, 255)) {
            anim = AnimatedGIFEncoder.encodeAnimationToBytes(List.of(
                    new GIFFrame(f, 10_000_000L),
                    new GIFFrame(f, 10_000_000L),
                    new GIFFrame(f, 10_000_000L),
                    new GIFFrame(f, 10_000_000L)
            ), 0, EncodeOptions.defaults());
        }
        var frameLimit = DecodeOptions.builder().maxFrameCount(2).build();
        assertThrows(ImageLimitExceededException.class,
                () -> CODECS.open(MemorySegment.ofArray(anim), frameLimit));
    }

    /// Builds a minimal 1x1 GIF89a containing raw LZW payload bytes.
    private static byte[] buildSinglePixelGIF(int minCodeSize, byte[] lzwPayload) {
        var out = new ByteArrayOutputStream();
        out.writeBytes("GIF89a".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(new byte[]{1, 0, 1, 0, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0});
        out.writeBytes(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, (byte) minCodeSize});
        out.write(lzwPayload.length);
        out.writeBytes(lzwPayload);
        out.write(0);
        out.write(0x3B);
        return out.toByteArray();
    }

    /// Allocates a solid-color RGBA8 pixel buffer.
    private static PixelBuffer solid(int w, int h, int r, int g, int b, int a) {
        var buf = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        var seg = buf.segment();
        for (int y = 0; y < h; y++) {
            long row = buf.rowOffset(y);
            for (int x = 0; x < w; x++) {
                long off = row + (long) x * 4L;
                seg.set(JAVA_BYTE, off, (byte) r);
                seg.set(JAVA_BYTE, off + 1, (byte) g);
                seg.set(JAVA_BYTE, off + 2, (byte) b);
                seg.set(JAVA_BYTE, off + 3, (byte) a);
            }
        }
        return buf;
    }
}
