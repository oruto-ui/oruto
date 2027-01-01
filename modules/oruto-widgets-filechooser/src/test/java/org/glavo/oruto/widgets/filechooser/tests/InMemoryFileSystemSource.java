package org.glavo.oruto.widgets.filechooser.tests;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.glavo.oruto.widgets.filechooser.FilePlace;
import org.glavo.oruto.widgets.filechooser.FilePlaceKind;
import org.glavo.oruto.widgets.filechooser.FileSystemSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Disk-free in-memory {@link FileSystemSource} supporting injectable errors and blocking list hooks for tests.
@NotNullByDefault
final class InMemoryFileSystemSource implements FileSystemSource {
    /// Stored metadata record for a virtual file or directory.
    @NotNullByDefault
    private record Node(boolean directory, boolean hidden, long sizeBytes, Instant modified) {}

    /// Virtual root path.
    private final Path root;
    /// Quick-access places returned by {@link #places()}.
    private final @Unmodifiable List<FilePlace> places;
    /// Thread-safe map of normalized paths to virtual nodes.
    private final Map<Path, Node> nodes = new ConcurrentHashMap<>();
    /// Directories configured to throw {@link AccessDeniedException} on listing.
    private final Set<Path> deniedDirectories = ConcurrentHashMap.newKeySet();
    /// Optional hook executed during {@link #listDirectory(Path, CancellationToken)} before returning entries.
    private volatile @Nullable BiConsumer<Path, CancellationToken> listHook;
    /// Recorded list invocations for cancellation assertions.
    final CopyOnWriteArrayList<Path> listCalls = new CopyOnWriteArrayList<>();

    /// Creates an in-memory filesystem rooted at {@code root}.
    InMemoryFileSystemSource(Path root) {
        this.root = root.toAbsolutePath().normalize();
        this.places = List.of(new FilePlace("root", "Root", this.root, FilePlaceKind.ROOT));
        this.nodes.put(this.root, new Node(true, false, 0L, Instant.parse("2026-01-01T00:00:00Z")));
    }

    /// Creates a directory and all missing virtual ancestors.
    InMemoryFileSystemSource mkdirs(Path dir) {
        Path norm = dir.toAbsolutePath().normalize();
        @Nullable Path cursor = norm;
        while (cursor != null && cursor.startsWith(root)) {
            nodes.putIfAbsent(cursor, new Node(true, isDotHidden(cursor), 0L, Instant.parse("2026-01-02T10:00:00Z")));
            if (cursor.equals(root)) break;
            cursor = cursor.getParent();
        }
        return this;
    }

    /// Adds or replaces a virtual file entry with explicit size and timestamp.
    InMemoryFileSystemSource putFile(Path file, long sizeBytes, Instant modified) {
        Path norm = file.toAbsolutePath().normalize();
        mkdirs(Objects.requireNonNull(norm.getParent()));
        nodes.put(norm, new Node(false, isDotHidden(norm), sizeBytes, modified));
        return this;
    }

    /// Adds a virtual file using a default timestamp.
    InMemoryFileSystemSource putFile(Path file, long sizeBytes) {
        return putFile(file, sizeBytes, Instant.parse("2026-02-01T12:30:00Z"));
    }

    /// Configures {@code directory} to throw {@link AccessDeniedException} when listed.
    InMemoryFileSystemSource deny(Path directory) {
        deniedDirectories.add(directory.toAbsolutePath().normalize());
        return this;
    }

    /// Installs an optional hook invoked on the background worker thread during directory listing.
    void setListHook(@Nullable BiConsumer<Path, CancellationToken> hook) {
        this.listHook = hook;
    }

    /// Checks whether the leaf name starts with a dot.
    private static boolean isDotHidden(Path path) {
        @Nullable Path leaf = path.getFileName();
        return leaf != null && leaf.toString().startsWith(".");
    }

    @Override
    public @Unmodifiable List<FilePlace> places() {
        return places;
    }

    @Override
    public Path defaultDirectory() {
        return root;
    }

    @Override
    public boolean isWithinRoot(Path path) {
        return path.toAbsolutePath().normalize().startsWith(root);
    }

    @Override
    public @Unmodifiable List<FileEntry> listDirectory(Path directory, CancellationToken cancellation) throws IOException {
        Path norm = directory.toAbsolutePath().normalize();
        listCalls.add(norm);
        if (!isWithinRoot(norm) || deniedDirectories.contains(norm)) {
            throw new AccessDeniedException(norm.toString(), null, "Access denied");
        }
        @Nullable var hook = this.listHook;
        if (hook != null) {
            hook.accept(norm, cancellation);
        }
        cancellation.throwIfCancelled();
        @Nullable Node dirNode = nodes.get(norm);
        if (dirNode == null || !dirNode.directory()) {
            throw new NoSuchFileException(norm.toString());
        }
        var children = new LinkedHashMap<Path, FileEntry>();
        for (var entry : nodes.entrySet()) {
            Path p = entry.getKey();
            if (norm.equals(p.getParent())) {
                Node n = entry.getValue();
                @Nullable Path leaf = p.getFileName();
                String name = leaf == null ? p.toString() : leaf.toString();
                children.put(p, new FileEntry(p, name, n.directory(), n.hidden(), false, true,
                        n.directory() ? -1L : n.sizeBytes(), n.modified(),
                        FileEntry.extractExtension(name, n.directory())));
            }
        }
        return List.copyOf(new ArrayList<>(children.values()));
    }

    @Override
    public boolean exists(Path path) {
        return nodes.containsKey(path.toAbsolutePath().normalize());
    }

    @Override
    public boolean isDirectory(Path path) {
        @Nullable Node node = nodes.get(path.toAbsolutePath().normalize());
        return node != null && node.directory();
    }

    @Override
    public Path createDirectory(Path parent, String name) throws IOException {
        Path normParent = parent.toAbsolutePath().normalize();
        if (!isWithinRoot(normParent)) {
            throw new AccessDeniedException(normParent.toString());
        }
        if (name.isBlank() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid directory name: " + name);
        }
        Path target = normParent.resolve(name).normalize();
        if (nodes.containsKey(target)) {
            throw new FileAlreadyExistsException(target.toString());
        }
        nodes.put(target, new Node(true, name.startsWith("."), 0L, Instant.parse("2026-03-01T00:00:00Z")));
        return target;
    }

    @Override
    public @Nullable Path parentOf(Path path) {
        Path norm = path.toAbsolutePath().normalize();
        if (norm.equals(root)) return null;
        @Nullable Path parent = norm.getParent();
        return parent != null && parent.startsWith(root) ? parent : null;
    }

    @Override
    public @Nullable Path resolveInput(Path currentDirectory, String rawInput) {
        String trimmed = rawInput.strip();
        if (trimmed.isEmpty() || trimmed.indexOf(0) >= 0) return null;
        Path resolved = currentDirectory.toAbsolutePath().normalize().resolve(trimmed).normalize();
        return isWithinRoot(resolved) ? resolved : null;
    }
}
