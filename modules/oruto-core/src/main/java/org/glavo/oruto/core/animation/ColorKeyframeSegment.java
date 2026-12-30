package org.glavo.oruto.core.animation;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Color segment within a color track of a {@link KeyframeTimeline}.
@NotNullByDefault
public sealed interface ColorKeyframeSegment
        permits ColorKeyframeSegment.Linear, ColorKeyframeSegment.Eased, ColorKeyframeSegment.Hold {
    /// Duration of this segment.
    Duration duration();

    /// Linearly interpolates from the preceding color to {@code target}.
    @NotNullByDefault
    record Linear(Color target, Duration duration) implements ColorKeyframeSegment {
        /// Validates target color and non-negative duration.
        public Linear {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
        }
    }

    /// Interpolates using {@code easing} from the preceding color to {@code target}.
    @NotNullByDefault
    record Eased(Color target, Duration duration, Easing easing) implements ColorKeyframeSegment {
        /// Validates target color, non-negative duration, and easing.
        public Eased {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
            Objects.requireNonNull(easing, "easing");
        }
    }

    /// Holds the preceding color constant for {@code duration}.
    @NotNullByDefault
    record Hold(Duration duration) implements ColorKeyframeSegment {
        /// Validates non-negative duration.
        public Hold {
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
        }
    }
}
