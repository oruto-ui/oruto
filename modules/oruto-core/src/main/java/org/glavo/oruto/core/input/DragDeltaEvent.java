package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Incremental and cumulative pointer drag displacement emitted by {@code WidgetDirectives.dragDelta} and {@code Thumb}.
@NotNullByDefault
public record DragDeltaEvent(
        float deltaX,
        float deltaY,
        float totalDeltaX,
        float totalDeltaY,
        int pointerId,
        boolean cancelled
) {
    /// Rejects non-finite coordinate deltas.
    public DragDeltaEvent {
        if (!Float.isFinite(deltaX) || !Float.isFinite(deltaY)
                || !Float.isFinite(totalDeltaX) || !Float.isFinite(totalDeltaY)) {
            throw new IllegalArgumentException("Drag deltas must be finite");
        }
    }
}
