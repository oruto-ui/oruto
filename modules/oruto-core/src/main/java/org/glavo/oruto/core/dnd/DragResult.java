package org.glavo.oruto.core.dnd;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Final outcome delivered to {@link DragSourceHandler#onDragEnd} when a drag finishes.
@SuppressWarnings("exports")
@NotNullByDefault
public record DragResult(boolean accepted, DragEffect effect) {
    /// Drag was aborted via Escape, pointer cancellation, window deactivation, or source unmount.
    public static final DragResult CANCELLED = new DragResult(false, DragEffect.NONE);
    /// Drag completed over empty space or a target that declined the drop.
    public static final DragResult REJECTED = new DragResult(false, DragEffect.NONE);

    /// Validates non-null effect.
    public DragResult {
        Objects.requireNonNull(effect, "effect");
    }
}
