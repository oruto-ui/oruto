package org.glavo.oruto.core.scroll;

import java.time.Duration;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.jetbrains.annotations.NotNullByDefault;

/// One logical axis of a viewport, in double-precision logical pixels.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ScrollPosition {
    /// Direction of travel.
    ScrollAxis axis();

    /// Current logical offset, independent of the placement origin.
    double offset();

    /// Signed visual displacement beyond the logical boundary.
    default double overscroll() { return 0; }

    /// Absolute offset including boundary stretch.
    default double visualOffset() { return offset() + overscroll(); }

    /// Animates a finite seek or jumps immediately on positions without animation support.
    default void animateTo(double offset, Duration duration) {
        AxisScrollPosition.checkAnimation(offset, duration);
        jumpTo(offset);
    }

    /// Lower travel limit.
    double minScrollExtent();

    /// Upper travel limit.
    double maxScrollExtent();

    /// Visible length.
    double viewportExtent();

    /// Total document length.
    double contentExtent();

    /// Reads the current position, including in-progress layout adjustments.
    default ScrollMetrics metrics() {
        return new ScrollMetrics(offset(), minScrollExtent(), maxScrollExtent(), viewportExtent(), contentExtent());
    }

    /// Seeks using the viewport's programmatic positioning rules.
    void jumpTo(double offset);

    /// Applies bounded movement and returns the unused part of a finite delta.
    default double consumeDelta(double delta) {
        if (!Double.isFinite(delta)) throw new IllegalArgumentException("Nonfinite scroll delta");
        double previous = offset();
        double min = minScrollExtent(), max = maxScrollExtent();
        if (delta == 0 || delta < 0 && previous <= min || delta > 0 && previous >= max) return delta;
        double next = Math.clamp(previous + delta, min, max);
        if (next == previous) return delta;
        jumpTo(next);
        return delta - (offset() - previous);
    }

    /// Whether any movement was consumed.
    default boolean scrollBy(double delta) { return consumeDelta(delta) != delta; }

    /// Reactive snapshot with layout adjustments published after commit.
    ReadableSignal<ScrollMetrics> metricsSignal();
}
