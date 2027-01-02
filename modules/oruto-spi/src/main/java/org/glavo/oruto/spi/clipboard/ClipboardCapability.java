package org.glavo.oruto.spi.clipboard;

import org.jetbrains.annotations.Nullable;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;

/// Optional platform clipboard service.
@NotNullByDefault
public interface ClipboardCapability {
    /// Publishes a snapshot on the platform thread, replacing previous contents.
    void write(DataTransfer data);

    /// Reads available formats without blocking the caller.
    CompletableFuture<DataTransfer> readAsync();

    /// Reads clipboard items asynchronously so callers can inspect advertised MIME types before
    /// fetching individual formats on demand. Defaults to wrapping {@link #readAsync()}.
    default CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        return readAsync().thenApply(AsyncDataTransfer::fromSnapshot);
    }

    /// Checks availability without requesting any delayed data.
    boolean hasFormat(String mimeType);

    /// Observes clipboard changes on the platform thread. Null detaches the native listener.
    default void setChangeListener(@Nullable Runnable listener) {}
}
