package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// One slot's animation on the host monotonic clock.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface CompositionTrack permits RotationTrack, TranslationTrack, ScaleTrack, OpacityTrack {
    /// Target decorator.
    long slotId();

    /// Time origin in nanoseconds.
    long startTimeNanos();

    /// Length of one traversal.
    long durationNanos();

    /// Easing for each traversal.
    CompositionCurve curve();

    /// Behavior past the first traversal.
    CompositionRepeat repeat();

    /// Whether a future sample may still change.
    default boolean isActiveAt(long nowNanos) {
        return repeat() != CompositionRepeat.ONCE || nowNanos - startTimeNanos() < durationNanos();
    }

    /// Eased fraction, reversing before easing on alternate traversals.
    default float progressAt(long nowNanos) {
        long elapsed = Math.max(0, nowNanos - startTimeNanos());
        long duration = durationNanos();
        long offset = switch (repeat()) {
            case ONCE -> Math.min(elapsed, duration);
            case LOOP -> elapsed % duration;
            case PING_PONG -> (elapsed / duration & 1) == 0 ? elapsed % duration : duration - elapsed % duration;
        };
        return curve().sample((float) ((double) offset / duration));
    }
}
