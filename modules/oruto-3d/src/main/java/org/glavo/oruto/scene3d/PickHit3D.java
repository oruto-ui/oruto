package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Exact ray-triangle hit produced by {@link Scene3D#pick(org.glavo.oruto.scene3d.math.Ray)}.
///
/// For {@link InstancedMeshNode3D} hits, {@link #instanceIndex()} is the zero-based instance index;
/// otherwise it is {@code -1}. For hierarchical {@link Object3D} hits, {@link #node()} is populated
/// with a lightweight {@link Node3D} carrying the hit node's ID, mesh, material, resolved world matrix,
/// and user data so legacy callers can read {@code hit.node().id()} unconditionally.
@NotNullByDefault
public record PickHit3D(Node3D node, int triangleIndex, float distance, Vec3 worldPoint, Vec3 worldNormal,
                        int instanceIndex, Vec3 barycentric, float u, float v) {
    /// Validates non-null references.
    public PickHit3D {
        Objects.requireNonNull(node);
        Objects.requireNonNull(worldPoint);
        Objects.requireNonNull(worldNormal);
        Objects.requireNonNull(barycentric);
    }

    /// Backward-compatible 5-argument constructor for non-instanced hits without barycentric or UV coordinates.
    public PickHit3D(Node3D node, int triangleIndex, float distance, Vec3 worldPoint, Vec3 worldNormal) {
        this(node, triangleIndex, distance, worldPoint, worldNormal, -1, Vec3.ZERO, 0f, 0f);
    }
}
