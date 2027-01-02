package org.glavo.oruto.spi.storage;

import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Handle to a platform-managed file or folder that may or may not map to a local filesystem path.
///
/// Closing a handle releases any associated security-scoped resource or native lease without deleting
/// the underlying storage entry.
@NotNullByDefault
public sealed interface StorageItem extends AutoCloseable permits StorageFile, StorageFolder {
    /// Returns the item's display leaf name.
    String name();

    /// Returns a stable logical or platform URI (such as {@code file://}, {@code content://},
    /// {@code wasm-fs://}, or {@code mem://}).
    URI uri();

    /// Returns a direct local filesystem path when backed by POSIX/Win32 storage, or empty on
    /// sandboxed SAF, Wasm, or virtual hosts.
    Optional<Path> tryGetLocalPath();

    /// Reports whether {@link #saveBookmarkAsync()} can produce a persistent token for this item.
    boolean canBookmark();

    /// Saves an opaque persistence token that can later be passed to
    /// {@link StorageCapability#openBookmarkAsync(String)}, completing with {@code null} if bookmarks
    /// are unsupported by this item or host.
    CompletableFuture<@Nullable String> saveBookmarkAsync();

    /// Queries item size, modification timestamp, and access flags asynchronously.
    CompletableFuture<StorageProperties> propertiesAsync();

    /// Releases any native or security-scoped access lease held by this handle.
    @Override
    default void close() {}
}
