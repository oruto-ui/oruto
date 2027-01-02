package org.glavo.oruto.scene3d.animation;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.scene3d.math.Mat4;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable skeletal joint hierarchy binding ordered scene-graph node identifiers to inverse-bind matrices.
@NotNullByDefault
public record Skeleton3D(String name, @Unmodifiable List<String> jointNodeIds,
                         @Unmodifiable List<Mat4> inverseBindMatrices) {
    /// Maximum supported joint count per skeleton (matching glTF 2.0 WebGPU/mobile skinning budgets).
    public static final int MAX_JOINTS = 64;

    /// Validates joint count bounds and matching inverse-bind matrix count, snapshotting both lists immutably.
    public Skeleton3D {
        Objects.requireNonNull(name, "name");
        jointNodeIds = List.copyOf(Objects.requireNonNull(jointNodeIds, "jointNodeIds"));
        inverseBindMatrices = List.copyOf(Objects.requireNonNull(inverseBindMatrices, "inverseBindMatrices"));
        int count = jointNodeIds.size();
        if (count < 1 || count > MAX_JOINTS) {
            throw new IllegalArgumentException(
                    "jointNodeIds size must be in [1, " + MAX_JOINTS + "], got " + count);
        }
        if (inverseBindMatrices.size() != count) {
            throw new IllegalArgumentException(
                    "inverseBindMatrices size (" + inverseBindMatrices.size()
                            + ") must match jointNodeIds size (" + count + ")");
        }
    }

    /// Number of joints in this skeleton.
    public int jointCount() {
        return jointNodeIds.size();
    }
}
