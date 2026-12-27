package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Layer opacity driven by a scalar motion, clamped to the unit interval at presentation.
@SuppressWarnings("exports")
@NotNullByDefault
public record MotionOpacityTrack(long slotId, ScalarMotion opacity) implements CompositionTrack {
    /// Requires a positive target slot and an opacity channel.
    public MotionOpacityTrack {
        if (slotId <= 0) throw new IllegalArgumentException("Invalid opacity slot");
        Objects.requireNonNull(opacity);
    }

    /// Whether the opacity channel can still change.
    @Override public boolean isActiveAt(long nowNanos) {
        return opacity.isActiveAt(nowNanos);
    }
}
