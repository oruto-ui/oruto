package org.glavo.oruto.platform.wasm.internal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.AsyncDataTransferItem;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageProperties;
import org.glavo.oruto.spi.storage.StorageSaveOptions;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java {@link StorageCapability} adapting browser File System Access APIs (and `<input type="file">`/Blob
/// fallback) through an injectable {@link Driver}.
@NotNullByDefault
public final class WasmStorageBinding implements StorageCapability, AutoCloseable {
    /// Descriptor of a browser-backed file or folder handle.
    @NotNullByDefault
    public record HandleDescriptor(String id, String name, boolean directory, long sizeBytes,
                                   long lastModifiedEpochMillis) {}

    /// Injectable browser driver isolating {@code @JS} interop from JVM unit tests.
    @NotNullByDefault
    public interface Driver {
        /// Reports whether the browser supports native File System Access pickers.
        boolean supportsFileSystemAccess();

        /// Reports whether the browser supports persisting handles in IndexedDB bookmarks.
        boolean supportsBookmarks();

        /// Opens one or more files (using {@code showOpenFilePicker} or `<input type="file">` fallback).
        void openFiles(String accept, boolean multiple,
                       Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                       Consumer<Throwable> onFailed);

        /// Opens a save destination (using {@code showSaveFilePicker} or Blob download fallback).
        void saveFile(@Nullable String suggestedName, String accept,
                      Consumer<@Nullable HandleDescriptor> onLoaded,
                      Consumer<Throwable> onFailed);

        /// Opens one or more directories using {@code showDirectoryPicker}.
        void pickFolders(Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                         Consumer<Throwable> onFailed);

        /// Reads the full byte content of a file handle (streamed by caller).
        void readFile(String handleId, Consumer<byte[]> onLoaded, Consumer<Throwable> onFailed);

        /// Writes bytes to a file handle (or triggers Blob download fallback).
        void writeFile(String handleId, byte[] bytes, StorageWriteMode mode,
                       Runnable onDone, Consumer<Throwable> onFailed);

        /// Lists direct child handles of a directory handle.
        void listChildren(String folderHandleId,
                          Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                          Consumer<Throwable> onFailed);

        /// Creates a child file handle inside a directory handle.
        void createFile(String folderHandleId, String name,
                        Consumer<@Nullable HandleDescriptor> onLoaded,
                        Consumer<Throwable> onFailed);

        /// Creates a child folder handle inside a directory handle.
        void createFolder(String folderHandleId, String name,
                          Consumer<@Nullable HandleDescriptor> onLoaded,
                          Consumer<Throwable> onFailed);

        /// Looks up a direct child handle by name inside a directory handle.
        void getChild(String folderHandleId, String name,
                      Consumer<@Nullable HandleDescriptor> onLoaded,
                      Consumer<Throwable> onFailed);

        /// Persists a handle as an opaque bookmark token (e.g. IndexedDB key).
        void saveBookmark(String handleId, Consumer<@Nullable String> onLoaded, Consumer<Throwable> onFailed);

        /// Reopens a persisted bookmark token.
        void openBookmark(String token, Consumer<@Nullable HandleDescriptor> onLoaded, Consumer<Throwable> onFailed);

        /// Deletes a persisted bookmark token.
        void releaseBookmark(String token, Runnable onDone);

        /// Releases a live handle reference inside the browser driver.
        default void releaseHandle(String handleId) {}
    }

    /// Underlying browser or mock driver.
    private final Driver driver;
    /// Event-loop thread guard.
    private final Runnable checkThread;
    /// Marks this binding closed.
    private boolean closed;

    /// Creates a browser-backed storage binding using the File System Access API with fallback.
    public static WasmStorageBinding browser(Runnable checkThread) {
        return new WasmStorageBinding(new WasmStorageBrowserDriver(), checkThread);
    }

    /// Creates a binding over {@code driver} without thread checks (suitable for unit tests).
    public WasmStorageBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Creates a binding over {@code driver} with an explicit platform-thread check.
    public WasmStorageBinding(Driver driver, Runnable checkThread) {
        this.driver = Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
    }

    /// Builds a lazy multi-item {@link AsyncDataTransfer} from browser {@code ClipboardItem} MIME arrays
    /// so {@code item.getType(mime)} fires strictly for the requested format.
    public static AsyncDataTransfer buildLazyClipboardTransfer(
            @Unmodifiable List<@Unmodifiable List<String>> itemMimeLists,
            BiFunction<Integer, String, CompletableFuture<byte @Nullable []>> formatFetcher,
            @Nullable Runnable onClose
    ) {
        var items = new ArrayList<AsyncDataTransferItem>(itemMimeLists.size());
        for (int index = 0; index < itemMimeLists.size(); index++) {
            final int itemIndex = index;
            @Unmodifiable Set<String> mimes = Collections.unmodifiableSet(new LinkedHashSet<>(itemMimeLists.get(index)));
            if (mimes.isEmpty()) continue;
            items.add(new AsyncDataTransferItem() {
                @Override
                public @Unmodifiable Set<String> mimeTypes() {
                    return mimes;
                }

                @Override
                public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
                    if (!mimes.contains(mimeType)) {
                        return CompletableFuture.completedFuture(null);
                    }
                    return formatFetcher.apply(itemIndex, mimeType);
                }
            });
        }
        return AsyncDataTransfer.ofItems(items, onClose);
    }

    @Override
    public boolean canOpenFiles() {
        return !closed;
    }

    @Override
    public boolean canSaveFiles() {
        return !closed;
    }

    @Override
    public boolean canPickFolders() {
        return !closed && driver.supportsFileSystemAccess();
    }

    @Override
    public boolean canBookmark() {
        return !closed && driver.supportsBookmarks();
    }

    @Override
    public CompletableFuture<@Unmodifiable List<StorageFile>> openFilesAsync(
            @Nullable WindowSurface owner,
            StorageOpenOptions options
    ) {
        Objects.requireNonNull(options, "options");
        checkThread.run();
        if (closed) return CompletableFuture.completedFuture(List.of());
        var future = new CompletableFuture<@Unmodifiable List<StorageFile>>();
        String accept = acceptFromFilters(options.filters());
        driver.openFiles(accept, options.allowMultiple(), descriptors -> {
            var files = new ArrayList<StorageFile>(descriptors.size());
            for (var desc : descriptors) {
                files.add(new WasmStorageFile(desc));
            }
            future.complete(List.copyOf(files));
        }, future::completeExceptionally);
        return future;
    }

    @Override
    public CompletableFuture<@Nullable StorageFile> saveFileAsync(
            @Nullable WindowSurface owner,
            StorageSaveOptions options
    ) {
        Objects.requireNonNull(options, "options");
        checkThread.run();
        if (closed) return CompletableFuture.completedFuture(null);
        var future = new CompletableFuture<@Nullable StorageFile>();
        String accept = acceptFromFilters(options.filters());
        driver.saveFile(options.suggestedFileName(), accept,
                desc -> future.complete(desc == null ? null : new WasmStorageFile(desc)),
                future::completeExceptionally);
        return future;
    }

    @Override
    public CompletableFuture<@Unmodifiable List<StorageFolder>> pickFoldersAsync(
            @Nullable WindowSurface owner,
            StorageFolderOptions options
    ) {
        Objects.requireNonNull(options, "options");
        checkThread.run();
        if (closed || !driver.supportsFileSystemAccess()) {
            return CompletableFuture.completedFuture(List.of());
        }
        var future = new CompletableFuture<@Unmodifiable List<StorageFolder>>();
        driver.pickFolders(descriptors -> {
            var folders = new ArrayList<StorageFolder>(descriptors.size());
            for (var desc : descriptors) {
                folders.add(new WasmStorageFolder(desc));
            }
            future.complete(List.copyOf(folders));
        }, future::completeExceptionally);
        return future;
    }

    @Override
    public CompletableFuture<@Nullable StorageFolder> wellKnownFolderAsync(WellKnownFolder folder) {
        Objects.requireNonNull(folder, "folder");
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        if (closed || !driver.supportsBookmarks()) {
            return CompletableFuture.completedFuture(null);
        }
        var future = new CompletableFuture<@Nullable StorageItem>();
        driver.openBookmark(bookmarkToken, desc -> {
            if (desc == null) future.complete(null);
            else future.complete(wrap(desc));
        }, future::completeExceptionally);
        return future;
    }

    @Override
    public CompletableFuture<Void> releaseBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        if (closed || !driver.supportsBookmarks()) {
            return CompletableFuture.completedFuture(null);
        }
        var future = new CompletableFuture<Void>();
        driver.releaseBookmark(bookmarkToken, () -> future.complete(null));
        return future;
    }

    @Override
    public void close() {
        closed = true;
    }

    /// Converts extension filters into an HTML `accept` string.
    private static String acceptFromFilters(@Unmodifiable List<org.glavo.oruto.spi.dialog.FileFilter> filters) {
        if (filters.isEmpty()) return "";
        var extensions = new LinkedHashSet<String>();
        for (var filter : filters) {
            for (String ext : filter.extensions()) {
                extensions.add("." + ext);
            }
        }
        return String.join(",", extensions);
    }

    /// Builds the appropriate file or folder handle for {@code descriptor}.
    private StorageItem wrap(HandleDescriptor descriptor) {
        return descriptor.directory() ? new WasmStorageFolder(descriptor) : new WasmStorageFile(descriptor);
    }

    /// Creates a stable {@code wasm-fs://} logical URI for a browser handle.
    private static URI handleURI(HandleDescriptor descriptor) {
        String encoded = descriptor.id().replace("%", "%25").replace(" ", "%20");
        return URI.create("wasm-fs://handle/" + encoded);
    }

    /// Browser-backed {@link StorageFile}.
    @NotNullByDefault
    private final class WasmStorageFile implements StorageFile {
        /// Handle metadata returned by the browser driver.
        private final HandleDescriptor descriptor;

        /// Wraps {@code descriptor}.
        WasmStorageFile(HandleDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        @Override
        public String name() {
            return descriptor.name();
        }

        @Override
        public URI uri() {
            return handleURI(descriptor);
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.empty();
        }

        @Override
        public boolean canBookmark() {
            return driver.supportsBookmarks();
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            if (!driver.supportsBookmarks()) return CompletableFuture.completedFuture(null);
            var future = new CompletableFuture<@Nullable String>();
            driver.saveBookmark(descriptor.id(), future::complete, future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return CompletableFuture.completedFuture(new StorageProperties(
                    descriptor.sizeBytes(), descriptor.lastModifiedEpochMillis(), true, true));
        }

        @Override
        public CompletableFuture<InputStream> openReadAsync() {
            var future = new CompletableFuture<InputStream>();
            driver.readFile(descriptor.id(), bytes -> future.complete(new ByteArrayInputStream(bytes)),
                    future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<OutputStream> openWriteAsync(StorageWriteMode mode) {
            Objects.requireNonNull(mode, "mode");
            var buffer = new ByteArrayOutputStream();
            return CompletableFuture.completedFuture(new OutputStream() {
                /// Guards duplicate flushes on close.
                private boolean streamClosed;

                @Override
                public void write(int b) {
                    buffer.write(b);
                }

                @Override
                public void write(byte[] b, int off, int len) {
                    buffer.write(b, off, len);
                }

                @Override
                public void close() throws IOException {
                    if (streamClosed) return;
                    streamClosed = true;
                    var done = new CompletableFuture<Void>();
                    driver.writeFile(descriptor.id(), buffer.toByteArray(), mode,
                            () -> done.complete(null), done::completeExceptionally);
                    try {
                        done.join();
                    } catch (java.util.concurrent.CompletionException ex) {
                        Throwable cause = ex.getCause();
                        if (cause instanceof IOException io) throw io;
                        throw new IOException(cause == null ? ex : cause);
                    }
                }
            });
        }

        @Override
        public void close() {
            driver.releaseHandle(descriptor.id());
        }
    }

    /// Browser-backed {@link StorageFolder}.
    @NotNullByDefault
    private final class WasmStorageFolder implements StorageFolder {
        /// Handle metadata returned by the browser driver.
        private final HandleDescriptor descriptor;

        /// Wraps {@code descriptor}.
        WasmStorageFolder(HandleDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        @Override
        public String name() {
            return descriptor.name();
        }

        @Override
        public URI uri() {
            return handleURI(descriptor);
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.empty();
        }

        @Override
        public boolean canBookmark() {
            return driver.supportsBookmarks();
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            if (!driver.supportsBookmarks()) return CompletableFuture.completedFuture(null);
            var future = new CompletableFuture<@Nullable String>();
            driver.saveBookmark(descriptor.id(), future::complete, future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return CompletableFuture.completedFuture(new StorageProperties(
                    -1L, descriptor.lastModifiedEpochMillis(), true, true));
        }

        @Override
        public CompletableFuture<@Unmodifiable List<StorageItem>> listChildrenAsync() {
            var future = new CompletableFuture<@Unmodifiable List<StorageItem>>();
            driver.listChildren(descriptor.id(), children -> {
                var items = new ArrayList<StorageItem>(children.size());
                for (var child : children) {
                    items.add(wrap(child));
                }
                future.complete(List.copyOf(items));
            }, future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<@Nullable StorageFile> createFileAsync(String name) {
            Objects.requireNonNull(name, "name");
            var future = new CompletableFuture<@Nullable StorageFile>();
            driver.createFile(descriptor.id(), name,
                    child -> future.complete(child == null ? null : new WasmStorageFile(child)),
                    future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<@Nullable StorageFolder> createFolderAsync(String name) {
            Objects.requireNonNull(name, "name");
            var future = new CompletableFuture<@Nullable StorageFolder>();
            driver.createFolder(descriptor.id(), name,
                    child -> future.complete(child == null ? null : new WasmStorageFolder(child)),
                    future::completeExceptionally);
            return future;
        }

        @Override
        public CompletableFuture<@Nullable StorageItem> getChildAsync(String name) {
            Objects.requireNonNull(name, "name");
            var future = new CompletableFuture<@Nullable StorageItem>();
            driver.getChild(descriptor.id(), name,
                    child -> future.complete(child == null ? null : wrap(child)),
                    future::completeExceptionally);
            return future;
        }

        @Override
        public void close() {
            driver.releaseHandle(descriptor.id());
        }
    }
}
