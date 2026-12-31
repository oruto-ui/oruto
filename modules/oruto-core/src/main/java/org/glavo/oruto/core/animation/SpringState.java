package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Mutable spring in local units and seconds. Retargeting preserves position and velocity.
///
/// Damped springs delegate closed-form evaluation directly to {@link CompositionSpring}.
@NotNullByDefault
public final class SpringState {
    /// Convergence threshold for displacement and speed.
    private final float threshold;
    /// Canonical damped oscillator math when {@code damping > 0}.
    private final @Nullable CompositionSpring damped;
    /// Natural angular frequency for undamped harmonic oscillation fallback.
    private final double omega;
    /// Current position.
    private float position;
    /// Current velocity per second.
    private float velocity;
    /// Equilibrium position.
    private float target;

    /// Starts at rest.
    public SpringState(SpringSpec spec, float initial) {
        this(spec, initial, 0, initial);
    }

    /// Starts with the supplied velocity and equilibrium.
    public SpringState(SpringSpec spec, float initial, float velocity, float target) {
        Objects.requireNonNull(spec);
        if (!Float.isFinite(initial) || !Float.isFinite(velocity)) {
            throw new IllegalArgumentException("Invalid spring state");
        }
        threshold = spec.restThreshold();
        damped = spec.toCompositionSpring();
        omega = Math.sqrt((double) spec.stiffness() / spec.mass());
        position = initial;
        this.velocity = velocity;
        setTarget(target);
    }

    /// Returns the current position.
    public float position() {
        return position;
    }

    /// Returns the signed speed in units per second.
    public float velocity() {
        return velocity;
    }

    /// Returns the current equilibrium.
    public float target() {
        return target;
    }

    /// Moves the equilibrium without changing momentum.
    public void setTarget(float target) {
        if (!Float.isFinite(target)) throw new IllegalArgumentException("Nonfinite target");
        this.target = target;
    }

    /// Whether the spring has settled exactly at its target.
    public boolean isAtRest() {
        return position == target && velocity == 0;
    }

    /// Advances by a finite nonnegative interval in seconds, including long frame gaps.
    public float advance(float seconds) {
        if (!(seconds >= 0) || !Float.isFinite(seconds)) {
            throw new IllegalArgumentException("Invalid spring interval");
        }
        if (seconds == 0 || isAtRest()) return position;

        float nextPos;
        float nextVel;
        if (damped != null) {
            nextPos = damped.evaluatePosition(position, target, velocity, seconds);
            nextVel = damped.evaluateVelocity(position, target, velocity, seconds);
        } else {
            double x = (double) position - target;
            double cos = Math.cos(omega * seconds);
            double sin = Math.sin(omega * seconds);
            nextPos = (float) (target + x * cos + (velocity / omega) * sin);
            nextVel = (float) (velocity * cos - omega * x * sin);
        }

        double displacement = (double) nextPos - target;
        if (Math.abs(displacement) <= threshold && Math.abs(nextVel) <= threshold) {
            position = target;
            velocity = 0;
        } else {
            position = nextPos;
            velocity = nextVel;
        }
        return position;
    }
}
