package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Maps child coordinates into the parent with a local affine transform.
@SuppressWarnings("exports")
@NotNullByDefault
public record TransformNode(long nodeId, Affine transform, SceneNode child) implements SceneNode {
    /// Requires complete node data.
    public TransformNode {
        Objects.requireNonNull(transform);
        Objects.requireNonNull(child);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        var box = child.localBounds();
        return box.isEmpty() ? Rect.EMPTY : transform.transformBounds(box);
    }
}
