package org.glavo.oruto.widgets.filechooser;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageProperties;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// {@link FileSystemSource} adapter allowing {@link FileChooserWidget} to browse any {@link StorageFolder},
/// including non-POSIX handles (Android SAF, Wasm File System Access, or in-memory virtual folders) where
/// {@link StorageItem#tryGetLocalPath()} is empty.
@NotNullByDefault
public final class StorageFolderFileSystemSource implements FileSystemSource {
    /// Backing root folder handle.
    private final StorageFolder rootFolder;
    /// Normalized logical root path anchored on the active platform's default filesystem syntax.
    private final Path rootPath;
    /// Optional additional quick-access bookmarks inside the root boundary.
    private final @Unmodifiable List<FilePlace> extraPlaces;
    /// Cache mapping normalized logical paths to their resolved {@link StorageItem} handles.
    private final ConcurrentHashMap<Path, StorageItem> items = new ConcurrentHashMap<>();

    /// Creates a source rooted at {@code rootFolder} with no extra bookmarks.
    public StorageFolderFileSystemSource(StorageFolder rootFolder) {
        this(rootFolder, List.of());
    }

    /// Creates a source rooted at {@code rootFolder} with optional extra quick-access places.
    public StorageFolderFileSystemSource(StorageFolder rootFolder, @Unmodifiable List<FilePlace> extraPlaces) {
        this.rootFolder = Objects.requireNonNull(rootFolder, "rootFolder");
        this.extraPlaces = List.copyOf(Objects.requireNonNull(extraPlaces, "extraPlaces"));
        this.rootPath = computeRootPath(rootFolder);
        items.put(rootPath, rootFolder);
    }

    /// Computes a normalized anchor path that remains invariant under {@code toAbsolutePath().normalize()}.
    private static Path computeRootPath(StorageFolder folder) {
        Optional<Path> local = folder.tryGetLocalPath();
        if (local.isPresent()) {
            return local.get().toAbsolutePath().normalize();
        }
        String sanitized = sanitizeSegment(folder.name());
        return Path.of("/").toAbsolutePath().normalize().resolve(sanitized).normalize();
    }

    /// Replaces characters disallowed in platform path segments while keeping the name readable.
    private static String sanitizeSegment(String name) {
        String cleaned = name.replaceAll("[\\\\/:*?\"<>|\\x00]", "_").strip();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) {
            return "storage-root";
        }
        return cleaned;
    }

    /// Returns the backing root {@link StorageFolder}.
    public StorageFolder rootFolder() {
        return rootFolder;
    }

    /// Returns the normalized logical root {@link Path} corresponding to {@link #rootFolder()}.
    public Path rootPath() {
        return rootPath;
    }

    /// Resolves the {@link StorageItem} handle associated with {@code path}, or empty if unknown or outside root.
    public Optional<StorageItem> resolveItem(Path path) {
        Objects.requireNonNull(path, "path");
        Path normalized = path.toAbsolutePath().normalize();
        if (!isWithinRoot(normalized)) {
            return Optional.empty();
        }
        @Nullable StorageItem cached = items.get(normalized);
        if (cached != null) {
            return Optional.of(cached);
        }
        @Nullable StorageItem walked = walkFromRoot(normalized);
        return Optional.ofNullable(walked);
    }

    @Override
    public @Unmodifiable List<FilePlace> places() {
        var result = new ArrayList<FilePlace>();
        var seen = new LinkedHashSet<Path>();
        String label = rootFolder.name().isBlank() ? "Storage" : rootFolder.name();
        result.add(new FilePlace("root", label, rootPath, FilePlaceKind.ROOT));
        seen.add(rootPath);
        for (var place : extraPlaces) {
            Path normalized = place.path().toAbsolutePath().normalize();
            if (isWithinRoot(normalized) && seen.add(normalized)) {
                result.add(new FilePlace(place.id(), place.label(), normalized, place.kind()));
            }
        }
        return List.copyOf(result);
    }

    @Override
    public Path defaultDirectory() {
        return rootPath;
    }

    @Override
    public boolean isWithinRoot(Path path) {
        Objects.requireNonNull(path, "path");
        return path.toAbsolutePath().normalize().startsWith(rootPath);
    }

    @Override
    public @Unmodifiable List<FileEntry> listDirectory(Path directory, CancellationToken cancellation)
            throws IOException {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        Path normalized = directory.toAbsolutePath().normalize();
        if (!isWithinRoot(normalized)) {
            throw new AccessDeniedException(normalized.toString(), null, "Directory is outside storage root");
        }
        cancellation.throwIfCancelled();
        @Nullable StorageItem resolved = resolveItem(normalized).orElse(null);
        if (!(resolved instanceof StorageFolder folder)) {
            throw new IOException("Not a storage folder: " + normalized);
        }
        @Unmodifiable List<StorageItem> children = awaitIO(folder.listChildrenAsync());
        var entries = new ArrayList<FileEntry>(children.size());
        int count = 0;
        for (StorageItem child : children) {
            if ((count++ & 31) == 0) {
                cancellation.throwIfCancelled();
            }
            Path childPath = normalized.resolve(child.name()).normalize();
            items.put(childPath, child);
            boolean dir = child instanceof StorageFolder;
            long size = -1L;
            @Nullable Instant modified = null;
            boolean readable = true;
            try {
                StorageProperties props = awaitIO(child.propertiesAsync());
                size = dir ? -1L : props.sizeBytes();
                modified = props.lastModifiedEpochMillis() > 0L
                        ? Instant.ofEpochMilli(props.lastModifiedEpochMillis())
                        : null;
                readable = props.readable();
            } catch (IOException ignored) {
                // Keep entry visible with fallback metadata when a single child query fails.
            }
            String name = child.name();
            entries.add(new FileEntry(
                    childPath,
                    name,
                    dir,
                    name.startsWith("."),
                    false,
                    readable,
                    size,
                    modified,
                    FileEntry.extractExtension(name, dir)
            ));
        }
        return List.copyOf(entries);
    }

    @Override
    public boolean exists(Path path) {
        return resolveItem(path).isPresent();
    }

    @Override
    public boolean isDirectory(Path path) {
        return resolveItem(path).filter(StorageFolder.class::isInstance).isPresent();
    }

    @Override
    public Path createDirectory(Path parent, String name) throws IOException {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(name, "name");
        if (!LocalFileSystemSource.isValidDirectoryName(name)) {
            throw new IllegalArgumentException("Invalid directory name: " + name);
        }
        Path normalizedParent = parent.toAbsolutePath().normalize();
        if (!isWithinRoot(normalizedParent)) {
            throw new AccessDeniedException(normalizedParent.toString(), null, "Parent is outside storage root");
        }
        @Nullable StorageItem resolved = resolveItem(normalizedParent).orElse(null);
        if (!(resolved instanceof StorageFolder folder)) {
            throw new IOException("Parent is not a storage folder: " + normalizedParent);
        }
        @Nullable StorageFolder created = awaitIO(folder.createFolderAsync(name));
        if (created == null) {
            throw new IOException("Could not create folder '" + name + "' inside " + normalizedParent);
        }
        Path target = normalizedParent.resolve(created.name()).normalize();
        items.put(target, created);
        return target;
    }

    @Override
    public @Nullable Path parentOf(Path path) {
        Objects.requireNonNull(path, "path");
        Path normalized = path.toAbsolutePath().normalize();
        if (normalized.equals(rootPath) || !isWithinRoot(normalized)) {
            return null;
        }
        @Nullable Path parent = normalized.getParent();
        if (parent == null || !isWithinRoot(parent)) {
            return null;
        }
        return parent;
    }

    @Override
    public @Nullable Path resolveInput(Path currentDirectory, String rawInput) {
        Objects.requireNonNull(currentDirectory, "currentDirectory");
        Objects.requireNonNull(rawInput, "rawInput");
        String trimmed = rawInput.strip();
        if (trimmed.isEmpty() || trimmed.indexOf(0) >= 0) {
            return null;
        }
        try {
            Path resolved = currentDirectory.toAbsolutePath().normalize().resolve(Path.of(trimmed)).normalize();
            return isWithinRoot(resolved) ? resolved : null;
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    /// Walks child segments relative to {@link #rootPath} to populate {@link #items} lazily.
    private @Nullable StorageItem walkFromRoot(Path target) {
        Path relative = rootPath.relativize(target);
        StorageItem current = rootFolder;
        Path cursor = rootPath;
        for (int i = 0; i < relative.getNameCount(); i++) {
            String segment = relative.getName(i).toString();
            if (segment.isEmpty() || segment.equals(".")) continue;
            if (!(current instanceof StorageFolder folder)) {
                return null;
            }
            @Nullable StorageItem child;
            try {
                child = awaitIO(folder.getChildAsync(segment));
            } catch (IOException ignored) {
                return null;
            }
            if (child == null) {
                return null;
            }
            cursor = cursor.resolve(segment).normalize();
            items.put(cursor, child);
            current = child;
        }
        return current;
    }

    /// Waits for an async storage operation, unwrapping {@link IOException} cleanly.
    private static <T> T awaitIO(java.util.concurrent.CompletableFuture<T> future) throws IOException {
        try {
            return future.join();
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IOException(cause == null ? ex : cause);
        }
    }

    /// Convenience helper returning the {@link StorageFile} for {@code path}, when it resolves to a file.
    public Optional<StorageFile> resolveFile(Path path) {
        return resolveItem(path)
                .filter(StorageFile.class::isInstance)
                .map(StorageFile.class::cast);
    }
}
