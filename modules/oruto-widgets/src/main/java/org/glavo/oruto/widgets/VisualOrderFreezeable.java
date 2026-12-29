package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Implemented by virtualized data views whose row/visual ordering can be temporarily frozen while a
/// context menu or inline edit is open.
@FunctionalInterface
@NotNullByDefault
public interface VisualOrderFreezeable {
    /// Freezes the current visual order until the returned handle is closed.
    VisualOrderLock freezeVisualOrder();

    /// Idempotent lock handle released without checked exceptions.
    @FunctionalInterface
    @NotNullByDefault
    interface VisualOrderLock extends AutoCloseable {
        /// Releases the visual order freeze.
        @Override
        void close();
    }
}
