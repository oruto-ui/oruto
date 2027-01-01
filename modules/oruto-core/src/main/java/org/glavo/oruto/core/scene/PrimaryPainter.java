package org.glavo.oruto.core.scene;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Paints a widget's primary visual content directly into its base display list
/// without allocating extra {@code ROLE_OVERLAY} or {@code ROLE_OVERLAY_CLIP} wrapper nodes.
@NotNullByDefault
public interface PrimaryPainter {
    /// Records primary visual primitives in widget-local coordinates.
    void paintPrimary(Canvas canvas, Rect localBounds);
}
