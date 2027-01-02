package org.glavo.oruto.scene3d.gizmo;

import org.jetbrains.annotations.NotNullByDefault;

/// Reference coordinate frame used by {@link TransformGizmo3D} handles.
@NotNullByDefault
public enum GizmoSpace {
    /// Aligns gizmo handles with global world {@code X}, {@code Y}, and {@code Z} axes.
    WORLD,
    /// Aligns gizmo handles with the target transform's rotated local basis axes.
    LOCAL
}
