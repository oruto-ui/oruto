package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Damped oscillator parameters. Rest requires both distance and speed below the threshold.
@NotNullByDefault
public record SpringSpec(float stiffness, float damping, float mass, float restThreshold) {
    /// Fast, critically damped response.
    public static final SpringSpec SNAPPY = fromCompositionSpring(CompositionSpring.SNAPPY);
    /// Gentle, critically damped response.
    public static final SpringSpec SMOOTH = fromCompositionSpring(CompositionSpring.SMOOTH);
    /// Underdamped response with visible overshoot.
    public static final SpringSpec BOUNCY = fromCompositionSpring(CompositionSpring.BOUNCY);

    /// Allows zero damping for a freely oscillating spring.
    public SpringSpec {
        if (!(stiffness > 0 && damping >= 0 && mass > 0 && restThreshold > 0)
                || !Float.isFinite(stiffness) || !Float.isFinite(damping)
                || !Float.isFinite(mass) || !Float.isFinite(restThreshold)) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
    }

    /// Converts canonical compositor spring parameters into a UI {@link SpringSpec}.
    public static SpringSpec fromCompositionSpring(CompositionSpring spring) {
        Objects.requireNonNull(spring, "spring");
        return new SpringSpec(spring.stiffness(), spring.damping(), spring.mass(), spring.restThreshold());
    }

    /// Converts this spec into a compositor {@link CompositionSpring}, or {@code null} when undamped.
    public @Nullable CompositionSpring toCompositionSpring() {
        return damping == 0f ? null : new CompositionSpring(stiffness, damping, mass, restThreshold);
    }
}
