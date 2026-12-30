package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Exact ray-triangle hit produced by {@link Scene3D#pick(org.glavo.oruto.scene3d.math.Ray)}.
@NotNullByDefault
public record PickHit3D(Node3D node, int triangleIndex, float distance, Vec3 worldPoint, Vec3 worldNormal) {
    /// Validates non-null references.
    public PickHit3D {
        Objects.requireNonNull(node);
        Objects.requireNonNull(worldPoint);
        Objects.requireNonNull(worldNormal);
    }
}
