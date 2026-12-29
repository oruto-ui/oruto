package org.glavo.oruto.theme.material3;

import java.util.Objects;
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
    /// Subtle, crisp, critically-damped standard MD3 springs.
    public static final Material3MotionScheme STANDARD = new Material3MotionScheme(
            new SpringSpec(1400f, 67.3f, 1f, 0.001f),
            new SpringSpec(700f, 47.6f, 1f, 0.001f),
            new SpringSpec(300f, 31.2f, 1f, 0.001f),
            new SpringSpec(3800f, 123.3f, 1f, 0.001f),
            new SpringSpec(1600f, 80.0f, 1f, 0.001f),
            new SpringSpec(800f, 56.6f, 1f, 0.001f),
            false);

    /// Livelier MD3 Expressive spatial springs with tasteful bounce and critically-damped effects.
    public static final Material3MotionScheme EXPRESSIVE = new Material3MotionScheme(
            new SpringSpec(800f, 33.9f, 1f, 0.001f),
            new SpringSpec(380f, 29.2f, 1f, 0.001f),
            new SpringSpec(200f, 22.6f, 1f, 0.001f),
            new SpringSpec(3800f, 123.3f, 1f, 0.001f),
            new SpringSpec(1600f, 80.0f, 1f, 0.001f),
            new SpringSpec(800f, 56.6f, 1f, 0.001f),
            true);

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

    /// Converts a UI `SpringSpec` into a compositor-compatible `CompositionSpring`.
    public static CompositionSpring toCompositionSpring(SpringSpec spec) {
        return new CompositionSpring(spec.stiffness(), spec.damping(), spec.mass(), spec.restThreshold());
    }
}
