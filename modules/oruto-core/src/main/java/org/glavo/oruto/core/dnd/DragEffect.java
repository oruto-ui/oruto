package org.glavo.oruto.core.dnd;

import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;

/// Transfer operation negotiated between a drag source and the active drop target.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DragEffect {
    /// Drop is not accepted at the current position.
    NONE,
    /// Move the dragged item to the target.
    MOVE,
    /// Duplicate the dragged item into the target.
    COPY,
    /// Create a reference or link at the target.
    LINK;

    /// Maps this effect to the closest portable surface cursor shape.
    public CursorShape toCursorShape() {
        return switch (this) {
            case NONE -> CursorShape.NOT_ALLOWED;
            case MOVE, COPY -> CursorShape.GRABBING;
            case LINK -> CursorShape.POINTER;
        };
    }
}
