package org.glavo.oruto.core.animation;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Scalar segment within a float track of a {@link KeyframeTimeline}.
@NotNullByDefault
public sealed interface KeyframeSegment
        permits KeyframeSegment.Linear, KeyframeSegment.Eased, KeyframeSegment.Spring, KeyframeSegment.Hold {
    /// Duration of this segment.
    Duration duration();

    /// Linearly interpolates from the preceding value to {@code target}.
    @NotNullByDefault
    record Linear(float target, Duration duration) implements KeyframeSegment {
        /// Validates finite target and non-negative duration.
        public Linear {
            if (!Float.isFinite(target)) throw new IllegalArgumentException("Nonfinite keyframe target");
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
        }
    }

    /// Interpolates using {@code easing} from the preceding value to {@code target}.
    @NotNullByDefault
    record Eased(float target, Duration duration, Easing easing) implements KeyframeSegment {
        /// Validates finite target, non-negative duration, and non-null easing.
        public Eased {
            if (!Float.isFinite(target)) throw new IllegalArgumentException("Nonfinite keyframe target");
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
            Objects.requireNonNull(easing, "easing");
        }
    }

    /// Evaluates an analytical {@link SpringState} toward {@code target} over {@code duration}.
    @NotNullByDefault
    record Spring(float target, Duration duration, SpringSpec spec) implements KeyframeSegment {
        /// Validates finite target, non-negative duration, and non-null spring spec.
        public Spring {
            if (!Float.isFinite(target)) throw new IllegalArgumentException("Nonfinite keyframe target");
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
            Objects.requireNonNull(spec, "spec");
        }
    }

    /// Holds the preceding track value constant for {@code duration}.
    @NotNullByDefault
    record Hold(Duration duration) implements KeyframeSegment {
        /// Validates non-negative duration.
        public Hold {
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) throw new IllegalArgumentException("Negative duration");
        }
    }
}
