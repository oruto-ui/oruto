package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Logical distances along one axis. A programmatic offset may lie outside the travel range.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScrollMetrics(double offset, double minScrollExtent, double maxScrollExtent,
                            double viewportExtent, double contentExtent) {
    /// Detached controller snapshot.
    public static final ScrollMetrics EMPTY = new ScrollMetrics(0, 0, 0, 0, 0);

    /// Requires finite distances, ordered limits and nonnegative dimensions.
    public ScrollMetrics {
        if (!Double.isFinite(offset) || !Double.isFinite(minScrollExtent) || !Double.isFinite(maxScrollExtent)
                || !Double.isFinite(viewportExtent) || !Double.isFinite(contentExtent)
                || minScrollExtent > maxScrollExtent || viewportExtent < 0 || contentExtent < 0) {
            throw new IllegalArgumentException("Invalid scroll metrics");
        }
    }

    /// Whether a programmatic offset lies beyond either boundary.
    public boolean outOfRange() { return offset < minScrollExtent || offset > maxScrollExtent; }

    /// Whether there is any available travel.
    public boolean canScroll() { return maxScrollExtent > minScrollExtent; }

    /// Whether the leading limit has been reached or passed.
    public boolean atStart() { return offset <= minScrollExtent; }

    /// Whether the trailing limit has been reached or passed.
    public boolean atEnd() { return offset >= maxScrollExtent; }

    /// Restricts a candidate offset to the travel range.
    public double clamp(double candidate) { return Math.clamp(candidate, minScrollExtent, maxScrollExtent); }

    /// Normalized progress, zero for an empty range.
    public double scrollFraction() {
        if (!canScroll() || atStart()) return 0;
        if (atEnd()) return 1;
        double range = maxScrollExtent - minScrollExtent;
        return Double.isFinite(range) ? (offset - minScrollExtent) / range
                : (offset / 2 - minScrollExtent / 2) / (maxScrollExtent / 2 - minScrollExtent / 2);
    }
}
