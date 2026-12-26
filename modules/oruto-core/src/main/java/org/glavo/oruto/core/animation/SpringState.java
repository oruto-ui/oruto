package org.glavo.oruto.core.animation;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Mutable spring in local units and seconds. Retargeting preserves position and velocity.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SpringState {
    /// Convergence threshold for displacement and speed.
    private final float threshold;
    /// Squared natural frequency.
    private final double omegaSquared;
    /// Exponential decay coefficient.
    private final double decay;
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
        omegaSquared = (double) spec.stiffness() / spec.mass();
        decay = spec.damping() / (2.0 * spec.mass());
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

        // Exact transition matrix for x'' + 2 * decay * x' + omegaSquared * x = 0.
        double d = decay * decay - omegaSquared;
        double cosine, sine;
        if (d > 0) {
            // Two real roots avoid overflow from evaluating cosh on a long interval.
            double root = Math.sqrt(d);
            double fast = -decay - root;
            double slow = omegaSquared / fast;
            double a = Math.exp(slow * seconds);
            double b = Math.exp(fast * seconds);
            cosine = (a + b) * 0.5;
            sine = -a * Math.expm1(-2 * root * seconds) / (2 * root);
        } else {
            double envelope = Math.exp(-decay * seconds);
            double frequency = Math.sqrt(-d);
            cosine = envelope * Math.cos(frequency * seconds);
            sine = envelope * (d == 0 ? seconds : Math.sin(frequency * seconds) / frequency);
        }
        double x = (double) position - target;
        double displacement = (cosine + decay * sine) * x + sine * velocity;
        double speed = (cosine - decay * sine) * velocity - omegaSquared * sine * x;
        if (Math.abs(displacement) <= threshold && Math.abs(speed) <= threshold) {
            position = target;
            velocity = 0;
        } else {
            position = (float) (target + displacement);
            velocity = (float) speed;
        }
        return position;
    }
}
