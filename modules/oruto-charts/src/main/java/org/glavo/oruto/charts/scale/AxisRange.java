package org.glavo.oruto.charts.scale;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Closed finite numeric interval {@code [min, max]} with strictly positive span.
@NotNullByDefault
public record AxisRange(double min, double max) {
    /// Validates finite ordered endpoints with positive span.
    public AxisRange {
        if (!Double.isFinite(min) || !Double.isFinite(max) || !(max > min)) {
            throw new IllegalArgumentException("Invalid axis range: [" + min + ", " + max + "]");
        }
    }

    /// Creates a valid range, symmetrically expanding degenerate {@code min == max} inputs.
    public static AxisRange safe(double min, double max) {
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            return new AxisRange(0.0, 1.0);
        }
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        if (hi > lo) {
            return new AxisRange(lo, hi);
        }
        double pad = lo == 0.0 ? 1.0 : Math.max(1e-6, Math.abs(lo) * 0.05);
        return new AxisRange(lo - pad, hi + pad);
    }

    /// Returns {@code max - min}.
    public double span() {
        return max - min;
    }

    /// Returns the midpoint {@code (min + max) * 0.5}.
    public double center() {
        return (min + max) * 0.5;
    }

    /// Returns true when {@code value} lies inside {@code [min, max]}.
    public boolean contains(double value) {
        return Double.isFinite(value) && value >= min && value <= max;
    }

    /// Expands both ends by {@code fraction * span()}.
    public AxisRange padded(double fraction) {
        if (!Double.isFinite(fraction) || fraction == 0.0) return this;
        double pad = span() * fraction;
        double lo = min - pad;
        double hi = max + pad;
        return hi > lo && Double.isFinite(lo) && Double.isFinite(hi) ? new AxisRange(lo, hi) : this;
    }

    /// Scales the interval around {@code anchor} by {@code factor} (values {@code < 1} zoom in).
    public AxisRange zoomAround(double anchor, double factor) {
        if (!Double.isFinite(anchor) || !Double.isFinite(factor) || !(factor > 0.0)) return this;
        double lo = anchor + (min - anchor) * factor;
        double hi = anchor + (max - anchor) * factor;
        if (!Double.isFinite(lo) || !Double.isFinite(hi) || !(hi - lo > 1e-12)) return this;
        return new AxisRange(lo, hi);
    }

    /// Translates both endpoints by {@code delta}.
    public AxisRange panBy(double delta) {
        if (!Double.isFinite(delta) || delta == 0.0) return this;
        double lo = min + delta;
        double hi = max + delta;
        return Double.isFinite(lo) && Double.isFinite(hi) && hi > lo ? new AxisRange(lo, hi) : this;
    }

    /// Returns the smallest range enclosing both intervals.
    public AxisRange union(AxisRange other) {
        Objects.requireNonNull(other, "other");
        return new AxisRange(Math.min(min, other.min), Math.max(max, other.max));
    }
}
