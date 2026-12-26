package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.lang.foreign.MemorySegment;

/// Result of preparing the next scanout. The synchronized back buffer has no pending pixels.
@NotNullByDefault
public record KmsBufferSync(IntDamageRegion frontPending, long copiedBytes) {
    /// Copies stale pixels except those already overwritten by this render.
    public static KmsBufferSync prepare(MemorySegment front, int frontPitch, IntDamageRegion frontPending,
                                        MemorySegment back, int backPitch, IntDamageRegion backPending,
                                        IntRect bounds, @Nullable IntDamageRegion damage) {
        var repaint = damage == null ? IntDamageRegion.of(bounds) : damage.intersect(bounds);
        var missing = backPending.intersect(bounds).subtract(repaint);
        for (var r : missing.rects()) {
            long x = r.x() * 4L;
            for (int y = r.y(); y < r.bottom(); y++) {
                MemorySegment.copy(front, (long) y * frontPitch + x, back, (long) y * backPitch + x, r.width() * 4L);
            }
        }
        return new KmsBufferSync(frontPending.unionBounded(repaint), missing.totalPixels() * 4L);
    }
}
