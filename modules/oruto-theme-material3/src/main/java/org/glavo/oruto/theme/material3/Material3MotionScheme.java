package org.glavo.oruto.theme.material3;

import java.util.Objects;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 motion scheme separating spatial springs from effects springs.
@NotNullByDefault
public record Material3MotionScheme(
        SpringSpec fastSpatial,
        SpringSpec defaultSpatial,
        SpringSpec slowSpatial,
        SpringSpec fastEffects,
        SpringSpec defaultEffects,
        SpringSpec slowEffects,
        boolean expressive) {
    /// Subtle, crisp, slightly underdamped (0.9) standard spatial springs and critically-damped (1.0) effects springs.
    public static final Material3MotionScheme STANDARD = new Material3MotionScheme(
            spring(1400f, 0.9),
            spring(700f, 0.9),
            spring(300f, 0.9),
            spring(3800f, 1.0),
            spring(1600f, 1.0),
            spring(800f, 1.0),
            false);

    /// Livelier MD3 Expressive spatial springs with tasteful bounce and critically-damped effects springs.
    public static final Material3MotionScheme EXPRESSIVE = new Material3MotionScheme(
            spring(800f, 0.6),
            spring(380f, 0.8),
            spring(200f, 0.8),
            spring(3800f, 1.0),
            spring(1600f, 1.0),
            spring(800f, 1.0),
            true);

    /// Standard Material 3 cubic-bezier easing (`cubic-bezier(0.2, 0, 0, 1)`).
    public static final Easing EASING_STANDARD = Easing.cubicBezier(0.2f, 0f, 0f, 1f);
    /// Standard decelerate easing (`cubic-bezier(0, 0, 0, 1)`).
    public static final Easing EASING_STANDARD_DECELERATE = Easing.cubicBezier(0f, 0f, 0f, 1f);
    /// Standard accelerate easing (`cubic-bezier(0.3, 0, 1, 1)`).
    public static final Easing EASING_STANDARD_ACCELERATE = Easing.cubicBezier(0.3f, 0f, 1f, 1f);
    /// Emphasized decelerate easing (`cubic-bezier(0.05, 0.7, 0.1, 1)`).
    public static final Easing EASING_EMPHASIZED_DECELERATE = Easing.cubicBezier(0.05f, 0.7f, 0.1f, 1f);
    /// Emphasized accelerate easing (`cubic-bezier(0.3, 0, 0.8, 0.15)`).
    public static final Easing EASING_EMPHASIZED_ACCELERATE = Easing.cubicBezier(0.3f, 0f, 0.8f, 0.15f);
    /// Default M3 effects easing curve (`cubic-bezier(0.34, 0.80, 0.34, 1)`).
    public static final Easing EASING_DEFAULT_EFFECTS = Easing.cubicBezier(0.34f, 0.80f, 0.34f, 1f);

    /// Instantaneous zero-bounce motion used when reduced motion is active.
    public static final Material3MotionScheme REDUCED = new Material3MotionScheme(
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            new SpringSpec(10_000f, 200f, 1f, 0.01f),
            false);

    /// Rejects null spring specifications.
    public Material3MotionScheme {
        Objects.requireNonNull(fastSpatial);
        Objects.requireNonNull(defaultSpatial);
        Objects.requireNonNull(slowSpatial);
        Objects.requireNonNull(fastEffects);
        Objects.requireNonNull(defaultEffects);
        Objects.requireNonNull(slowEffects);
    }

    /// Converts stiffness and damping ratio (mass = 1) into a `SpringSpec`.
    private static SpringSpec spring(float stiffness, double dampingRatio) {
        float damping = (float) (2.0 * dampingRatio * Math.sqrt(stiffness));
        return new SpringSpec(stiffness, damping, 1f, 0.001f);
    }

    /// Creates a paint-only {@link SpringDriver} honoring Material 3 reduced-motion schemes.
    public static SpringDriver springDriver() {
        return springDriver(DirtyDomain.PAINT);
    }

    /// Creates a {@link SpringDriver} invalidating {@code domain} and honoring Material 3 reduced-motion schemes.
    public static SpringDriver springDriver(DirtyDomain domain) {
        return new SpringDriver(domain, env -> Material3Tokens.from(env).motion() == REDUCED);
    }

    /// Converts a UI {@link SpringSpec} into a compositor-compatible {@link CompositionSpring}.
    public static CompositionSpring toCompositionSpring(SpringSpec spec) {
        return Objects.requireNonNull(spec.toCompositionSpring(), "Undamped spring cannot run on compositor");
    }
}
