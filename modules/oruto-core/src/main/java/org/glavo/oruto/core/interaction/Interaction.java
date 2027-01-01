package org.glavo.oruto.core.interaction;

import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Sealed hierarchy of discrete UI interaction lifecycle events emitted synchronously on the UI writer thread.
@NotNullByDefault
public sealed interface Interaction
        permits PressInteraction, HoverInteraction, FocusInteraction, DragInteraction {
    /// Returns the targeted sub-part for multi-part controls, or {@code null} for the whole widget.
    default @Nullable PartId partId() {
        return null;
    }
}
