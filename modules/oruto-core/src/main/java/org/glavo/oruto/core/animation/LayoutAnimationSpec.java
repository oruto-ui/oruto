package org.glavo.oruto.core.animation;

import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.TransitionSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Layout motion for a widget and optionally its direct children.
/// A null transition opts into motion only within an animation transaction.
/// Compositor modes snap for undamped springs and easings without a composition curve.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayoutAnimationSpec(@Nullable TransitionSpec transition, LayoutAnimationMode mode,
                                  boolean animateChildren) {
    /// Requires an explicit geometry strategy.
    public LayoutAnimationSpec {
        Objects.requireNonNull(mode);
    }

    /// Tracks position changes caused by an animation transaction.
    public static LayoutAnimationSpec implicitPosition() {
        return new LayoutAnimationSpec(null, LayoutAnimationMode.POSITION, false);
    }

    /// Animates position changes with a spring.
    public static LayoutAnimationSpec position(SpringSpec spring) {
        return position(new SpringTransition(spring));
    }

    /// Animates position changes.
    public static LayoutAnimationSpec position(TransitionSpec spec) {
        return new LayoutAnimationSpec(Objects.requireNonNull(spec), LayoutAnimationMode.POSITION, false);
    }

    /// Animates position and size by scaling the content with a spring.
    public static LayoutAnimationSpec boundsScale(SpringSpec spring) {
        return boundsScale(new SpringTransition(spring));
    }

    /// Animates position and size by scaling the content.
    public static LayoutAnimationSpec boundsScale(TransitionSpec spec) {
        return new LayoutAnimationSpec(Objects.requireNonNull(spec), LayoutAnimationMode.BOUNDS_SCALE, false);
    }

    /// Animates position and size by clipping the content with a spring.
    public static LayoutAnimationSpec boundsClip(SpringSpec spring) {
        return boundsClip(new SpringTransition(spring));
    }

    /// Animates position and size by clipping the content.
    public static LayoutAnimationSpec boundsClip(TransitionSpec spec) {
        return new LayoutAnimationSpec(Objects.requireNonNull(spec), LayoutAnimationMode.BOUNDS_CLIP, false);
    }
}
