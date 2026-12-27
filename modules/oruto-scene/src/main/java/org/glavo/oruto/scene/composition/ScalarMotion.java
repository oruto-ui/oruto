package org.glavo.oruto.scene.composition;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// One immutable animation channel on the host monotonic clock.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface ScalarMotion permits ScalarMotion.Constant, ScalarMotion.Tween,
        ScalarMotion.Spring, ScalarMotion.Keyframes {
    /// Returns the presented value at the supplied timestamp.
    float sample(long nowNanos);

    /// Returns the instantaneous speed in signed units per second.
    float velocityAt(long nowNanos);

    /// Whether the channel needs further sampling.
    boolean isActiveAt(long nowNanos);

    /// Returns the destination of a finite animation or the origin of a repeating one.
    float endpointValue();

    /// Whether this descriptor is a fixed value without a timeline.
    default boolean isConstant() { return this instanceof Constant; }

    /// Starts a new oscillator at the current position and velocity.
    default ScalarMotion redirectToSpring(float newTarget, long nowNanos, CompositionSpring physics) {
        float current = sample(nowNanos);
        float speed = velocityAt(nowNanos);
        var spring = new Spring(current, newTarget, speed, nowNanos, physics);
        return spring.settlingDurationNanos() == 0 ? new Constant(newTarget) : spring;
    }

    /// Preserves the current velocity with a Hermite correction to the new easing.
    /// Nonpositive durations snap to the requested value.
    default ScalarMotion redirectToTween(float newTarget, long nowNanos, long durationNanos, CompositionCurve curve) {
        if (durationNanos <= 0) return new Constant(newTarget);
        float current = sample(nowNanos);
        float speed = velocityAt(nowNanos);
        if (current == newTarget && speed == 0) return new Constant(newTarget);
        double distance = (double) newTarget - current;
        double tangent = speed * (durationNanos * 1e-9);
        if (distance != 0) {
            tangent = tangent / distance - slope(curve, 0);
            if (Math.abs(distance) < 1e-6) tangent = Math.clamp(tangent, -10, 10);
        }
        return new Tween(current, newTarget, nowNanos, durationNanos, curve, CompositionRepeat.ONCE,
                (float) Math.clamp(tangent, -Float.MAX_VALUE, Float.MAX_VALUE));
    }

    /// Rejects invalid positions, velocities and tangents at the descriptor boundary.
    private static void finite(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite motion value");
    }

    /// Resolves the direction of the current traversal.
    private static boolean reversed(long elapsed, long duration, CompositionRepeat repeat) {
        return repeat == CompositionRepeat.PING_PONG && (elapsed / duration & 1) != 0;
    }

    /// Normalized traversal time, reversing before easing at ping-pong boundaries.
    private static float progress(long elapsed, long duration, CompositionRepeat repeat) {
        if (elapsed <= 0) return 0;
        if (repeat == CompositionRepeat.ONCE) return (float) ((double) Math.min(elapsed, duration) / duration);
        long offset = elapsed % duration;
        if (reversed(elapsed, duration, repeat)) offset = duration - offset;
        return (float) ((double) offset / duration);
    }

    /// Centered easing slope, using one-sided differences at the endpoints.
    private static double slope(CompositionCurve curve, float p) {
        if (curve instanceof CompositionCurve.Linear) return 1;
        float low = Math.max(0, p - .001f);
        float high = Math.min(1, p + .001f);
        return ((double) curve.sample(high) - curve.sample(low)) / (high - low);
    }

    /// A motion that never schedules another sample.
    @NotNullByDefault
    record Constant(float value) implements ScalarMotion {
        /// Requires a finite value.
        public Constant { finite(value); }

        /// Returns the same value at every time.
        @Override public float sample(long nowNanos) { return value; }
        /// A fixed value has no velocity.
        @Override public float velocityAt(long nowNanos) { return 0; }
        /// A fixed value is always settled.
        @Override public boolean isActiveAt(long nowNanos) { return false; }
        /// Returns the fixed value.
        @Override public float endpointValue() { return value; }
    }

    /// Eased traversal with an optional normalized initial slope correction.
    /// When the endpoints coincide, the correction is in value units to allow a return to the same position.
    @NotNullByDefault
    record Tween(float from, float to, long startTimeNanos, long durationNanos, CompositionCurve curve,
                 CompositionRepeat repeat, float initialTangent) implements ScalarMotion {
        /// Requires finite values and a positive traversal duration.
        public Tween {
            finite(from);
            finite(to);
            finite(initialTangent);
            Objects.requireNonNull(curve);
            Objects.requireNonNull(repeat);
            if (durationNanos <= 0) throw new IllegalArgumentException("Nonpositive tween duration");
        }

        /// Uses the unmodified easing curve.
        public Tween(float from, float to, long startTimeNanos, long durationNanos, CompositionCurve curve,
                     CompositionRepeat repeat) {
            this(from, to, startTimeNanos, durationNanos, curve, repeat, 0);
        }

        /// Returns the Hermite coefficient in value units.
        private double correction() {
            return from == to ? initialTangent : ((double) to - from) * initialTangent;
        }

        /// Applies a correction with zero value and slope at the destination.
        @Override public float sample(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0) return from;
            float p = progress(elapsed, durationNanos, repeat);
            if (p == 1) return to;
            double u = 1d - p;
            return (float) (from + ((double) to - from) * curve.sample(p) + correction() * p * u * u);
        }

        /// Combines the sampled curve slope with the exact derivative of the Hermite term.
        @Override public float velocityAt(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0 || !isActiveAt(nowNanos)) return 0;
            float p = progress(elapsed, durationNanos, repeat);
            double derivative = ((double) to - from) * slope(curve, p) + correction() * (1d - p) * (1d - 3d * p);
            if (reversed(elapsed, durationNanos, repeat)) derivative = -derivative;
            return (float) (derivative / (durationNanos * 1e-9));
        }

        /// Repeating traversals remain active until removed.
        @Override public boolean isActiveAt(long nowNanos) {
            return repeat != CompositionRepeat.ONCE || nowNanos - startTimeNanos < durationNanos;
        }

        /// Resolves a loop to its origin.
        @Override public float endpointValue() { return repeat == CompositionRepeat.ONCE ? to : from; }
    }

    /// Analytical spring with a precomputed, bounded time to rest.
    @NotNullByDefault
    record Spring(float from, float to, float initialVelocity, long startTimeNanos, CompositionSpring physics,
                  long settlingDurationNanos) implements ScalarMotion {
        /// Accepts finite initial conditions and a cutoff of at most 30 seconds.
        public Spring {
            finite(from);
            finite(to);
            finite(initialVelocity);
            Objects.requireNonNull(physics);
            if (settlingDurationNanos < 0 || settlingDurationNanos > CompositionSpring.MAX_DURATION_NANOS) {
                throw new IllegalArgumentException("Invalid settling duration");
            }
        }

        /// Computes the conservative cutoff once at construction.
        public Spring(float from, float to, float initialVelocity, long startTimeNanos, CompositionSpring physics) {
            this(from, to, initialVelocity, startTimeNanos, physics, physics.settlingDurationNanos(from, to, initialVelocity));
        }

        /// Retains the exact target from the settling time onward.
        @Override public float sample(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0) return from;
            if (elapsed >= settlingDurationNanos) return to;
            return physics.evaluatePosition(from, to, initialVelocity, elapsed * 1e-9);
        }

        /// Returns the exact analytical speed during the active interval.
        @Override public float velocityAt(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0 || elapsed >= settlingDurationNanos) return 0;
            return physics.evaluateVelocity(from, to, initialVelocity, elapsed * 1e-9);
        }

        /// Stops requesting samples at the cutoff, including a zero-duration start at rest.
        @Override public boolean isActiveAt(long nowNanos) {
            return settlingDurationNanos > 0 && nowNanos - startTimeNanos < settlingDurationNanos;
        }

        /// Returns the equilibrium position.
        @Override public float endpointValue() { return to; }
    }

    /// A normalized time and value with the curve for the outgoing segment.
    @NotNullByDefault
    record Keyframe(float fraction, float value, CompositionCurve curveToNext) {
        /// Requires a fraction in the unit interval and a finite value.
        public Keyframe {
            if (!(fraction >= 0 && fraction <= 1)) throw new IllegalArgumentException("Invalid keyframe fraction");
            finite(value);
            Objects.requireNonNull(curveToNext);
        }
    }

    /// Independently eased segments over one traversal.
    @NotNullByDefault
    record Keyframes(@Unmodifiable List<Keyframe> stops, long startTimeNanos, long durationNanos,
                     CompositionRepeat repeat) implements ScalarMotion {
        /// Snapshots strictly increasing stops spanning the entire traversal.
        public Keyframes {
            stops = List.copyOf(stops);
            Objects.requireNonNull(repeat);
            if (durationNanos <= 0 || stops.size() < 2 || stops.getFirst().fraction != 0 || stops.getLast().fraction != 1) {
                throw new IllegalArgumentException("Invalid keyframe timeline");
            }
            for (int i = 1; i < stops.size(); i++) {
                if (stops.get(i - 1).fraction >= stops.get(i).fraction) {
                    throw new IllegalArgumentException("Keyframes must be strictly increasing");
                }
            }
        }

        /// Selects the outgoing segment in the direction of travel at an exact stop.
        private int segment(float p, boolean reverse) {
            int low = 0, high = stops.size() - 1;
            while (high - low > 1) {
                int mid = (low + high) >>> 1;
                float fraction = stops.get(mid).fraction;
                if (fraction < p || fraction == p && !reverse) low = mid;
                else high = mid;
            }
            return low;
        }

        /// Samples the enclosing segment in its own normalized time.
        @Override public float sample(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0) return stops.getFirst().value;
            float p = progress(elapsed, durationNanos, repeat);
            if (p == 1) return stops.getLast().value;
            int i = segment(p, false);
            var a = stops.get(i);
            var b = stops.get(i + 1);
            double u = ((double) p - a.fraction) / ((double) b.fraction - a.fraction);
            double eased = a.curveToNext instanceof CompositionCurve.Linear ? u : a.curveToNext.sample((float) u);
            return (float) (a.value + ((double) b.value - a.value) * eased);
        }

        /// Scales the segment slope by its own duration and direction.
        @Override public float velocityAt(long nowNanos) {
            long elapsed = nowNanos - startTimeNanos;
            if (elapsed < 0 || !isActiveAt(nowNanos)) return 0;
            float p = progress(elapsed, durationNanos, repeat);
            boolean reverse = reversed(elapsed, durationNanos, repeat);
            int i = segment(p, reverse);
            var a = stops.get(i);
            var b = stops.get(i + 1);
            float span = b.fraction - a.fraction;
            double slope = switch (a.curveToNext) {
                case CompositionCurve.Linear ignored -> 1;
                case CompositionCurve.Step ignored -> 0;
                case CompositionCurve.CubicBezier cubic -> cubic.slope((p - a.fraction) / span);
            };
            double derivative = ((double) b.value - a.value) * slope;
            return (float) ((reverse ? -derivative : derivative) / (durationNanos * 1e-9 * span));
        }

        /// Repeating sequences remain active until removed.
        @Override public boolean isActiveAt(long nowNanos) {
            return repeat != CompositionRepeat.ONCE || nowNanos - startTimeNanos < durationNanos;
        }

        /// Returns the last value for finite playback or the first for a loop.
        @Override public float endpointValue() {
            return repeat == CompositionRepeat.ONCE ? stops.getLast().value : stops.getFirst().value;
        }
    }
}
