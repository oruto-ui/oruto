package org.glavo.oruto.spi.clipboard;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.storage.StorageItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// One lazily readable item inside an {@link AsyncDataTransfer}.
///
/// Querying {@link #mimeTypes()} or {@link #hasMime(String)} must never trigger source rendering or I/O.
@NotNullByDefault
public interface AsyncDataTransferItem {
    /// Returns the MIME types advertised by this item without materializing any payload.
    @Unmodifiable Set<String> mimeTypes();

    /// Tests whether this item advertises {@code mimeType} without triggering payload reads.
    default boolean hasMime(String mimeType) {
        return mimeTypes().contains(mimeType);
    }

    /// Reads raw bytes for {@code mimeType} asynchronously.
    /// Completes with {@code null} when the format is unavailable or the backing offer is stale.
    CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType);

    /// Reads UTF-8 plain text asynchronously, completing with {@code null} if unavailable.
    default CompletableFuture<@Nullable String> readTextAsync() {
        return readUTF8Async(DataTransfer.TEXT_PLAIN);
    }

    /// Reads an HTML fragment decoded as UTF-8 asynchronously, completing with {@code null} if unavailable.
    default CompletableFuture<@Nullable String> readHTMLAsync() {
        return readUTF8Async(DataTransfer.TEXT_HTML);
    }

    /// Opens a streaming view over {@code mimeType} asynchronously.
    /// The default implementation wraps {@link #readBytesAsync(String)} in a {@link ByteArrayInputStream};
    /// native backends may override this to stream directly from OS pipes or file handles.
    default CompletableFuture<@Nullable InputStream> openStreamAsync(String mimeType) {
        return readBytesAsync(mimeType).thenApply(bytes -> bytes == null ? null : new ByteArrayInputStream(bytes));
    }

    /// Optionally exposes this item as a {@link StorageItem} handle without copying file contents into memory.
    default CompletableFuture<@Nullable StorageItem> tryAsStorageItemAsync() {
        return CompletableFuture.completedFuture(null);
    }

    /// Reads {@code mimeType} bytes and decodes them as UTF-8 when present.
    private CompletableFuture<@Nullable String> readUTF8Async(String mimeType) {
        if (!hasMime(mimeType)) {
            return CompletableFuture.completedFuture(null);
        }
        return readBytesAsync(mimeType)
                .thenApply(bytes -> bytes == null ? null : new String(bytes, StandardCharsets.UTF_8));
    }
}
