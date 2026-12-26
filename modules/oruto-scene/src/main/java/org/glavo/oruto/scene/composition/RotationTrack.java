package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Rotation interpolated over one traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public record RotationTrack(long slotId, float pivotX, float pivotY, float fromRadians, float toRadians,
                            long startTimeNanos, long durationNanos, CompositionCurve curve,
                            CompositionRepeat repeat) implements CompositionTrack {
    /// Requires a positive slot and duration and finite endpoints.
    public RotationTrack {
        Objects.requireNonNull(curve);
        Objects.requireNonNull(repeat);
        if (slotId <= 0 || durationNanos <= 0
                || !Float.isFinite(pivotX)
                || !Float.isFinite(pivotY)
                || !Float.isFinite(fromRadians)
                || !Float.isFinite(toRadians)) {
            throw new IllegalArgumentException("Invalid rotation track");
        }
    }
}
