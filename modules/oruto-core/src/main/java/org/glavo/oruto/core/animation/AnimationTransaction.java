package org.glavo.oruto.core.animation;

import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.style.TweenTransition;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Animation policy carried by mutations, including deferred reactive effects.
@SuppressWarnings("exports")
@NotNullByDefault
public record AnimationTransaction(@Nullable TransitionSpec spec, boolean disablesAnimation) {
    /// Snaps both implicit and locally configured transitions.
    public static final AnimationTransaction DISABLED = new AnimationTransaction(null, true);

    /// Uses a transition for eligible mutations with no local style transition.
    public static AnimationTransaction of(TransitionSpec spec) {
        return new AnimationTransaction(Objects.requireNonNull(spec), false);
    }

    /// Creates a spring transaction.
    public static AnimationTransaction spring(SpringSpec spec) {
        return of(new SpringTransition(Objects.requireNonNull(spec)));
    }

    /// Creates an eased transaction.
    public static AnimationTransaction tween(Duration duration, Easing easing) {
        return of(new TweenTransition(duration.toNanos(), Objects.requireNonNull(easing)));
    }
}
