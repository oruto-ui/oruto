package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Scale interpolated over one traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScaleTrack(long slotId, float pivotX, float pivotY, float fromScaleX, float fromScaleY, float toScaleX, float toScaleY,
                            long startTimeNanos, long durationNanos, CompositionCurve curve,
                            CompositionRepeat repeat) implements CompositionTrack {
    /// Requires a positive slot and duration and finite endpoints.
    public ScaleTrack {
        Objects.requireNonNull(curve);
        Objects.requireNonNull(repeat);
        if (slotId <= 0 || durationNanos <= 0
                || !Float.isFinite(pivotX)
                || !Float.isFinite(pivotY)
                || !Float.isFinite(fromScaleX)
                || !Float.isFinite(fromScaleY)
                || !Float.isFinite(toScaleX)
                || !Float.isFinite(toScaleY)) {
            throw new IllegalArgumentException("Invalid scale track");
        }
    }
}
