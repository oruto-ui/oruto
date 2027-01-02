package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Tangent interpolation mode controlling how a {@link CurveKeyframe} connects to adjacent segments.
@NotNullByDefault
public enum CurveTangentMode {
    /// Straight line segment to the next keyframe.
    LINEAR,
    /// Automatically computed monotone cubic (Fritsch-Carlson) smooth tangent.
    AUTO_SMOOTH,
    /// Free cubic Bezier handles where incoming and outgoing tangents stay aligned/mirrored.
    FREE_BEZIER,
    /// Independent incoming and outgoing cubic Bezier tangent vectors allowing corners.
    BROKEN_BEZIER,
    /// Holds the keyframe's value constant until the next keyframe's time.
    CONSTANT_STEP
}
