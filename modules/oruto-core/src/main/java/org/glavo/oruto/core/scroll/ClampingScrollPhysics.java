package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Hard boundaries with velocity-proportional coasting.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ClampingScrollPhysics implements ScrollPhysics {
    /// Default decay rate in inverse seconds.
    public static final double DEFAULT_FRICTION = 4.5;
    /// Release speeds below this many dp per second do not coast.
    public static final double VELOCITY_DEADZONE = 15;
    /// Shared default configuration.
    public static final ClampingScrollPhysics INSTANCE = new ClampingScrollPhysics(DEFAULT_FRICTION);
    /// Positive decay rate.
    private final double friction;

    /// Creates hard boundaries with a finite positive decay rate.
    public ClampingScrollPhysics(double friction) {
        if (!Double.isFinite(friction) || friction <= 0) throw new IllegalArgumentException("Invalid friction");
        this.friction = friction;
    }

    /// Travel ends at the boundary.
    @Override public boolean allowOverscroll() { return false; }

    /// Hard boundaries never stretch.
    @Override public double applyBoundaryOffset(ScrollMetrics metrics, double currentOverscroll, double delta) {
        return 0;
    }

    /// Suppresses jitter at release and clips the projected distance.
    @Override public double projectLanding(ScrollMetrics metrics, double offset, double velocity) {
        return metrics.clamp(!Double.isFinite(velocity) || Math.abs(velocity) < VELOCITY_DEADZONE
                ? offset : offset + velocity / friction);
    }

    /// Limits coasting to half a second.
    @Override public double ballisticDurationSeconds(double distance, double speed) {
        return Math.clamp(3 * distance / Math.max(1, speed), 0.2, 0.5);
    }
}
