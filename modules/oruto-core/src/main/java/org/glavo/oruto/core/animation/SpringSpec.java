package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Damped oscillator parameters. Rest requires both distance and speed below the threshold.
@SuppressWarnings("exports")
@NotNullByDefault
public record SpringSpec(float stiffness, float damping, float mass, float restThreshold) {
    /// Fast, critically damped response.
    public static final SpringSpec SNAPPY = new SpringSpec(625, 50, 1, 0.001f);
    /// Gentle, critically damped response.
    public static final SpringSpec SMOOTH = new SpringSpec(144, 24, 1, 0.001f);
    /// Underdamped response with visible overshoot.
    public static final SpringSpec BOUNCY = new SpringSpec(225, 12, 1, 0.001f);

    /// Allows zero damping for a freely oscillating spring.
    public SpringSpec {
        if (!(stiffness > 0 && damping >= 0 && mass > 0 && restThreshold > 0)
                || !Float.isFinite(stiffness) || !Float.isFinite(damping)
                || !Float.isFinite(mass) || !Float.isFinite(restThreshold)) {
            throw new IllegalArgumentException("Invalid spring parameters");
        }
    }
}
