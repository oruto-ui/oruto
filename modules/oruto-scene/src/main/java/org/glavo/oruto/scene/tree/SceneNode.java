package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Spatial node with a stable logical ID. Siblings are matched by ID across commits.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface SceneNode permits GroupNode, TransformNode, ClipNode, LayerNode, ScrollNode, DisplayListNode {
    /// Stable identifier independent of the commit version.
    long nodeId();

    /// Conservative extent in parent coordinates.
    Rect localBounds();

    /// Conservative extent including sampled descendant transforms.
    default Rect localBounds(@Nullable EvaluatedPose pose) {
        return localBounds();
    }
}
