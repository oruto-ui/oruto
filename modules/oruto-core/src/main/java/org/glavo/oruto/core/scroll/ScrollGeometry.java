package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 2D scroll geometry snapshot for deduplicated scroll observation.
@NotNullByDefault
public record ScrollGeometry(
        double offsetX,
        double offsetY,
        double minScrollX,
        double minScrollY,
        double maxScrollX,
        double maxScrollY,
        double viewportWidth,
        double viewportHeight,
        double contentWidth,
        double contentHeight) {
    /// Floating-point tolerance for edge checks.
    private static final double EPSILON = 1e-3;

    /// Builds a 2D snapshot from a single-axis viewport's metrics.
    public static ScrollGeometry fromAxis(ScrollMetrics metrics, ScrollAxis axis) {
        Objects.requireNonNull(metrics, "metrics");
        Objects.requireNonNull(axis, "axis");
        return axis == ScrollAxis.HORIZONTAL
                ? new ScrollGeometry(metrics.offset(), 0, metrics.minScrollExtent(), 0,
                        metrics.maxScrollExtent(), 0, metrics.viewportExtent(), 0, metrics.contentExtent(), 0)
                : new ScrollGeometry(0, metrics.offset(), 0, metrics.minScrollExtent(),
                        0, metrics.maxScrollExtent(), 0, metrics.viewportExtent(), 0, metrics.contentExtent());
    }

    /// Builds a 2D snapshot combining independent horizontal and vertical metrics.
    public static ScrollGeometry fromAxes(ScrollMetrics horizontal, ScrollMetrics vertical) {
        Objects.requireNonNull(horizontal, "horizontal");
        Objects.requireNonNull(vertical, "vertical");
        return new ScrollGeometry(
                horizontal.offset(), vertical.offset(),
                horizontal.minScrollExtent(), vertical.minScrollExtent(),
                horizontal.maxScrollExtent(), vertical.maxScrollExtent(),
                horizontal.viewportExtent(), vertical.viewportExtent(),
                horizontal.contentExtent(), vertical.contentExtent());
    }

    /// Reports whether vertical scroll is at or before its top boundary.
    public boolean isAtTop() {
        return offsetY <= minScrollY + EPSILON;
    }

    /// Reports whether vertical scroll is at or beyond its bottom boundary.
    public boolean isAtBottom() {
        return offsetY >= maxScrollY - EPSILON;
    }

    /// Reports whether horizontal scroll is at or before its leading boundary.
    public boolean isAtStart() {
        return offsetX <= minScrollX + EPSILON;
    }

    /// Reports whether horizontal scroll is at or beyond its trailing boundary.
    public boolean isAtEnd() {
        return offsetX >= maxScrollX - EPSILON;
    }

    /// Normalized horizontal scroll progress in `[0, 1]`, or `0` when non-scrollable.
    public double progressX() {
        double range = maxScrollX - minScrollX;
        return range <= 0 ? 0 : Math.clamp((offsetX - minScrollX) / range, 0, 1);
    }

    /// Normalized vertical scroll progress in `[0, 1]`, or `0` when non-scrollable.
    public double progressY() {
        double range = maxScrollY - minScrollY;
        return range <= 0 ? 0 : Math.clamp((offsetY - minScrollY) / range, 0, 1);
    }
}
