package org.glavo.oruto.charts.trace;

import org.jetbrains.annotations.NotNullByDefault;

/// Segment interpolation mode for {@link LineTrace} and {@link AreaTrace} outlines.
@NotNullByDefault
public enum LineInterpolation {
    /// Straight line segments between adjacent finite points.
    LINEAR,
    /// Horizontal step holding the previous Y value until the next X coordinate.
    STEP_AFTER,
    /// Vertical step jumping to the next Y value at the previous X coordinate.
    STEP_BEFORE,
    /// Fritsch-Carlson monotone cubic Hermite spline (smooth without overshoot).
    SMOOTH_MONOTONE
}
