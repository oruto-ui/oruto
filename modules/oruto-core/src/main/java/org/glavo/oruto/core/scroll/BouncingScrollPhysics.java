package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Damped boundary stretch with a bounded return to the logical offset.
@SuppressWarnings("exports")
@NotNullByDefault
public final class BouncingScrollPhysics implements ScrollPhysics {
    /// Default decay rate in inverse seconds.
    public static final double DEFAULT_FRICTION = 4.2;
    /// Fraction of outward travel initially visible at the boundary.
    public static final double DEFAULT_RESISTANCE = 0.55;
    /// Maximum stretch as a fraction of viewport size.
    public static final double MAX_OVERSCROLL_RATIO = 0.45;
    /// Minimum effective viewport length for small controls.
    public static final double MIN_EXTENT_BASE = 120;
    /// Shared default configuration.
    public static final BouncingScrollPhysics INSTANCE = new BouncingScrollPhysics(DEFAULT_FRICTION, DEFAULT_RESISTANCE);
    /// Positive decay rate.
    private final double friction;
    /// Initial stretch per unit of drag.
    private final double resistance;

    /// Uses a positive decay rate and an initial response in (0, 1].
    public BouncingScrollPhysics(double friction, double resistance) {
        if (!Double.isFinite(friction) || friction <= 0 || !(resistance > 0 && resistance <= 1)) {
            throw new IllegalArgumentException("Invalid boundary response");
        }
        this.friction = friction;
        this.resistance = resistance;
    }

    /// Interactive drags may stretch the boundary.
    @Override public boolean allowOverscroll() { return true; }

    /// Outward resistance grows with stretch. Inward travel unwinds one for one.
    @Override public double applyBoundaryOffset(ScrollMetrics metrics, double current, double delta) {
        if (current * delta < 0) return current > 0 ? Math.max(0, current + delta) : Math.min(0, current + delta);
        double limit = Math.max(MIN_EXTENT_BASE, metrics.viewportExtent()) * MAX_OVERSCROLL_RATIO;
        double room = Math.max(0, limit - Math.abs(current));
        // Integrate quadratic damping over the whole sample so subdividing a drag preserves stretch.
        return Math.clamp(current + delta * resistance * (room / limit)
                * (room / (limit + Math.abs(delta) * resistance * (room / limit))), -limit, limit);
    }

    /// Logical coasting stays within bounds.
    @Override public double projectLanding(ScrollMetrics metrics, double offset, double velocity) {
        return metrics.clamp(Double.isFinite(velocity) ? offset + velocity / friction : offset);
    }

    /// Bounds the ease-out time even for slow releases.
    @Override public double ballisticDurationSeconds(double distance, double speed) {
        return Math.clamp(3 * distance / Math.max(1, speed), 0.22, 0.55);
    }
}
