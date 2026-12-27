package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// Damped harmonic oscillator evaluated directly at elapsed time in seconds.
/// The rest threshold applies to both displacement and speed in units per second.
@SuppressWarnings("exports")
@NotNullByDefault
public record CompositionSpring(float stiffness, float damping, float mass, float restThreshold) {
    /// Fast, critically damped response.
    public static final CompositionSpring SNAPPY = new CompositionSpring(625, 50, 1, 0.001f);
    /// Gentle, critically damped response.
    public static final CompositionSpring SMOOTH = new CompositionSpring(144, 24, 1, 0.001f);
    /// Underdamped response with visible overshoot.
    public static final CompositionSpring BOUNCY = new CompositionSpring(225, 12, 1, 0.001f);

    /// Hard limit for physical animations, even at very low damping.
    static final long MAX_DURATION_NANOS = 30_000_000_000L;
    /// Treat nearly coincident roots as a double root.
    private static final double CRITICAL_TOLERANCE = 1e-6;

    /// Requires positive finite coefficients and a positive finite rest threshold.
    public CompositionSpring {
        if (!(stiffness > 0 && damping > 0 && mass > 0 && restThreshold > 0)
                || !Float.isFinite(stiffness) || !Float.isFinite(damping)
                || !Float.isFinite(mass) || !Float.isFinite(restThreshold)) {
            throw new IllegalArgumentException("Invalid composition spring parameters");
        }
    }

    /// Returns the physical position before applying any settling cutoff.
    public float evaluatePosition(float from, float to, float initialVelocity, double seconds) {
        return seconds <= 0 ? from : (float) (to + evaluate((double) from - to, initialVelocity, seconds, false));
    }

    /// Returns the physical velocity in units per second before any settling cutoff.
    public float evaluateVelocity(float from, float to, float initialVelocity, double seconds) {
        return seconds <= 0 ? initialVelocity : (float) evaluate((double) from - to, initialVelocity, seconds, true);
    }

    /// Evaluates either displacement or its derivative from the same characteristic roots.
    private double evaluate(double a, double v, double t, boolean velocity) {
        double omega = Math.sqrt(stiffness / (double) mass);
        double decay = damping / (2d * mass);
        double ratio = decay / omega;
        if (ratio < 1 - CRITICAL_TOLERANCE) {
            double frequency = Math.sqrt((omega - decay) * (omega + decay));
            double b = (v + decay * a) / frequency;
            double cos = Math.cos(frequency * t);
            double sin = Math.sin(frequency * t);
            return Math.exp(-decay * t) * (velocity
                    ? v * cos - (frequency * a + decay * b) * sin
                    : a * cos + b * sin);
        }
        if (ratio > 1 + CRITICAL_TOLERANCE) {
            double fast = -decay - Math.sqrt((decay - omega) * (decay + omega));
            // The product of the roots avoids cancellation at high damping.
            double slow = omega * omega / fast;
            double c2 = (v - slow * a) / (fast - slow);
            double x1 = (a - c2) * Math.exp(slow * t);
            double x2 = c2 * Math.exp(fast * t);
            return velocity ? x1 * slow + x2 * fast : x1 + x2;
        }
        double bt = (v + omega * a) * t;
        return Math.exp(-omega * t) * (velocity ? v - omega * bt : a + bt);
    }

    /// Bounds both future displacement and speed, capped at 30 seconds.
    /// A spring already at rest has zero duration.
    public long settlingDurationNanos(float from, float to, float initialVelocity) {
        if (!Float.isFinite(from) || !Float.isFinite(to) || !Float.isFinite(initialVelocity)) {
            throw new IllegalArgumentException("Non-finite spring state");
        }
        double a = (double) from - to;
        double v = initialVelocity;
        if (Math.abs(a) <= restThreshold && Math.abs(v) <= restThreshold) return 0;
        double omega = Math.sqrt(stiffness / (double) mass);
        double decay = damping / (2d * mass);
        double ratio = decay / omega;
        double high = MAX_DURATION_NANOS / 1e9;
        if (ratio < 1 - CRITICAL_TOLERANCE) {
            double frequency = Math.sqrt((omega - decay) * (omega + decay));
            double radius = Math.hypot(a, (v + decay * a) / frequency);
            double envelope = Math.max(1, omega) * radius;
            high = Math.min(high, Math.log(envelope / restThreshold) / decay);
        } else if (ratio > 1 + CRITICAL_TOLERANCE) {
            double fast = -decay - Math.sqrt((decay - omega) * (decay + omega));
            double slow = omega * omega / fast;
            double c2 = (v - slow * a) / (fast - slow);
            double c1 = a - c2;
            double low = 0;
            for (int i = 0; i < 24; i++) {
                double t = (low + high) * .5;
                double x1 = Math.abs(c1) * Math.exp(slow * t);
                double x2 = Math.abs(c2) * Math.exp(fast * t);
                if (x1 + x2 <= restThreshold && -slow * x1 - fast * x2 <= restThreshold) high = t;
                else low = t;
            }
        } else {
            double b = Math.abs(v + omega * a);
            double low = 0;
            for (int i = 0; i < 24; i++) {
                double t = (low + high) * .5;
                if (criticalBound(Math.abs(a), b, omega, t) <= restThreshold
                        && criticalBound(Math.abs(v), omega * b, omega, t) <= restThreshold) high = t;
                else low = t;
            }
        }
        return Math.max(1, (long) Math.ceil(high * 1e9));
    }

    /// Maximum of (a + b t) exp(-omega t) over all future times for nonnegative coefficients.
    private static double criticalBound(double a, double b, double omega, double t) {
        if (b > 0) t = Math.max(t, 1 / omega - a / b);
        return (a + b * t) * Math.exp(-omega * t);
    }
}
