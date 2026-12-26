package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Opacity interpolated over one traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public record OpacityTrack(long slotId, float fromOpacity, float toOpacity,
                            long startTimeNanos, long durationNanos, CompositionCurve curve,
                            CompositionRepeat repeat) implements CompositionTrack {
    /// Requires a positive slot and duration and finite endpoints.
    public OpacityTrack {
        Objects.requireNonNull(curve);
        Objects.requireNonNull(repeat);
        if (slotId <= 0 || durationNanos <= 0
                || !Float.isFinite(fromOpacity)
                || !Float.isFinite(toOpacity)) {
            throw new IllegalArgumentException("Invalid opacity track");
        }
    }
}
