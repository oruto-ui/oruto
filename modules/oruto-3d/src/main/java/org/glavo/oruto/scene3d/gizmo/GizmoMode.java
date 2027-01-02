package org.glavo.oruto.scene3d.gizmo;

import org.jetbrains.annotations.NotNullByDefault;

/// Transformation operation exposed by {@link TransformGizmo3D}.
@NotNullByDefault
public enum GizmoMode {
    /// Translates the target along an axis line, axis plane, or camera-facing plane.
    TRANSLATE,
    /// Rotates the target around an axis plane normal.
    ROTATE,
    /// Scales the target along a local axis or uniformly from the center handle.
    SCALE
}
