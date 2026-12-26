package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives drag events on the platform thread.
@NotNullByDefault
@FunctionalInterface
public interface DropTargetHandler {
    /// Returns the effect accepted at this position.
    DropEffect onDropEvent(HostDropEvent event);
}
