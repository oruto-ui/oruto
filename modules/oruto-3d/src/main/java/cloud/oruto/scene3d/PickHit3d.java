package cloud.oruto.scene3d;

import cloud.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Exact ray-triangle hit produced by {@link Scene3d#pick(cloud.oruto.scene3d.math.Ray)}.
@SuppressWarnings("exports")
@NotNullByDefault
public record PickHit3d(Node3d node, int triangleIndex, float distance, Vec3 worldPoint, Vec3 worldNormal) {
    /// Validates non-null references.
    public PickHit3d {
        Objects.requireNonNull(node);
        Objects.requireNonNull(worldPoint);
        Objects.requireNonNull(worldNormal);
    }
}
