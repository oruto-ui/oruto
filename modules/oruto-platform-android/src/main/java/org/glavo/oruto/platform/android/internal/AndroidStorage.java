package org.glavo.oruto.platform.android.internal;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageSaveOptions;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Adapts {@link AndroidHostBridge} SAF storage operations to {@link StorageCapability}.
@NotNullByDefault
public final class AndroidStorage implements StorageCapability {
    /// Outgoing Activity bridge executing SAF intents and URI stream opens.
    private final AndroidHostBridge bridge;

    /// Creates a storage adapter backed by {@code bridge}.
    public AndroidStorage(AndroidHostBridge bridge) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
    }

    @Override
    public boolean canOpenFiles() {
        return true;
    }

    @Override
    public boolean canSaveFiles() {
        return true;
    }

    @Override
    public boolean canPickFolders() {
        return true;
    }

    @Override
    public boolean canBookmark() {
        return bridge.supportsStorageBookmarks();
    }

    @Override
    public CompletableFuture<@Unmodifiable List<StorageFile>> openFilesAsync(
            @Nullable WindowSurface owner,
            StorageOpenOptions options
    ) {
        return bridge.openStorageFiles(Objects.requireNonNull(options, "options"));
    }

    @Override
    public CompletableFuture<@Nullable StorageFile> saveFileAsync(
            @Nullable WindowSurface owner,
            StorageSaveOptions options
    ) {
        return bridge.saveStorageFile(Objects.requireNonNull(options, "options"));
    }

    @Override
    public CompletableFuture<@Unmodifiable List<StorageFolder>> pickFoldersAsync(
            @Nullable WindowSurface owner,
            StorageFolderOptions options
    ) {
        return bridge.pickStorageFolder(Objects.requireNonNull(options, "options"));
    }

    @Override
    public CompletableFuture<@Nullable StorageFolder> wellKnownFolderAsync(WellKnownFolder folder) {
        Objects.requireNonNull(folder, "folder");
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken) {
        return bridge.openStorageBookmark(Objects.requireNonNull(bookmarkToken, "bookmarkToken"));
    }

    @Override
    public CompletableFuture<Void> releaseBookmarkAsync(String bookmarkToken) {
        return bridge.releaseStorageBookmark(Objects.requireNonNull(bookmarkToken, "bookmarkToken"));
    }
}
