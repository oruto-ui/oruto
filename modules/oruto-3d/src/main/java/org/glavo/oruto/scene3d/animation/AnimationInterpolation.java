package org.glavo.oruto.scene3d.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Interpolation strategy applied between consecutive keyframes in an {@link AnimationChannel3D}.
@NotNullByDefault
public enum AnimationInterpolation {
    /// Holds the left keyframe value unchanged until the next keyframe timestamp is reached.
    STEP,
    /// Linearly interpolates translations and scales and applies shortest-path spherical interpolation to rotations.
    LINEAR,
    /// Evaluates a glTF 2.0 cubic Hermite spline using per-keyframe {@code (inTangent, value, outTangent)} triples.
    CUBICSPLINE
}
