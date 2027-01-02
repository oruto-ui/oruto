package org.glavo.oruto.spi.storage;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;

/// Streamable handle to a file resource.
@NotNullByDefault
public non-sealed interface StorageFile extends StorageItem {
    /// Opens a streaming input view starting at byte offset zero. Callers own closing the returned stream.
    CompletableFuture<InputStream> openReadAsync();

    /// Opens a streaming output view according to {@code mode}. Callers own closing the returned stream.
    CompletableFuture<OutputStream> openWriteAsync(StorageWriteMode mode);
}
