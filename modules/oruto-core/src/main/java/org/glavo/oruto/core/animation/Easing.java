package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Maps normalized time to progress. Curves can overshoot the target.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface Easing {
    /// Constant speed.
    Easing LINEAR = fraction -> fraction;
    /// Accelerates from rest.
    Easing EASE_IN = cubicBezier(0.42f, 0, 1, 1);
    /// Slows down to rest.
    Easing EASE_OUT = cubicBezier(0, 0, 0.58f, 1);
    /// Accelerates and then decelerates.
    Easing EASE_IN_OUT = cubicBezier(0.42f, 0, 0.58f, 1);

    /// Evaluates the curve at a time fraction in [0, 1].
    float apply(float fraction);

    /// Defines a unit cubic with monotonic time and unrestricted finite progress controls.
    static Easing cubicBezier(float x1, float y1, float x2, float y2) {
        if (!(x1 >= 0 && x1 <= 1 && x2 >= 0 && x2 <= 1) || !Float.isFinite(y1) || !Float.isFinite(y2)) {
            throw new IllegalArgumentException("Invalid easing controls");
        }
        return fraction -> {
            if (fraction <= 0 || fraction >= 1) return Math.clamp(fraction, 0f, 1f);
            // Inverting x by bisection also handles flat tangents.
            double lo = 0, hi = 1;
            for (int i = 0; i < 30; i++) {
                double t = (lo + hi) * 0.5;
                double time = coordinate(t, x1, x2);
                if (time == fraction) return (float) coordinate(t, y1, y2);
                if (time < fraction) lo = t;
                else hi = t;
            }
            return (float) coordinate((lo + hi) * 0.5, y1, y2);
        };
    }

    /// Evaluates one axis of a cubic anchored at zero and one.
    private static double coordinate(double t, float a, float b) {
        double u = 1 - t;
        return t * (3 * u * (u * a + t * b) + t * t);
    }
}
