package org.glavo.oruto.spi.storage;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Unified host capability for picking, browsing, streaming, and bookmarking files and folders
/// across local, sandboxed, SAF, and browser File System Access hosts.
@NotNullByDefault
public interface StorageCapability {
    /// Reports whether {@link #openFilesAsync} is supported by this host.
    boolean canOpenFiles();

    /// Reports whether {@link #saveFileAsync} is supported by this host.
    boolean canSaveFiles();

    /// Reports whether {@link #pickFoldersAsync} is supported by this host.
    boolean canPickFolders();

    /// Reports whether opaque persistent bookmarks are supported by this host.
    boolean canBookmark();

    /// Prompts the user to pick one or more files, completing with an empty list on cancellation.
    CompletableFuture<@Unmodifiable List<StorageFile>> openFilesAsync(@Nullable WindowSurface owner,
                                                                      StorageOpenOptions options);

    /// Prompts the user to pick a save destination, completing with {@code null} on cancellation.
    CompletableFuture<@Nullable StorageFile> saveFileAsync(@Nullable WindowSurface owner,
                                                           StorageSaveOptions options);

    /// Prompts the user to pick one or more folders, completing with an empty list on cancellation.
    CompletableFuture<@Unmodifiable List<StorageFolder>> pickFoldersAsync(@Nullable WindowSurface owner,
                                                                          StorageFolderOptions options);

    /// Resolves a well-known user directory, completing with {@code null} when unavailable.
    CompletableFuture<@Nullable StorageFolder> wellKnownFolderAsync(WellKnownFolder folder);

    /// Reopens a previously saved bookmark token, completing with {@code null} if invalid, revoked, or unavailable.
    CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken);

    /// Releases a previously persisted bookmark token. Unknown or already-released tokens are ignored.
    CompletableFuture<Void> releaseBookmarkAsync(String bookmarkToken);
}
