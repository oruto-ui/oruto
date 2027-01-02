package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable piecewise animation curve defined by monotonic {@link CurveKeyframe} points over a bounded domain.
@NotNullByDefault
public record CurveModel(
        @Unmodifiable List<CurveKeyframe> keyframes,
        float minTime,
        float maxTime,
        float minValue,
        float maxValue
) {
    /// Minimum separation enforced between adjacent keyframes during interactive dragging and insertion.
    static final float MIN_TIME_EPSILON = 1e-4f;

    /// Validates domain bounds, snapshots keyframes, and enforces nondecreasing time ordering with at least two points.
    public CurveModel {
        Objects.requireNonNull(keyframes, "keyframes");
        keyframes = List.copyOf(keyframes);
        if (keyframes.size() < 2) {
            throw new IllegalArgumentException("CurveModel requires at least 2 keyframes");
        }
        if (!Float.isFinite(minTime) || !Float.isFinite(maxTime) || !(maxTime > minTime)) {
            throw new IllegalArgumentException("CurveModel requires finite minTime < maxTime");
        }
        if (!Float.isFinite(minValue) || !Float.isFinite(maxValue) || !(maxValue > minValue)) {
            throw new IllegalArgumentException("CurveModel requires finite minValue < maxValue");
        }
        for (int i = 1; i < keyframes.size(); i++) {
            if (keyframes.get(i).time() < keyframes.get(i - 1).time()) {
                throw new IllegalArgumentException("CurveModel keyframes must be sorted by monotonic time");
            }
        }
    }

    /// Creates a unit-domain linear ramp from {@code (0, 0)} to {@code (1, 1)}.
    public static CurveModel linear() {
        return new CurveModel(
                List.of(CurveKeyframe.linear(0f, 0f), CurveKeyframe.linear(1f, 1f)),
                0f, 1f, 0f, 1f);
    }

    /// Creates a unit-domain smooth ease-in-out curve matching {@link CompositionCurve.CubicBezier#EASE_IN_OUT}.
    public static CurveModel easeInOut() {
        return fromBezier(CompositionCurve.CubicBezier.EASE_IN_OUT);
    }

    /// Creates a unit-domain curve wrapping {@code keyframes} over {@code [0, 1] x [0, 1]}.
    public static CurveModel of(List<CurveKeyframe> keyframes) {
        return new CurveModel(keyframes, 0f, 1f, 0f, 1f);
    }

    /// Converts a normalized {@link CompositionCurve.CubicBezier} into an equivalent two-keyframe {@link CurveModel}.
    public static CurveModel fromBezier(CompositionCurve.CubicBezier bezier) {
        Objects.requireNonNull(bezier, "bezier");
        var start = new CurveKeyframe(0f, 0f, CurveTangentMode.BROKEN_BEZIER,
                0f, 0f, bezier.x1(), bezier.y1());
        var end = new CurveKeyframe(1f, 1f, CurveTangentMode.BROKEN_BEZIER,
                bezier.x2() - 1f, bezier.y2() - 1f, 0f, 0f);
        return new CurveModel(List.of(start, end), 0f, 1f, 0f, 1f);
    }

    /// Evaluates the curve at {@code time}, clamping outside the first and last keyframe times.
    public float sample(float time) {
        if (!Float.isFinite(time)) {
            return keyframes.getFirst().value();
        }
        var first = keyframes.getFirst();
        if (time <= first.time()) {
            return first.value();
        }
        var last = keyframes.getLast();
        if (time >= last.time()) {
            return last.value();
        }
        int seg = findSegment(time);
        var k0 = keyframes.get(seg);
        var k1 = keyframes.get(seg + 1);
        float dx = k1.time() - k0.time();
        if (dx <= 0f) {
            return k1.value();
        }
        if (k0.tangentMode() == CurveTangentMode.CONSTANT_STEP) {
            return k0.value();
        }
        if (k0.tangentMode() == CurveTangentMode.LINEAR && k1.tangentMode() == CurveTangentMode.LINEAR) {
            float u = (time - k0.time()) / dx;
            return k0.value() + (k1.value() - k0.value()) * u;
        }
        float c1x = outHandleTime(seg);
        float c1y = outHandleValue(seg);
        float c2x = inHandleTime(seg + 1);
        float c2y = inHandleValue(seg + 1);
        double t = invertCubicX(k0.time(), c1x, c2x, k1.time(), time);
        return (float) evalCubic(k0.value(), c1y, c2y, k1.value(), t);
    }

    /// Converts this model back to a {@link CompositionCurve} when it represents a single normalized {@code [0, 1]} segment.
    /// Returns {@code null} when the model has more than two keyframes or non-normalized bounds/endpoints.
    public @Nullable CompositionCurve toCompositionCurve() {
        if (keyframes.size() != 2 || minTime != 0f || maxTime != 1f || minValue != 0f || maxValue != 1f) {
            return null;
        }
        var k0 = keyframes.get(0);
        var k1 = keyframes.get(1);
        if (k0.time() != 0f || k1.time() != 1f || k0.value() != 0f || k1.value() != 1f) {
            return null;
        }
        if (k0.tangentMode() == CurveTangentMode.CONSTANT_STEP) {
            return new CompositionCurve.Step(1, false);
        }
        if (k0.tangentMode() == CurveTangentMode.LINEAR && k1.tangentMode() == CurveTangentMode.LINEAR) {
            return new CompositionCurve.Linear();
        }
        float x1 = Math.clamp(outHandleTime(0), 0f, 1f);
        float y1 = outHandleValue(0);
        float x2 = Math.clamp(inHandleTime(1), 0f, 1f);
        float y2 = inHandleValue(1);
        return new CompositionCurve.CubicBezier(x1, y1, x2, y2);
    }

    /// Returns a copy with the keyframe at {@code index} replaced, clamping time strictly inside its neighbors.
    public CurveModel withKeyframe(int index, CurveKeyframe replacement) {
        Objects.requireNonNull(replacement, "replacement");
        var list = new ArrayList<>(keyframes);
        float lo = index == 0 ? minTime : Math.min(maxTime, list.get(index - 1).time() + MIN_TIME_EPSILON);
        float hi = index == list.size() - 1 ? maxTime : Math.max(lo, list.get(index + 1).time() - MIN_TIME_EPSILON);
        list.set(index, replacement.withTime(Math.clamp(replacement.time(), lo, hi)));
        return new CurveModel(list, minTime, maxTime, minValue, maxValue);
    }

    /// Returns a copy with {@code keyframe} inserted in sorted order.
    public CurveModel withInserted(CurveKeyframe keyframe) {
        Objects.requireNonNull(keyframe, "keyframe");
        var list = new ArrayList<>(keyframes);
        float t = Math.clamp(keyframe.time(), minTime, maxTime);
        int insertAt = list.size();
        for (int i = 0; i < list.size(); i++) {
            if (t < list.get(i).time()) {
                insertAt = i;
                break;
            }
        }
        list.add(insertAt, keyframe.withTime(t));
        return new CurveModel(list, minTime, maxTime, minValue, maxValue);
    }

    /// Returns a copy with the keyframe at {@code index} removed when at least two keyframes remain.
    public CurveModel withRemoved(int index) {
        if (keyframes.size() <= 2 || index < 0 || index >= keyframes.size()) {
            return this;
        }
        var list = new ArrayList<>(keyframes);
        list.remove(index);
        return new CurveModel(list, minTime, maxTime, minValue, maxValue);
    }

    /// Returns the absolute time coordinate of the outgoing control handle for keyframe {@code index}.
    float outHandleTime(int index) {
        var k0 = keyframes.get(index);
        if (index >= keyframes.size() - 1) return k0.time();
        var k1 = keyframes.get(index + 1);
        float dx = Math.max(0f, k1.time() - k0.time());
        return switch (k0.tangentMode()) {
            case FREE_BEZIER, BROKEN_BEZIER -> k0.time() + Math.clamp(k0.outTangentX(), 0f, dx);
            case LINEAR, AUTO_SMOOTH -> k0.time() + dx / 3f;
            case CONSTANT_STEP -> k0.time();
        };
    }

    /// Returns the absolute value coordinate of the outgoing control handle for keyframe {@code index}.
    float outHandleValue(int index) {
        var k0 = keyframes.get(index);
        if (index >= keyframes.size() - 1) return k0.value();
        var k1 = keyframes.get(index + 1);
        float dx = Math.max(0f, k1.time() - k0.time());
        float dy = k1.value() - k0.value();
        return switch (k0.tangentMode()) {
            case FREE_BEZIER, BROKEN_BEZIER -> k0.value() + k0.outTangentY();
            case LINEAR -> k0.value() + dy / 3f;
            case AUTO_SMOOTH -> k0.value() + autoSlope(index) * dx / 3f;
            case CONSTANT_STEP -> k0.value();
        };
    }

    /// Returns the absolute time coordinate of the incoming control handle for keyframe {@code index}.
    float inHandleTime(int index) {
        var k1 = keyframes.get(index);
        if (index <= 0) return k1.time();
        var k0 = keyframes.get(index - 1);
        float dx = Math.max(0f, k1.time() - k0.time());
        return switch (k1.tangentMode()) {
            case FREE_BEZIER, BROKEN_BEZIER -> k1.time() + Math.clamp(k1.inTangentX(), -dx, 0f);
            case LINEAR, AUTO_SMOOTH, CONSTANT_STEP -> k1.time() - dx / 3f;
        };
    }

    /// Returns the absolute value coordinate of the incoming control handle for keyframe {@code index}.
    float inHandleValue(int index) {
        var k1 = keyframes.get(index);
        if (index <= 0) return k1.value();
        var k0 = keyframes.get(index - 1);
        float dx = Math.max(0f, k1.time() - k0.time());
        float dy = k1.value() - k0.value();
        return switch (k1.tangentMode()) {
            case FREE_BEZIER, BROKEN_BEZIER -> k1.value() + k1.inTangentY();
            case LINEAR -> k1.value() - dy / 3f;
            case AUTO_SMOOTH -> k1.value() - autoSlope(index) * dx / 3f;
            case CONSTANT_STEP -> k1.value();
        };
    }

    /// Computes a monotone cubic (Fritsch-Carlson) slope at {@code index} to prevent spurious overshoot.
    private float autoSlope(int index) {
        int last = keyframes.size() - 1;
        if (last < 1) return 0f;
        if (index == 0) {
            return secantSlope(0, 1);
        }
        if (index == last) {
            return secantSlope(last - 1, last);
        }
        float s0 = secantSlope(index - 1, index);
        float s1 = secantSlope(index, index + 1);
        if (s0 == 0f || s1 == 0f || Math.signum(s0) != Math.signum(s1)) {
            return 0f;
        }
        float h0 = keyframes.get(index).time() - keyframes.get(index - 1).time();
        float h1 = keyframes.get(index + 1).time() - keyframes.get(index).time();
        float w1 = 2f * h1 + h0;
        float w2 = h1 + 2f * h0;
        return (w1 + w2) / (w1 / s0 + w2 / s1);
    }

    /// Computes the secant slope between two adjacent keyframes, returning zero on zero time span.
    private float secantSlope(int i0, int i1) {
        var a = keyframes.get(i0);
        var b = keyframes.get(i1);
        float dx = b.time() - a.time();
        return dx > 0f ? (b.value() - a.value()) / dx : 0f;
    }

    /// Finds the segment index {@code i} such that {@code keyframes[i].time <= time <= keyframes[i + 1].time}.
    private int findSegment(float time) {
        int lo = 0;
        int hi = keyframes.size() - 2;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            float t0 = keyframes.get(mid).time();
            float t1 = keyframes.get(mid + 1).time();
            if (time < t0) {
                hi = mid - 1;
            } else if (time > t1) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        return Math.clamp(lo, 0, keyframes.size() - 2);
    }

    /// Evaluates a 1D cubic Bezier polynomial at parameter {@code t}.
    private static double evalCubic(double p0, double p1, double p2, double p3, double t) {
        double u = 1.0 - t;
        return u * u * u * p0 + 3.0 * u * u * t * p1 + 3.0 * u * t * t * p2 + t * t * t * p3;
    }

    /// Evaluates the derivative of a 1D cubic Bezier polynomial at parameter {@code t}.
    private static double evalCubicDeriv(double p0, double p1, double p2, double p3, double t) {
        double u = 1.0 - t;
        return 3.0 * (u * u * (p1 - p0) + 2.0 * u * t * (p2 - p1) + t * t * (p3 - p2));
    }

    /// Inverts a monotonic cubic Bezier X curve using bracketed Newton steps with bisection fallback.
    private static double invertCubicX(double x0, double x1, double x2, double x3, double targetX) {
        double span = x3 - x0;
        if (span <= 0.0) return 1.0;
        double lo = 0.0;
        double hi = 1.0;
        double t = Math.clamp((targetX - x0) / span, 0.0, 1.0);
        for (int i = 0; i < 32; i++) {
            double err = evalCubic(x0, x1, x2, x3, t) - targetX;
            if (Math.abs(err) <= 1e-7 * span) break;
            if (err < 0.0) lo = t;
            else hi = t;
            double deriv = evalCubicDeriv(x0, x1, x2, x3, t);
            double next = deriv > 1e-9 ? t - err / deriv : Double.NaN;
            t = i < 8 && next > lo && next < hi ? next : (lo + hi) * 0.5;
        }
        return t;
    }
}
