package cloud.oruto.widgets.theme;

import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.animation.SpringSpec;
import cloud.oruto.core.style.TweenTransition;
import org.jetbrains.annotations.NotNullByDefault;

/// Default response curves for physical and time-based interactions.
@SuppressWarnings("exports")
@NotNullByDefault
public record ThemeMotion(SpringSpec spring, TweenTransition tween) {
    /// Standard desktop response.
    public static final ThemeMotion DEFAULT = new ThemeMotion(SpringSpec.SNAPPY,
            new TweenTransition(160_000_000L, Easing.EASE_OUT));
    /// Instant presentation for reduced motion.
    public static final ThemeMotion REDUCED = new ThemeMotion(SpringSpec.SNAPPY, new TweenTransition(0, Easing.LINEAR));
}
