package org.glavo.oruto.canvas;

import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable viewport context passed to each visible {@link CanvasItem} during rendering.
@NotNullByDefault
public record CanvasPaintContext(
        float zoom,
        float levelOfDetail,
        Rect visibleSceneRect,
        boolean selected,
        boolean hovered) {}
