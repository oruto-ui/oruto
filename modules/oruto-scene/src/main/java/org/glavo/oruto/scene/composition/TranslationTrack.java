package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Translation interpolated over one traversal.
@SuppressWarnings("exports")
@NotNullByDefault
public record TranslationTrack(long slotId, float fromX, float fromY, float toX, float toY,
                            long startTimeNanos, long durationNanos, CompositionCurve curve,
                            CompositionRepeat repeat) implements CompositionTrack {
    /// Requires a positive slot and duration and finite endpoints.
    public TranslationTrack {
        Objects.requireNonNull(curve);
        Objects.requireNonNull(repeat);
        if (slotId <= 0 || durationNanos <= 0
                || !Float.isFinite(fromX)
                || !Float.isFinite(fromY)
                || !Float.isFinite(toX)
                || !Float.isFinite(toY)) {
            throw new IllegalArgumentException("Invalid translation track");
        }
    }
}
