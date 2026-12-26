package org.glavo.oruto.core.style;

import org.glavo.oruto.core.animation.Easing;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// An eased transition. Zero duration applies the target immediately.
@SuppressWarnings("exports")
@NotNullByDefault
public record TweenTransition(long durationNanos, Easing easing) implements TransitionSpec {
    /// Requires a nonnegative duration and an easing function.
    public TweenTransition {
        if (durationNanos < 0) throw new IllegalArgumentException("Negative duration");
        Objects.requireNonNull(easing);
    }
}
