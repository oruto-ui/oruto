package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.ClipShape;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Constrains a child to an immutable local shape.
@SuppressWarnings("exports")
@NotNullByDefault
public record ClipNode(long nodeId, ClipShape clip, SceneNode child) implements SceneNode {
    /// Requires complete node data.
    public ClipNode {
        Objects.requireNonNull(clip);
        Objects.requireNonNull(child);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        return child.localBounds().intersect(clip.bounds());
    }
}
