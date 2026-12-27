package org.glavo.oruto.core.dnd;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.PointerEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lifecycle callbacks attached to a widget that can initiate an in-app drag operation.
@SuppressWarnings("exports")
@NotNullByDefault
public interface DragSourceHandler {
    /// Invoked when the source reaches its activation threshold or hold deadline.
    /// Returning {@code null} aborts drag initiation cleanly.
    @Nullable DragStartRequest onDragStart(Widget source, PointerEvent startEvent);

    /// Invoked once when an active drag finishes, whether accepted, rejected, or cancelled.
    default void onDragEnd(Widget source, DragResult result) {}
}
