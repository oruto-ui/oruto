package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure easing function over normalized time.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface CompositionCurve {
    /// Evaluates clamped time. Bezier ordinates may overshoot.
    float sample(float progress);

    /// Constant velocity.
    @NotNullByDefault
    record Linear() implements CompositionCurve {
        /// Returns normalized time.
        @Override public float sample(float progress) {
            return Math.clamp(progress, 0f, 1f);
        }
    }

    /// Equal time intervals with jumps at the start or end of each interval.
    @NotNullByDefault
    record Step(int steps, boolean jumpStart) implements CompositionCurve {
        /// Requires at least one interval.
        public Step {
            if (steps < 1) throw new IllegalArgumentException("Nonpositive step count");
        }

        /// Includes the final endpoint in both modes.
        @Override public float sample(float progress) {
            double step = Math.floor((double) Math.clamp(progress, 0f, 1f) * steps);
            return (float) Math.min(1, (step + (jumpStart ? 1 : 0)) / steps);
        }
    }

    /// Cubic from (0,0) to (1,1) with two control points.
    @NotNullByDefault
    record CubicBezier(float x1, float y1, float x2, float y2) implements CompositionCurve {
        /// Standard easing.
        public static final CubicBezier EASE = new CubicBezier(.25f, .1f, .25f, 1);
        /// Accelerating easing.
        public static final CubicBezier EASE_IN = new CubicBezier(.42f, 0, 1, 1);
        /// Decelerating easing.
        public static final CubicBezier EASE_OUT = new CubicBezier(0, 0, .58f, 1);
        /// Symmetric easing.
        public static final CubicBezier EASE_IN_OUT = new CubicBezier(.42f, 0, .58f, 1);

        /// Requires finite control points and monotone time.
        public CubicBezier {
            if (!(x1 >= 0 && x1 <= 1 && x2 >= 0 && x2 <= 1 && Float.isFinite(y1) && Float.isFinite(y2))) {
                throw new IllegalArgumentException("Invalid Bezier controls");
            }
        }

        /// Evaluates one coordinate at a curve parameter.
        private static double coordinate(double a, double b, double t) {
            double u = 1 - t;
            return t * (3 * u * (a * u + b * t) + t * t);
        }

        /// Inverts time with bracketed Newton steps followed by bisection.
        private double parameter(float progress) {
            if (progress <= 0) return 0;
            if (progress >= 1) return 1;
            double lo = 0, hi = 1, t = progress;
            for (int i = 0; i < 32; i++) {
                double error = coordinate(x1, x2, t) - progress;
                if (error == 0) break;
                if (error < 0) lo = t;
                else hi = t;
                double u = 1 - t;
                double slope = 3 * (x1 * u * u + 2 * (x2 - x1) * u * t + (1 - x2) * t * t);
                double next = t - error / slope;
                t = i < 8 && next > lo && next < hi ? next : (lo + hi) * .5;
            }
            return t;
        }

        /// Returns the ordinate at the requested time.
        @Override public float sample(float progress) {
            return (float) coordinate(y1, y2, parameter(progress));
        }

        /// Returns the slope in normalized time, using a secant at vertical tangents.
        double slope(float progress) {
            double t = parameter(progress);
            double u = 1 - t;
            double dx = x1 * u * u + 2d * (x2 - x1) * u * t + (1 - x2) * t * t;
            double dy = y1 * u * u + 2d * (y2 - y1) * u * t + (1 - y2) * t * t;
            if (dx > 0) return dy / dx;
            if (dy == 0) {
                if (t == 0 && x2 > 0) return (double) y2 / x2;
                if (t == 1 && x1 < 1) return (1d - y1) / (1d - x1);
            }
            float low = Math.max(0, progress - .001f);
            float high = Math.min(1, progress + .001f);
            return ((double) sample(high) - sample(low)) / (high - low);
        }
    }
}
