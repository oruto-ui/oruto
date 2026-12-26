package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.Nullable;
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
        return localBounds(null);
    }

    /// Returns the conservative extent under sampled transforms.
    @Override
    public Rect localBounds(@Nullable EvaluatedPose pose) {
        return child.localBounds(pose).intersect(clip.bounds());
    }
}
