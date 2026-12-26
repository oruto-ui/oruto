package org.glavo.oruto.core.dnd;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Drop receiver callbacks attached to a widget participating in in-app drag and drop.
@SuppressWarnings("exports")
@NotNullByDefault
public interface WidgetDropHandler {
    /// Fast compatibility check performed during the ancestor walk above the hit point.
    /// Returning {@code false} lets an enclosing drop target claim the drag payload.
    boolean canAccept(DragPayload payload);

    /// Invoked when a compatible drag first enters this target.
    default DragEffect onDragEnter(DragEvent event) {
        return onDragOver(event);
    }

    /// Invoked as the pointer moves over this target. Return {@link DragEffect#NONE} to decline at this position.
    DragEffect onDragOver(DragEvent event);

    /// Invoked when the drag leaves this target, transfers to another target, or is cancelled.
    default void onDragLeave(DragPayload payload, Widget source) {}

    /// Executes the drop mutation and returns the applied effect ({@link DragEffect#NONE} rejects the drop).
    DragEffect onDrop(DragEvent event);
}
