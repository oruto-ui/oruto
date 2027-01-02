package org.glavo.oruto.scene3d.gizmo;

import org.jetbrains.annotations.NotNullByDefault;

/// Active or hovered handle constraint of a {@link TransformGizmo3D}.
@NotNullByDefault
public enum GizmoAxis {
    /// No handle selected or hovered.
    NONE,
    /// Single X axis handle.
    X,
    /// Single Y axis handle.
    Y,
    /// Single Z axis handle.
    Z,
    /// Dual-axis XY plane handle (normal Z).
    XY,
    /// Dual-axis XZ plane handle (normal Y).
    XZ,
    /// Dual-axis YZ plane handle (normal X).
    YZ,
    /// Free camera-facing translation or uniform scale center handle.
    VIEW_FREE
}
