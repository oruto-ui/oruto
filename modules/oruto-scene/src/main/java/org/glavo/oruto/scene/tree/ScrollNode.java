package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// The child point (scrollX, scrollY) maps to the viewport's top-left corner.
@SuppressWarnings("exports")
@NotNullByDefault
public record ScrollNode(long nodeId, Rect viewport, double scrollX, double scrollY, SceneNode child) implements SceneNode {
    /// Requires finite double-precision offsets.
    public ScrollNode {
        Objects.requireNonNull(viewport);
        Objects.requireNonNull(child);
        if (!Double.isFinite(scrollX) || !Double.isFinite(scrollY)) {
            throw new IllegalArgumentException("Nonfinite scroll position");
        }
    }

    /// Returns the fixed viewport regardless of scroll position.
    @Override
    public Rect localBounds() {
        return viewport;
    }
}
