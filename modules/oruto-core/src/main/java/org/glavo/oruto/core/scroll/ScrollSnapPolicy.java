package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Projects a resting position onto discrete stops independently of scroll physics.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface ScrollSnapPolicy {
    /// Only enforces logical boundaries.
    ScrollSnapPolicy NONE = (metrics, start, projected, scrollOne) -> metrics.clamp(projected);

    /// Snaps to fixed intervals measured from the leading extent.
    static ScrollSnapPolicy interval(double intervalDp) {
        if (!Double.isFinite(intervalDp) || intervalDp <= 0) throw new IllegalArgumentException("Invalid interval");
        return stops((metrics, reference, direction) -> grid(metrics, reference, direction, intervalDp));
    }

    /// Snaps to pages using the current viewport size.
    static ScrollSnapPolicy page() {
        return stops((metrics, reference, direction) -> grid(metrics, reference, direction, metrics.viewportExtent()));
    }

    /// Selects a grid point, including the clipped trailing page.
    private static double grid(ScrollMetrics metrics, double reference, int direction, double interval) {
        if (interval == 0) return metrics.clamp(reference);
        double index = (reference - metrics.minScrollExtent()) / interval;
        double k = direction > 0 ? Math.floor(index) + 1 : direction < 0 ? Math.ceil(index) - 1 : Math.round(index);
        return metrics.clamp(metrics.minScrollExtent() + k * interval);
    }

    /// Locates stops in viewport-specific geometry.
    @FunctionalInterface
    @NotNullByDefault
    interface StopFinder {
        /// Returns the nearest stop, strictly before or after the reference for direction -1 or +1.
        /// Returns the reference when no such stop exists.
        double stop(ScrollMetrics metrics, double reference, int direction);
    }

    /// Applies common one-stop and wheel rules to ordered stops.
    static ScrollSnapPolicy stops(StopFinder finder) {
        return new Stops(finder);
    }

    /// Projects travel relative to the original gesture position.
    double snapTarget(ScrollMetrics metrics, double startOffset, double projectedOffset, boolean scrollOne);

    /// Resolves wheel travel on this axis.
    default double wheelTarget(ScrollMetrics metrics, double currentOffset, double delta, boolean scrollOne) {
        return delta == 0 ? metrics.clamp(currentOffset)
                : snapTarget(metrics, currentOffset, currentOffset + delta, scrollOne);
    }

    /// Whether a moving wheel tick consumes the whole notch.
    default boolean isSnapping() { return this != NONE; }
}

/// Common stop selection for intervals, viewport pages and child geometry.
@NotNullByDefault
record Stops(ScrollSnapPolicy.StopFinder finder) implements ScrollSnapPolicy {
    /// Limits travel to the neighboring stop on either side of the nearest origin.
    @Override public double snapTarget(ScrollMetrics metrics, double start, double projected, boolean scrollOne) {
        double target = finder.stop(metrics, metrics.clamp(projected), 0);
        if (!scrollOne) return target;
        double origin = finder.stop(metrics, start, 0);
        if (target > origin) return Math.min(target, finder.stop(metrics, origin, 1));
        if (target < origin) return Math.max(target, finder.stop(metrics, origin, -1));
        return target;
    }

    /// Even a small tick advances to the next distinct stop when possible.
    @Override public double wheelTarget(ScrollMetrics metrics, double current, double delta, boolean scrollOne) {
        if (delta == 0) return metrics.clamp(current);
        double target = snapTarget(metrics, current, current + delta, scrollOne);
        return (target - current) * delta > 0 ? target : finder.stop(metrics, current, delta > 0 ? 1 : -1);
    }
}
