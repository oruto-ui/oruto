package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.LayerSpec;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Composites a child as one isolated layer.
@SuppressWarnings("exports")
@NotNullByDefault
public record LayerNode(long nodeId, LayerSpec spec, SceneNode child) implements SceneNode {
    /// Requires complete node data.
    public LayerNode {
        Objects.requireNonNull(spec);
        Objects.requireNonNull(child);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        var box = child.localBounds();
        @Nullable Rect limit = spec.bounds();
        return limit == null ? box : box.intersect(limit);
    }
}
