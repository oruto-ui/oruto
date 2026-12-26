package org.glavo.oruto.core.scene;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Paints non-interactive decoration above a widget's children.
@NotNullByDefault
@SuppressWarnings("exports")
public interface OverlayPainter {
    /// Records in widget-local coordinates, clipped to the supplied bounds.
    void paintOverlay(Canvas canvas, Rect localBounds);
}
