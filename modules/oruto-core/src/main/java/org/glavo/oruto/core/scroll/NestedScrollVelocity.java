package org.glavo.oruto.core.scroll;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Two-dimensional scroll velocity in logical pixels per second.
///
/// Sign convention matches {@link NestedScrollDelta}:
/// - Positive {@code vx} / {@code vy} increases scroll offset (flinging toward the trailing/bottom edge).
/// - Negative {@code vx} / {@code vy} decreases scroll offset (flinging toward the leading/top edge).
@NotNullByDefault
public record NestedScrollVelocity(double vx, double vy) {
    /// Shared zero velocity.
    public static final NestedScrollVelocity ZERO = new NestedScrollVelocity(0d, 0d);

    /// Constructs a velocity containing {@code value} on {@code axis} and zero orthogonally.
    public static NestedScrollVelocity forAxis(ScrollAxis axis, double value) {
        Objects.requireNonNull(axis, "axis");
        return axis == ScrollAxis.HORIZONTAL ? new NestedScrollVelocity(value, 0d) : new NestedScrollVelocity(0d, value);
    }

    /// Reports whether both velocity components are exactly zero.
    public boolean isZero() {
        return vx == 0d && vy == 0d;
    }

    /// Returns the component matching {@code axis}.
    public double component(ScrollAxis axis) {
        return Objects.requireNonNull(axis, "axis") == ScrollAxis.HORIZONTAL ? vx : vy;
    }

    /// Returns the Euclidean speed magnitude in logical pixels per second.
    public double speed() {
        return Math.hypot(vx, vy);
    }

    /// Returns the component-wise sum of {@code this} and {@code other}.
    public NestedScrollVelocity plus(NestedScrollVelocity other) {
        Objects.requireNonNull(other, "other");
        return isZero() ? other : other.isZero() ? this : new NestedScrollVelocity(vx + other.vx, vy + other.vy);
    }

    /// Returns the component-wise difference {@code this - other}.
    public NestedScrollVelocity minus(NestedScrollVelocity other) {
        Objects.requireNonNull(other, "other");
        return other.isZero() ? this : new NestedScrollVelocity(vx - other.vx, vy - other.vy);
    }

    /// Clamps consumed velocity to finite, same-sign values within {@code [0, available]}.
    public NestedScrollVelocity clampConsumed(NestedScrollVelocity available) {
        Objects.requireNonNull(available, "available");
        double cx = NestedScrollDelta.clampAxis(vx, available.vx);
        double cy = NestedScrollDelta.clampAxis(vy, available.vy);
        if (cx == vx && cy == vy) return this;
        return cx == 0d && cy == 0d ? ZERO : new NestedScrollVelocity(cx, cy);
    }
}
