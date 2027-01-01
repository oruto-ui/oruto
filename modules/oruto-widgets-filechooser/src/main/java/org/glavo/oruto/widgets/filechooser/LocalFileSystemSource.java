package org.glavo.oruto.widgets.filechooser;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.CancellationToken;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Local {@link java.nio.file} implementation supporting unrestricted OS browsing and jailed roots.
@NotNullByDefault
public final class LocalFileSystemSource implements FileSystemSource {
    /// Optional jail root directory enforcing containment across navigation, creation, and symlinks.
    private final @Nullable Path rootDirectory;
    /// Canonical real path of {@link #rootDirectory}, when resolvable.
    private final @Nullable Path realRootDirectory;
    /// Optional extra bookmarks supplied by the application.
    private final @Unmodifiable List<FilePlace> extraBookmarks;

    /// Constructs an unrestricted or jailed local filesystem source.
    private LocalFileSystemSource(@Nullable Path rootDirectory, @Unmodifiable List<FilePlace> extraBookmarks) {
        if (rootDirectory != null) {
            Path normalized = rootDirectory.toAbsolutePath().normalize();
            this.rootDirectory = normalized;
            this.realRootDirectory = resolveRealOrSelf(normalized);
        } else {
            this.rootDirectory = null;
            this.realRootDirectory = null;
        }
        this.extraBookmarks = List.copyOf(Objects.requireNonNull(extraBookmarks, "extraBookmarks"));
    }

    /// Creates an unrestricted local filesystem source exposing home, standard folders, and OS volumes.
    public static LocalFileSystemSource create() {
        return new LocalFileSystemSource(null, List.of());
    }

    /// Creates an unrestricted local filesystem source with additional application bookmarks.
    public static LocalFileSystemSource create(@Unmodifiable List<FilePlace> extraBookmarks) {
        return new LocalFileSystemSource(null, extraBookmarks);
    }

    /// Creates a sandboxed local filesystem source confined strictly inside {@code rootDirectory}.
    public static LocalFileSystemSource rooted(Path rootDirectory) {
        Objects.requireNonNull(rootDirectory, "rootDirectory");
        return new LocalFileSystemSource(rootDirectory, List.of());
    }

    /// Resolves {@code path.toRealPath()} when possible, falling back to {@code path}.
    private static Path resolveRealOrSelf(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException | SecurityException ignored) {
            return path;
        }
    }

    /// Validates that {@code path} stays within {@link #rootDirectory} both lexically and via real path.
    @Override
    public boolean isWithinRoot(Path path) {
        Objects.requireNonNull(path, "path");
        if (rootDirectory == null || realRootDirectory == null) return true;
        Path normalized = path.toAbsolutePath().normalize();
        if (!normalized.startsWith(rootDirectory)) {
            return false;
        }
        // Walk up to the nearest existing ancestor so symlink escapes are blocked even for new save targets.
        @Nullable Path probe = normalized;
        while (probe != null && !Files.exists(probe, LinkOption.NOFOLLOW_LINKS)) {
            probe = probe.getParent();
        }
        if (probe == null) return false;
        try {
            Path realProbe = probe.toRealPath();
            return realProbe.startsWith(realRootDirectory);
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }

    /// Validates a single directory leaf name against blank, dot, NUL, and separator characters.
    static boolean isValidDirectoryName(String name) {
        return !name.isBlank()
                && !name.equals(".")
                && !name.equals("..")
                && name.indexOf(0) < 0
                && name.indexOf('/') < 0
                && name.indexOf('\\') < 0;
    }

    @Override
    public @Unmodifiable List<FilePlace> places() {
        var result = new ArrayList<FilePlace>();
        var seen = new LinkedHashSet<Path>();
        if (rootDirectory != null) {
            @Nullable Path name = rootDirectory.getFileName();
            String label = name == null ? rootDirectory.toString() : name.toString();
            result.add(new FilePlace("root", label, rootDirectory, FilePlaceKind.ROOT));
            seen.add(rootDirectory);
            for (var bookmark : extraBookmarks) {
                Path bp = bookmark.path().toAbsolutePath().normalize();
                if (isWithinRoot(bp) && seen.add(bp)) {
                    result.add(new FilePlace(bookmark.id(), bookmark.label(), bp, bookmark.kind()));
                }
            }
            return List.copyOf(result);
        }

        @Nullable String homeProp = System.getProperty("user.home");
        if (homeProp != null && !homeProp.isBlank()) {
            Path home = Path.of(homeProp).toAbsolutePath().normalize();
            if (Files.isDirectory(home) && seen.add(home)) {
                result.add(new FilePlace("home", "Home", home, FilePlaceKind.HOME));
                addStandardFolder(result, seen, home.resolve("Desktop"), "desktop", "Desktop", FilePlaceKind.DESKTOP);
                addStandardFolder(result, seen, home.resolve("Documents"), "documents", "Documents", FilePlaceKind.DOCUMENTS);
                addStandardFolder(result, seen, home.resolve("Downloads"), "downloads", "Downloads", FilePlaceKind.DOWNLOADS);
                addStandardFolder(result, seen, home.resolve("Pictures"), "pictures", "Pictures", FilePlaceKind.PICTURES);
            }
        }
        for (var bookmark : extraBookmarks) {
            Path bp = bookmark.path().toAbsolutePath().normalize();
            if (seen.add(bp)) {
                result.add(new FilePlace(bookmark.id(), bookmark.label(), bp, bookmark.kind()));
            }
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            for (Path root : FileSystems.getDefault().getRootDirectories()) {
                Path normalized = root.toAbsolutePath().normalize();
                if (seen.add(normalized)) {
                    result.add(new FilePlace("vol-" + normalized, normalized.toString(), normalized, FilePlaceKind.VOLUME));
                }
            }
        } else if (os.contains("mac")) {
            addStandardFolder(result, seen, Path.of("/"), "root", "/", FilePlaceKind.VOLUME);
            addChildVolumes(result, seen, Path.of("/Volumes"));
        } else {
            addStandardFolder(result, seen, Path.of("/"), "root", "/", FilePlaceKind.VOLUME);
            addChildVolumes(result, seen, Path.of("/mnt"));
            addChildVolumes(result, seen, Path.of("/media"));
        }
        return List.copyOf(result);
    }

    /// Appends a standard user folder when it exists as a directory.
    private static void addStandardFolder(List<FilePlace> out, LinkedHashSet<Path> seen, Path path,
                                          String id, String label, FilePlaceKind kind) {
        if (Files.isDirectory(path) && seen.add(path)) {
            out.add(new FilePlace(id, label, path, kind));
        }
    }

    /// Appends readable child directories under a mount parent such as {@code /Volumes} or {@code /mnt}.
    private static void addChildVolumes(List<FilePlace> out, LinkedHashSet<Path> seen, Path mountParent) {
        if (!Files.isDirectory(mountParent)) return;
        try (var stream = Files.newDirectoryStream(mountParent)) {
            for (Path child : stream) {
                Path normalized = child.toAbsolutePath().normalize();
                if (Files.isDirectory(normalized) && Files.isReadable(normalized) && seen.add(normalized)) {
                    @Nullable Path leaf = normalized.getFileName();
                    String label = leaf == null ? normalized.toString() : leaf.toString();
                    out.add(new FilePlace("vol-" + normalized, label, normalized, FilePlaceKind.VOLUME));
                }
            }
        } catch (IOException | SecurityException ignored) {
            // Skip unreadable mount parents cleanly.
        }
    }

    @Override
    public Path defaultDirectory() {
        if (rootDirectory != null) return rootDirectory;
        @Nullable String homeProp = System.getProperty("user.home");
        if (homeProp != null && !homeProp.isBlank()) {
            Path home = Path.of(homeProp).toAbsolutePath().normalize();
            if (Files.isDirectory(home)) return home;
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    @Override
    public @Unmodifiable List<FileEntry> listDirectory(Path directory, CancellationToken cancellation) throws IOException {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        Path normalized = directory.toAbsolutePath().normalize();
        if (!isWithinRoot(normalized)) {
            throw new AccessDeniedException(normalized.toString(), null, "Directory is outside permitted root");
        }
        cancellation.throwIfCancelled();
        var entries = new ArrayList<FileEntry>();
        int count = 0;
        try (var stream = Files.newDirectoryStream(normalized)) {
            for (Path entry : stream) {
                if ((count++ & 63) == 0) {
                    cancellation.throwIfCancelled();
                }
                entries.add(readEntry(entry));
            }
        }
        return List.copyOf(entries);
    }

    /// Reads metadata for one directory entry with per-entry fault isolation.
    private static FileEntry readEntry(Path entry) {
        @Nullable Path leaf = entry.getFileName();
        String name = leaf == null ? entry.toString() : leaf.toString();
        boolean symlink = false;
        boolean dir = false;
        boolean readable = false;
        long size = -1L;
        @Nullable Instant modified = null;
        try {
            var noFollow = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            symlink = noFollow.isSymbolicLink();
            dir = symlink ? Files.isDirectory(entry) : noFollow.isDirectory();
            if (!dir) {
                size = symlink ? readSymlinkFileSize(entry, noFollow.size()) : noFollow.size();
            }
            modified = noFollow.lastModifiedTime().toInstant();
            readable = Files.isReadable(entry);
        } catch (IOException | SecurityException ignored) {
            // Preserve entry with fallback metadata so one broken link cannot abort directory listing.
        }
        boolean hidden = name.startsWith(".");
        if (!hidden) {
            try {
                hidden = Files.isHidden(entry);
            } catch (IOException | SecurityException ignored) {
                // Keep dot-prefix detection only.
            }
        }
        return new FileEntry(entry.toAbsolutePath().normalize(), name, dir, hidden, symlink, readable,
                size, modified, FileEntry.extractExtension(name, dir));
    }

    /// Attempts to read target file size for a symlink, falling back on broken targets.
    private static long readSymlinkFileSize(Path entry, long fallback) {
        try {
            return Files.size(entry);
        } catch (IOException | SecurityException ignored) {
            return fallback;
        }
    }

    @Override
    public boolean exists(Path path) {
        Objects.requireNonNull(path, "path");
        return isWithinRoot(path) && Files.exists(path);
    }

    @Override
    public boolean isDirectory(Path path) {
        Objects.requireNonNull(path, "path");
        return isWithinRoot(path) && Files.isDirectory(path);
    }

    @Override
    public Path createDirectory(Path parent, String name) throws IOException {
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(name, "name");
        if (!isValidDirectoryName(name)) {
            throw new IllegalArgumentException("Invalid directory name: " + name);
        }
        Path normalizedParent = parent.toAbsolutePath().normalize();
        if (!isWithinRoot(normalizedParent)) {
            throw new AccessDeniedException(normalizedParent.toString(), null, "Parent is outside permitted root");
        }
        Path target = normalizedParent.resolve(name).normalize();
        if (!isWithinRoot(target)) {
            throw new AccessDeniedException(target.toString(), null, "Target is outside permitted root");
        }
        return Files.createDirectory(target);
    }

    @Override
    public @Nullable Path parentOf(Path path) {
        Objects.requireNonNull(path, "path");
        Path normalized = path.toAbsolutePath().normalize();
        if (rootDirectory != null && normalized.equals(rootDirectory)) {
            return null;
        }
        @Nullable Path parent = normalized.getParent();
        if (parent == null) return null;
        if (rootDirectory != null && !isWithinRoot(parent)) {
            return null;
        }
        return parent;
    }

    @Override
    public @Nullable Path resolveInput(Path currentDirectory, String rawInput) {
        Objects.requireNonNull(currentDirectory, "currentDirectory");
        Objects.requireNonNull(rawInput, "rawInput");
        String trimmed = rawInput.strip();
        if (trimmed.isEmpty() || trimmed.indexOf(0) >= 0) return null;
        if (rootDirectory == null && (trimmed.equals("~") || trimmed.startsWith("~/") || trimmed.startsWith("~\\"))) {
            @Nullable String home = System.getProperty("user.home");
            if (home != null && !home.isBlank()) {
                trimmed = home + trimmed.substring(1);
            }
        }
        try {
            Path resolved = currentDirectory.toAbsolutePath().normalize().resolve(Path.of(trimmed)).normalize();
            return isWithinRoot(resolved) ? resolved : null;
        } catch (InvalidPathException ignored) {
            return null;
        }
    }
}
