package org.glavo.oruto.scene.tree;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.DisplayList;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Positions a reusable fragment at a local offset.
@SuppressWarnings("exports")
@NotNullByDefault
public record DisplayListNode(long nodeId, Point offset, DisplayList displayList) implements SceneNode {
    /// Requires complete node data.
    public DisplayListNode {
        Objects.requireNonNull(offset);
        Objects.requireNonNull(displayList);
    }

    /// Returns the conservative extent in parent coordinates.
    @Override
    public Rect localBounds() {
        var box = displayList.bounds();
        return box.isEmpty() ? Rect.EMPTY : new Rect(box.x() + offset.x(), box.y() + offset.y(),
                box.width(), box.height());
    }
}
