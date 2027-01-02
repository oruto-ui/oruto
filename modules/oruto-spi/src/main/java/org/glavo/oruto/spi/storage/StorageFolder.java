package org.glavo.oruto.spi.storage;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Browsable handle to a directory or container holding child {@link StorageItem} entries.
@NotNullByDefault
public non-sealed interface StorageFolder extends StorageItem {
    /// Lists direct child files and subfolders asynchronously.
    CompletableFuture<@Unmodifiable List<StorageItem>> listChildrenAsync();

    /// Creates (or resolves when already a file) a child file named {@code name}, returning {@code null}
    /// if creation is disallowed or a folder with that name already exists.
    CompletableFuture<@Nullable StorageFile> createFileAsync(String name);

    /// Creates (or resolves when already a folder) a child folder named {@code name}, returning {@code null}
    /// if creation is disallowed or a file with that name already exists.
    CompletableFuture<@Nullable StorageFolder> createFolderAsync(String name);

    /// Looks up a direct child named {@code name}, completing with {@code null} when absent.
    CompletableFuture<@Nullable StorageItem> getChildAsync(String name);
}
