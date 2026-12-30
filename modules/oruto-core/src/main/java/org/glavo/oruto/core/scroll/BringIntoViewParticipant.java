package org.glavo.oruto.core.scroll;

import org.jetbrains.annotations.NotNullByDefault;

/// Core container hook invoked during bubbling {@link BringIntoViewEvent} traversal.
@NotNullByDefault
public interface BringIntoViewParticipant {
    /// Handles a bubbling reveal request whose {@link BringIntoViewEvent#targetRect()} is expressed
    /// in this container's viewport-local coordinates.
    void handleBringIntoView(BringIntoViewEvent event);
}
