package org.glavo.oruto.spi.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared local {@link Path}-backed {@link StorageCapability} implementation with streaming I/O,
/// revocable opaque bookmarks, and optional delegation to a native {@link FileDialogCapability}.
@NotNullByDefault
public class LocalStorageCapability implements StorageCapability {
    /// Prefix tagging tokens issued by the default in-process bookmark registry.
    private static final String LOCAL_BOOKMARK_PREFIX = "oruto-local-v1:";

    /// Optional interactive file dialog host used for open/save/folder picking.
    private final @Nullable FileDialogCapability dialogs;
    /// Executor running blocking filesystem operations off the UI thread.
    private final Executor ioExecutor;
    /// Optional platform-specific resolver for {@link WellKnownFolder} directories.
    private final Function<WellKnownFolder, @Nullable Path> wellKnownResolver;
    /// Revocable in-process bookmark table mapping opaque tokens to normalized paths.
    private final ConcurrentHashMap<String, Path> bookmarks = new ConcurrentHashMap<>();

    /// Creates a local storage capability without an interactive picker using virtual threads for I/O.
    public LocalStorageCapability() {
        this(null, Thread::startVirtualThread, LocalStorageCapability::defaultWellKnownPath);
    }

    /// Creates a local storage capability delegating interactive pickers to {@code dialogs}.
    public LocalStorageCapability(@Nullable FileDialogCapability dialogs) {
        this(dialogs, Thread::startVirtualThread, LocalStorageCapability::defaultWellKnownPath);
    }

    /// Creates a local storage capability with custom picker, I/O executor, and well-known folder resolver.
    public LocalStorageCapability(
            @Nullable FileDialogCapability dialogs,
            Executor ioExecutor,
            Function<WellKnownFolder, @Nullable Path> wellKnownResolver
    ) {
        this.dialogs = dialogs;
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.wellKnownResolver = Objects.requireNonNull(wellKnownResolver, "wellKnownResolver");
    }

    /// Wraps a local file {@link Path} as a streaming {@link StorageFile}.
    public StorageFile wrapFile(Path path) {
        return new LocalStorageFile(path.toAbsolutePath().normalize(), null);
    }

    /// Wraps a local directory {@link Path} as a browsable {@link StorageFolder}.
    public StorageFolder wrapFolder(Path path) {
        return new LocalStorageFolder(path.toAbsolutePath().normalize(), null);
    }

    /// Wraps a local file {@link Path} with an optional lease cleanup callback invoked on {@link StorageItem#close()}.
    public StorageFile wrapFile(Path path, @Nullable Runnable onClose) {
        return new LocalStorageFile(path.toAbsolutePath().normalize(), onClose);
    }

    /// Wraps a local directory {@link Path} with an optional lease cleanup callback invoked on {@link StorageItem#close()}.
    public StorageFolder wrapFolder(Path path, @Nullable Runnable onClose) {
        return new LocalStorageFolder(path.toAbsolutePath().normalize(), onClose);
    }

    /// Creates a default standalone {@link StorageFile} over a local {@link Path} without a capability instance.
    public static StorageFile fileOf(Path path) {
        return new LocalStorageCapability().wrapFile(path);
    }

    /// Creates a default standalone {@link StorageFolder} over a local {@link Path} without a capability instance.
    public static StorageFolder folderOf(Path path) {
        return new LocalStorageCapability().wrapFolder(path);
    }

    /// Reports whether an interactive file dialog capability is installed.
    @Override
    public boolean canOpenFiles() {
        return dialogs != null;
    }

    /// Reports whether an interactive save dialog capability is installed.
    @Override
    public boolean canSaveFiles() {
        return dialogs != null;
    }

    /// Reports whether an interactive folder picker capability is installed.
    @Override
    public boolean canPickFolders() {
        return dialogs != null;
    }

    /// Reports that bookmark persistence is supported.
    @Override
    public boolean canBookmark() {
        return true;
    }

    /// Delegates file selection to {@link #dialogs} when available.
    @Override
    public CompletableFuture<@Unmodifiable List<StorageFile>> openFilesAsync(
            @Nullable WindowSurface owner,
            StorageOpenOptions options
    ) {
        Objects.requireNonNull(options, "options");
        if (dialogs == null) return CompletableFuture.completedFuture(List.of());
        FileDialogMode mode = options.allowMultiple() ? FileDialogMode.OPEN_MULTIPLE : FileDialogMode.OPEN_FILE;
        @Nullable Path initial = startPath(options.suggestedStartLocation());
        var request = new FileDialogRequest(mode, options.title(), initial, null, options.filters());
        return dialogs.showFileDialog(owner, request).thenApply(paths -> {
            if (paths.isEmpty()) return List.<StorageFile>of();
            var files = new ArrayList<StorageFile>(paths.size());
            for (Path path : paths) {
                files.add(wrapFile(path));
            }
            return List.copyOf(files);
        });
    }

    /// Delegates save destination selection to {@link #dialogs} when available.
    @Override
    public CompletableFuture<@Nullable StorageFile> saveFileAsync(
            @Nullable WindowSurface owner,
            StorageSaveOptions options
    ) {
        Objects.requireNonNull(options, "options");
        if (dialogs == null) return CompletableFuture.completedFuture(null);
        @Nullable Path initial = startPath(options.suggestedStartLocation());
        @Nullable String suggestedName = options.suggestedFileName();
        if (suggestedName != null && options.defaultExtension() != null && !suggestedName.contains(".")) {
            suggestedName = suggestedName + "." + options.defaultExtension();
        }
        var request = new FileDialogRequest(
                FileDialogMode.SAVE_FILE,
                options.title(),
                initial,
                suggestedName,
                options.filters()
        );
        return dialogs.showFileDialog(owner, request)
                .thenApply(paths -> paths.isEmpty() ? null : wrapFile(paths.getFirst()));
    }

    /// Delegates folder selection to {@link #dialogs} when available.
    @Override
    public CompletableFuture<@Unmodifiable List<StorageFolder>> pickFoldersAsync(
            @Nullable WindowSurface owner,
            StorageFolderOptions options
    ) {
        Objects.requireNonNull(options, "options");
        if (dialogs == null) return CompletableFuture.completedFuture(List.of());
        @Nullable Path initial = startPath(options.suggestedStartLocation());
        var request = new FileDialogRequest(
                FileDialogMode.SELECT_DIRECTORY,
                options.title(),
                initial,
                null,
                List.of()
        );
        return dialogs.showFileDialog(owner, request).thenApply(paths -> {
            if (paths.isEmpty()) return List.<StorageFolder>of();
            var folders = new ArrayList<StorageFolder>(paths.size());
            for (Path path : paths) {
                folders.add(wrapFolder(path));
            }
            return List.copyOf(folders);
        });
    }

    /// Resolves a well-known user directory using the configured resolver.
    @Override
    public CompletableFuture<@Nullable StorageFolder> wellKnownFolderAsync(WellKnownFolder folder) {
        Objects.requireNonNull(folder, "folder");
        return supplyAsync(() -> {
            @Nullable Path path = wellKnownResolver.apply(folder);
            if (path == null) return null;
            Path normalized = path.toAbsolutePath().normalize();
            return Files.isDirectory(normalized) ? wrapFolder(normalized) : null;
        });
    }

    /// Opens a previously saved bookmark token. Subclasses may override for OS-native security-scoped bookmarks.
    @Override
    public CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        return supplyAsync(() -> {
            @Nullable Path path = bookmarks.get(bookmarkToken);
            if (path == null || !Files.exists(path)) return null;
            return Files.isDirectory(path) ? wrapFolder(path) : wrapFile(path);
        });
    }

    /// Revokes a previously saved bookmark token. Subclasses may override for OS-native bookmark release.
    @Override
    public CompletableFuture<Void> releaseBookmarkAsync(String bookmarkToken) {
        Objects.requireNonNull(bookmarkToken, "bookmarkToken");
        bookmarks.remove(bookmarkToken);
        return CompletableFuture.completedFuture(null);
    }

    /// Creates an opaque bookmark token for {@code path}. Subclasses may override for OS-native security scopes.
    protected CompletableFuture<@Nullable String> saveBookmarkForPathAsync(Path path) {
        Objects.requireNonNull(path, "path");
        String token = LOCAL_BOOKMARK_PREFIX + UUID.randomUUID();
        bookmarks.put(token, path.toAbsolutePath().normalize());
        return CompletableFuture.completedFuture(token);
    }

    /// Executes {@code supplier} on {@link #ioExecutor} with exception propagation and cancellation awareness.
    protected <T> CompletableFuture<T> supplyAsync(ThrowingSupplier<T> supplier) {
        var future = new CompletableFuture<T>();
        ioExecutor.execute(() -> {
            if (future.isCancelled()) return;
            try {
                future.complete(supplier.get());
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        });
        return future;
    }

    /// Extracts the local directory path from an optional start folder handle.
    private static @Nullable Path startPath(@Nullable StorageFolder folder) {
        return folder == null ? null : folder.tryGetLocalPath().orElse(null);
    }

    /// Default cross-platform resolution using {@code user.home}.
    public static @Nullable Path defaultWellKnownPath(WellKnownFolder folder) {
        @Nullable String homeProp = System.getProperty("user.home");
        if (homeProp == null || homeProp.isBlank()) return null;
        Path home = Path.of(homeProp).toAbsolutePath().normalize();
        return switch (folder) {
            case HOME -> home;
            case DESKTOP -> home.resolve("Desktop");
            case DOCUMENTS -> home.resolve("Documents");
            case DOWNLOADS -> home.resolve("Downloads");
            case PICTURES -> home.resolve("Pictures");
            case MUSIC -> home.resolve("Music");
            case VIDEOS -> home.resolve("Videos");
        };
    }

    /// Validates a single child name so callers cannot escape the owning folder.
    static boolean isValidChildName(String name) {
        return !name.isBlank()
                && !name.equals(".")
                && !name.equals("..")
                && name.indexOf(0) < 0
                && name.indexOf('/') < 0
                && name.indexOf('\\') < 0;
    }

    /// Returns the display leaf name of {@code path}.
    private static String leafName(Path path) {
        @Nullable Path leaf = path.getFileName();
        return leaf == null ? path.toString() : leaf.toString();
    }

    /// Queries basic POSIX/Win32 properties for {@code path}.
    private static StorageProperties readProperties(Path path) throws IOException {
        boolean dir = Files.isDirectory(path);
        boolean exists = Files.exists(path);
        long size = exists && !dir ? Files.size(path) : -1L;
        long modified = exists ? Files.getLastModifiedTime(path).toMillis() : 0L;
        boolean readable = Files.isReadable(path);
        boolean writable = exists ? Files.isWritable(path)
                : (path.getParent() != null && Files.isWritable(path.getParent()));
        return new StorageProperties(size, modified, readable, writable);
    }

    /// Functional supplier permitted to throw checked exceptions during asynchronous I/O.
    @NotNullByDefault
    @FunctionalInterface
    protected interface ThrowingSupplier<T> {
        /// Computes the result or throws a failure.
        T get() throws Exception;
    }

    /// Local {@link Path}-backed {@link StorageFile}.
    @NotNullByDefault
    private final class LocalStorageFile implements StorageFile {
        /// Normalized local filesystem path.
        private final Path path;
        /// Optional lease cleanup callback executed once on close.
        private final @Nullable Runnable onClose;
        /// Tracks whether {@link #close()} has already executed.
        private volatile boolean closed;

        /// Wraps a normalized local file path.
        LocalStorageFile(Path path, @Nullable Runnable onClose) {
            this.path = path;
            this.onClose = onClose;
        }

        @Override
        public String name() {
            return leafName(path);
        }

        @Override
        public URI uri() {
            return path.toUri();
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.of(path);
        }

        @Override
        public boolean canBookmark() {
            return LocalStorageCapability.this.canBookmark();
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            return saveBookmarkForPathAsync(path);
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return supplyAsync(() -> readProperties(path));
        }

        @Override
        public CompletableFuture<InputStream> openReadAsync() {
            return supplyAsync(() -> Files.newInputStream(path, StandardOpenOption.READ));
        }

        @Override
        public CompletableFuture<OutputStream> openWriteAsync(StorageWriteMode mode) {
            Objects.requireNonNull(mode, "mode");
            return supplyAsync(() -> {
                @Nullable Path parent = path.getParent();
                if (parent != null && !Files.exists(parent)) {
                    Files.createDirectories(parent);
                }
                return switch (mode) {
                    case TRUNCATE -> Files.newOutputStream(path,
                            StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                    case APPEND -> Files.newOutputStream(path,
                            StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
                };
            });
        }

        @Override
        public void close() {
            if (closed) return;
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            if (onClose != null) onClose.run();
        }
    }

    /// Local {@link Path}-backed {@link StorageFolder}.
    @NotNullByDefault
    private final class LocalStorageFolder implements StorageFolder {
        /// Normalized local directory path.
        private final Path path;
        /// Optional lease cleanup callback executed once on close.
        private final @Nullable Runnable onClose;
        /// Tracks whether {@link #close()} has already executed.
        private volatile boolean closed;

        /// Wraps a normalized local directory path.
        LocalStorageFolder(Path path, @Nullable Runnable onClose) {
            this.path = path;
            this.onClose = onClose;
        }

        @Override
        public String name() {
            return leafName(path);
        }

        @Override
        public URI uri() {
            return path.toUri();
        }

        @Override
        public Optional<Path> tryGetLocalPath() {
            return Optional.of(path);
        }

        @Override
        public boolean canBookmark() {
            return LocalStorageCapability.this.canBookmark();
        }

        @Override
        public CompletableFuture<@Nullable String> saveBookmarkAsync() {
            return saveBookmarkForPathAsync(path);
        }

        @Override
        public CompletableFuture<StorageProperties> propertiesAsync() {
            return supplyAsync(() -> readProperties(path));
        }

        @Override
        public CompletableFuture<@Unmodifiable List<StorageItem>> listChildrenAsync() {
            return supplyAsync(() -> {
                var children = new ArrayList<StorageItem>();
                try (var stream = Files.newDirectoryStream(path)) {
                    for (Path child : stream) {
                        Path normalized = child.toAbsolutePath().normalize();
                        children.add(Files.isDirectory(normalized) ? wrapFolder(normalized) : wrapFile(normalized));
                    }
                }
                return List.copyOf(children);
            });
        }

        @Override
        public CompletableFuture<@Nullable StorageFile> createFileAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidChildName(name)) return CompletableFuture.completedFuture(null);
            return supplyAsync(() -> {
                Path target = path.resolve(name).normalize();
                if (Files.isDirectory(target)) return null;
                if (!Files.exists(target)) Files.createFile(target);
                return wrapFile(target);
            });
        }

        @Override
        public CompletableFuture<@Nullable StorageFolder> createFolderAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidChildName(name)) return CompletableFuture.completedFuture(null);
            return supplyAsync(() -> {
                Path target = path.resolve(name).normalize();
                if (Files.isRegularFile(target)) return null;
                if (!Files.exists(target)) Files.createDirectory(target);
                return wrapFolder(target);
            });
        }

        @Override
        public CompletableFuture<@Nullable StorageItem> getChildAsync(String name) {
            Objects.requireNonNull(name, "name");
            if (!isValidChildName(name)) return CompletableFuture.completedFuture(null);
            return supplyAsync(() -> {
                Path target = path.resolve(name).normalize();
                if (!Files.exists(target)) return null;
                return Files.isDirectory(target) ? wrapFolder(target) : wrapFile(target);
            });
        }

        @Override
        public void close() {
            if (closed) return;
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            if (onClose != null) onClose.run();
        }
    }
}
