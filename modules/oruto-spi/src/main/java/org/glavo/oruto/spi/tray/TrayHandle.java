package org.glavo.oruto.spi.tray;

import org.jetbrains.annotations.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/// Platform-thread ownership of one tray entry.
@NotNullByDefault
@SuppressWarnings("exports")
public interface TrayHandle extends AutoCloseable {
    /// Wait for asynchronous watcher acceptance before hiding the last window.
    default CompletableFuture<Boolean> ready() { return CompletableFuture.completedFuture(true); }
    /// Updates the hover description.
    void setTooltip(String tooltip);
    /// Replaces the displayed icon.
    void setIcon(TrayIconImage icon);
    /// Replaces all menu entries.
    void setMenu(@Unmodifiable List<TrayMenuItem> items);
    /// Removes the icon, idempotently.
    @Override void close();
}
