package org.glavo.oruto.scene.tree;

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
        Rect result = Rect.EMPTY;
        for (var child : children) {
            result = result.union(child.localBounds());
        }
        return result;
    }
}
