package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered children in a shared coordinate system.
@SuppressWarnings("exports")
@NotNullByDefault
public record GroupNode(long nodeId, @Unmodifiable List<SceneNode> children) implements SceneNode {
    /// Snapshots children in paint order.
    public GroupNode {
        children = List.copyOf(children);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        return localBounds(null);
    }

    /// Returns the conservative extent under sampled transforms.
    @Override
    public Rect localBounds(@Nullable EvaluatedPose pose) {
        Rect result = Rect.EMPTY;
        for (var child : children) {
            result = result.union(child.localBounds(pose));
        }
        return result;
    }
}
