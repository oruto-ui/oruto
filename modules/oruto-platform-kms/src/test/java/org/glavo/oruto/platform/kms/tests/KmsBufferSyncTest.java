package org.glavo.oruto.platform.kms.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.kms.internal.KmsBufferSync;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Double buffering with alternating heap and native storage and unequal pitches.
@NotNullByDefault
final class KmsBufferSyncTest {
    /// Fills only the pixels written by the renderer.
    private static void paint(MemorySegment pixels, int pitch, IntRect rect, int value) {
        for (int y = rect.y(); y < rect.bottom(); y++)
            pixels.asSlice((long) y * pitch + 4L * rect.x(), 4L * rect.width()).fill((byte) value);
    }

    /// Cross-checks every scanout with a single-buffer reference.
    @Test void animation() {
        var full = new IntRect(0, 0, 64, 32);
        var a = new IntRect(0, 0, 8, 8);
        var b = new IntRect(4, 0, 8, 8);
        var c = new IntRect(56, 24, 8, 8);
        try (var arena = Arena.ofConfined()) {
            for (int mode = 0; mode < 4; mode++) {
                var front = MemorySegment.ofArray(new byte[256 * 32]);
                var back = arena.allocate(280 * 32);
                var expected = MemorySegment.ofArray(new byte[256 * 32]);
                int source = 256, dest = 280;
                var pending = IntDamageRegion.of(full);
                for (int frame = 1; frame <= 14; frame++) {
                    var rect = mode == 0 ? full : mode == 1 || frame % 2 == 1 ? a : mode == 2 ? b : c;
                    paint(expected, 256, rect, frame);
                    paint(back, dest, rect, frame);
                    var result = KmsBufferSync.prepare(front, source, IntDamageRegion.EMPTY,
                            back, dest, pending, full, mode == 0 ? null : IntDamageRegion.of(rect));
                    long bytes = mode == 0 ? 0 : frame == 1 ? (2048 - 64) * 4
                            : mode == 1 ? 0 : mode == 2 ? 128 : 256;
                    assertEquals(bytes, result.copiedBytes());
                    for (int y = 0; y < 32; y++)
                        assertEquals(-1, expected.asSlice(y * 256L, 256).mismatch(back.asSlice(y * (long) dest, 256)));
                    pending = result.frontPending();
                    var swap = front;
                    front = back;
                    back = swap;
                    int pitch = source;
                    source = dest;
                    dest = pitch;
                }
            }
        }
    }
}
