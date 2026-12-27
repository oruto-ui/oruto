package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Boundary response and ballistic coasting math for one scroll axis.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ScrollPhysics {
    /// Clamping physics with hard boundaries and smooth ease-out deceleration.
    static ScrollPhysics clamping() { return ClampingScrollPhysics.INSTANCE; }

    /// Rubber-band overscroll physics with damped stretch and smooth bounce-back.
    static ScrollPhysics bouncing() { return BouncingScrollPhysics.INSTANCE; }

    /// Whether interactive drags may visually stretch past min/max scroll extents.
    boolean allowOverscroll();

    /// Computes the next signed visual overscroll offset from an unconsumed boundary delta.
    /// Returns 0 for clamping physics.
    double applyBoundaryOffset(ScrollMetrics metrics, double currentOverscroll, double unconsumedDelta);

    /// Projects a deterministic resting offset from current offset and logical scroll velocity (dp/s).
    /// Positive velocity scrolls toward larger offsets.
    double projectLanding(ScrollMetrics metrics, double currentOffset, double velocityDpPerSec);

    /// Finite ballistic coast duration in seconds for the given travel distance and initial speed.
    double ballisticDurationSeconds(double distanceDp, double initialSpeedDpPerSec);

    /// Finite bounce-back duration in seconds when releasing from visual overscroll.
    default double bounceBackDurationSeconds(double overscrollDistanceDp) {
        return Math.clamp(0.22 + Math.abs(overscrollDistanceDp) / 600.0, 0.22, 0.42);
    }

    /// Normalized easing progress in [0, 1] for normalized time t in [0, 1].
    default double sampleProgress(double t) {
        double rem = 1.0 - Math.clamp(t, 0.0, 1.0);
        return 1.0 - rem * rem * rem;
    }
}
