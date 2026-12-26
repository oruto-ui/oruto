package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Aabb;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable renderable node in a {@link Scene3d}.
@SuppressWarnings("exports")
@NotNullByDefault
public record Node3d(String id, Mesh3d mesh, Material3d material, Mat4 transform,
                     boolean visible, boolean pickable, @Nullable Object userData) {
    /// Validates non-null core components.
    public Node3d {
        Objects.requireNonNull(id);
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(material);
        Objects.requireNonNull(transform);
    }

    /// Creates a visible, pickable node with no user data.
    public static Node3d of(String id, Mesh3d mesh, Material3d material, Mat4 transform) {
        return new Node3d(id, mesh, material, transform, true, true, null);
    }

    /// Creates a visible, non-pickable helper node (e.g., grid or axes).
    public static Node3d helper(String id, Mesh3d mesh, Material3d material, Mat4 transform) {
        return new Node3d(id, mesh, material, transform, true, false, null);
    }

    /// Computes the conservative world-space bounding box.
    public Aabb worldBounds() {
        return mesh.bounds().transformed(transform);
    }

    /// Returns a copy with updated visibility.
    public Node3d withVisible(boolean next) {
        return new Node3d(id, mesh, material, transform, next, pickable, userData);
    }

    /// Returns a copy with updated pickability.
    public Node3d withPickable(boolean next) {
        return new Node3d(id, mesh, material, transform, visible, next, userData);
    }

    /// Returns a copy with an updated transform.
    public Node3d withTransform(Mat4 next) {
        return new Node3d(id, mesh, material, next, visible, pickable, userData);
    }

    /// Returns a copy with an updated material.
    public Node3d withMaterial(Material3d next) {
        return new Node3d(id, mesh, next, transform, visible, pickable, userData);
    }
}
