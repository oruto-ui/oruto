package org.glavo.oruto.core;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;

/// Standalone, origin-shifted, pose-frozen vector snapshot of a mounted widget subtree.
@NotNullByDefault
public record WidgetSnapshot(
        Scene scene,
        Rect sourceBounds,
        Rect captureBounds,
        float scaleFactor
) {
    /// Validates non-null geometry and positive finite scale.
    public WidgetSnapshot {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(sourceBounds, "sourceBounds");
        Objects.requireNonNull(captureBounds, "captureBounds");
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0f) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
    }

    /// Whether the captured bounding rectangle has zero area.
    public boolean isEmpty() {
        return captureBounds.isEmpty();
    }

    /// Rounded physical pixel width corresponding to {@link #captureBounds()} at {@link #scaleFactor()}.
    public int physicalWidth() {
        return captureBounds.isEmpty() ? 0 : Math.max(1, Math.round(captureBounds.width() * scaleFactor));
    }

    /// Rounded physical pixel height corresponding to {@link #captureBounds()} at {@link #scaleFactor()}.
    public int physicalHeight() {
        return captureBounds.isEmpty() ? 0 : Math.max(1, Math.round(captureBounds.height() * scaleFactor));
    }
}
