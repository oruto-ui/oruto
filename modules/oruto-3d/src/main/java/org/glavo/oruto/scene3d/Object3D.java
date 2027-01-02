package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.Transform3D;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable node in an articulated hierarchical 3D scene graph.
///
/// Transforms, visibility, and pickability inherit down the tree from parent to child.
@NotNullByDefault
public sealed interface Object3D permits Group3D, MeshNode3D, InstancedMeshNode3D, LightNode3D, CameraNode3D {
    /// Logical node identifier.
    String id();

    /// Local-space TRS transform relative to this node's parent.
    Transform3D localTransform();

    /// Whether this node and its subtree participate in rendering and picking.
    boolean visible();

    /// Whether this node and its subtree participate in ray picking.
    boolean pickable();

    /// Optional application-defined payload attached to this node.
    @Nullable Object userData();

    /// Immutable list of child nodes.
    @Unmodifiable List<Object3D> children();
}
