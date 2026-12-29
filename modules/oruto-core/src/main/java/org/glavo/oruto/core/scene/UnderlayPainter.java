package org.glavo.oruto.core.scene;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Paints non-interactive decoration behind a widget and its children.
@NotNullByDefault
public interface UnderlayPainter {
    /// Records in widget-local coordinates, allowing outer shadows beyond the supplied bounds.
    void paintUnderlay(Canvas canvas, Rect localBounds);
}
