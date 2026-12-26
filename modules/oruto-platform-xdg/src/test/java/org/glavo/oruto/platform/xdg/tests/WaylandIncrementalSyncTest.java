package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.xdg.internal.XdgSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Simulates two compositor slots without requiring a Wayland socket.
@NotNullByDefault
final class WaylandIncrementalSyncTest {
    /// Delayed release must catch up with every missed edit while preserving the gap.
    @Test void busySlotsRetainIndependentDamage() {
        var pixels = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var a = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var b = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var full = IntDamageRegion.of(new IntRect(0, 0, 128, 64));
        pixels.fill((byte) 1);
        assertEquals(pixels.byteSize(), XdgSurface.copyPixels(pixels, a, 128, full));
        pixels.asSlice(0, 8).fill((byte) 2);
        var pendingA = IntDamageRegion.of(new IntRect(0, 0, 2, 1));
        assertEquals(pixels.byteSize(), XdgSurface.copyPixels(pixels, b, 128, full));
        var pendingB = IntDamageRegion.EMPTY;
        for (int y = 60; y < 64; y++) {
            pixels.asSlice((y * 128 + 124) * 4L, 16).fill((byte) y);
            var damage = IntDamageRegion.of(new IntRect(124, y, 4, 1));
            pendingA = pendingA.unionBounded(damage);
            pendingB = pendingB.unionBounded(damage);
        }
        assertEquals(72, XdgSurface.copyPixels(pixels, a, 128, pendingA));
        assertEquals(64, XdgSurface.copyPixels(pixels, b, 128, pendingB));
        assertEquals(-1, pixels.mismatch(a));
        assertEquals(-1, pixels.mismatch(b));
    }
}
