package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Two-dimensional scroll displacement in logical pixels.
///
/// Sign convention matches {@link ScrollPosition#consumeDelta} and {@link ScrollableViewport}:
/// - Positive {@code dx} / {@code dy} increases scroll offset (scrolling toward the trailing/bottom edge;
///   pointer dragged upward or leftward).
/// - Negative {@code dx} / {@code dy} decreases scroll offset (scrolling toward the leading/top edge;
///   pointer dragged downward or rightward).
@NotNullByDefault
public record NestedScrollDelta(double dx, double dy) {
    /// Shared zero displacement.
    public static final NestedScrollDelta ZERO = new NestedScrollDelta(0d, 0d);

    /// Constructs a delta containing {@code delta} on {@code axis} and zero orthogonally.
    public static NestedScrollDelta forAxis(ScrollAxis axis, double delta) {
        Objects.requireNonNull(axis, "axis");
        return axis == ScrollAxis.HORIZONTAL ? new NestedScrollDelta(delta, 0d) : new NestedScrollDelta(0d, delta);
    }

    /// Reports whether both components are exactly zero.
    public boolean isZero() {
        return dx == 0d && dy == 0d;
    }

    /// Returns the component matching {@code axis}.
    public double component(ScrollAxis axis) {
        return Objects.requireNonNull(axis, "axis") == ScrollAxis.HORIZONTAL ? dx : dy;
    }

    /// Returns the component-wise sum of {@code this} and {@code other}.
    public NestedScrollDelta plus(NestedScrollDelta other) {
        Objects.requireNonNull(other, "other");
        return isZero() ? other : other.isZero() ? this : new NestedScrollDelta(dx + other.dx, dy + other.dy);
    }

    /// Returns the component-wise difference {@code this - other}.
    public NestedScrollDelta minus(NestedScrollDelta other) {
        Objects.requireNonNull(other, "other");
        return other.isZero() ? this : new NestedScrollDelta(dx - other.dx, dy - other.dy);
    }

    /// Clamps consumed travel to finite, same-sign values within {@code [0, available]}.
    public NestedScrollDelta clampConsumed(NestedScrollDelta available) {
        Objects.requireNonNull(available, "available");
        double cx = clampAxis(dx, available.dx);
        double cy = clampAxis(dy, available.dy);
        if (cx == dx && cy == dy) return this;
        return cx == 0d && cy == 0d ? ZERO : new NestedScrollDelta(cx, cy);
    }

    /// Clamps a single consumed axis component into {@code [0, available]} respecting sign.
    static double clampAxis(double consumed, double available) {
        if (available == 0d || !Double.isFinite(consumed) || !Double.isFinite(available)) return 0d;
        return available > 0d ? Math.clamp(consumed, 0d, available) : Math.clamp(consumed, available, 0d);
    }
}
