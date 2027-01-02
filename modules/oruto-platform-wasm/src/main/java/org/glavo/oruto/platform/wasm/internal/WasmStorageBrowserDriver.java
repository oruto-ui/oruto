package org.glavo.oruto.platform.wasm.internal;

import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding.HandleDescriptor;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Browser {@code @JS} driver for {@link WasmStorageBinding} probing File System Access / IndexedDB
/// availability and providing Blob download fallback via {@link WasmResources#download}.
/// Full interactive `showOpenFilePicker` / `showSaveFilePicker` / `showDirectoryPicker` handle tables
/// require browser runtime integration; unsupported calls resolve cleanly as empty/cancelled.
@NotNullByDefault
public final class WasmStorageBrowserDriver implements WasmStorageBinding.Driver {
    /// Creates a browser-backed storage driver.
    WasmStorageBrowserDriver() {}

    @Override
    public boolean supportsFileSystemAccess() {
        return hasFileSystemAccess();
    }

    @Override
    public boolean supportsBookmarks() {
        return hasFileSystemAccess() && hasIndexedDB();
    }

    @Override
    public void openFiles(String accept, boolean multiple,
                          Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                          Consumer<Throwable> onFailed) {
        if (!hasFileSystemAccess()) {
            onLoaded.accept(List.of());
            return;
        }
        onLoaded.accept(List.of());
    }

    @Override
    public void saveFile(@Nullable String suggestedName, String accept,
                         Consumer<@Nullable HandleDescriptor> onLoaded,
                         Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void pickFolders(Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                            Consumer<Throwable> onFailed) {
        onLoaded.accept(List.of());
    }

    @Override
    public void readFile(String handleId, Consumer<byte[]> onLoaded, Consumer<Throwable> onFailed) {
        onFailed.accept(new UnsupportedOperationException("No active browser file handle: " + handleId));
    }

    @Override
    public void writeFile(String handleId, byte[] bytes, StorageWriteMode mode,
                          Runnable onDone, Consumer<Throwable> onFailed) {
        if (handleId.startsWith("download:")) {
            WasmResources.download(handleId.substring("download:".length()), "application/octet-stream", bytes);
            onDone.run();
            return;
        }
        onFailed.accept(new UnsupportedOperationException("No active browser file handle: " + handleId));
    }

    @Override
    public void listChildren(String folderHandleId,
                             Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                             Consumer<Throwable> onFailed) {
        onLoaded.accept(List.of());
    }

    @Override
    public void createFile(String folderHandleId, String name,
                           Consumer<@Nullable HandleDescriptor> onLoaded,
                           Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void createFolder(String folderHandleId, String name,
                             Consumer<@Nullable HandleDescriptor> onLoaded,
                             Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void getChild(String folderHandleId, String name,
                         Consumer<@Nullable HandleDescriptor> onLoaded,
                         Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void saveBookmark(String handleId, Consumer<@Nullable String> onLoaded, Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void openBookmark(String token, Consumer<@Nullable HandleDescriptor> onLoaded, Consumer<Throwable> onFailed) {
        onLoaded.accept(null);
    }

    @Override
    public void releaseBookmark(String token, Runnable onDone) {
        onDone.run();
    }

    /// Detects native browser File System Access API support.
    @JS(value = """
            return typeof window !== 'undefined'
                && typeof window.showOpenFilePicker === 'function'
                && typeof window.showSaveFilePicker === 'function'
                && typeof window.showDirectoryPicker === 'function';
            """)
    private static native boolean hasFileSystemAccess();

    /// Detects browser IndexedDB support for persisting file/folder handle bookmarks.
    @JS(value = "return typeof indexedDB !== 'undefined';")
    private static native boolean hasIndexedDB();
}
