package org.glavo.oruto.example.launcher;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.glavo.oruto.widgets.filechooser.FilePlace;
import org.glavo.oruto.widgets.filechooser.FilePlaceKind;
import org.glavo.oruto.widgets.filechooser.FileSystemSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A private virtual disk. Paths are lexical keys only, including on Windows.
@NotNullByDefault
final class MockLauncherFileSystem implements FileSystemSource {
    /// Virtual root with an absolute drive on platforms that need one.
    private static final Path ROOT = Path.of("/").toAbsolutePath().normalize();
    /// Limits executable selection to the JDK tree.
    private final boolean runtimesOnly;
    /// Negative sizes indicate directories.
    private final Map<Path, Long> entries = new LinkedHashMap<>();

    /// Seeds the installation and download trees.
    MockLauncherFileSystem() {
        this(false);
    }

    /// A picker for extensionless Java executables exposes no unrelated files.
    MockLauncherFileSystem(boolean runtimesOnly) {
        this.runtimesOnly = runtimesOnly;
        entries.put(ROOT, -1L);
        for (var runtime : LauncherStore.RUNTIMES) {
            put(runtime.path(), 65_536);
            put(runtime.path() + "w", 65_536);
        }
        if (runtimesOnly) return;
        for (int i = 1; i <= 4; i++) {
            put("/Users/player/games/instances/" + i + "/saves/level.dat", 8192);
        }
        put("/Users/player/Downloads/modpacks/Atlas.mrpack", 7_281_296);
        put("/Users/player/Downloads/Lanterns.jar", 826_104);
        put("/Users/player/Downloads/RiverGlass.jar", 1_568_700);
    }

    /// Converts a portable display name into an absolute chooser key.
    static Path key(String path) {
        return Path.of(path).toAbsolutePath().normalize();
    }

    /// Keeps virtual names platform-independent in the launcher.
    static String display(Path path) {
        return "/" + ROOT.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    /// Adds a file and any missing parent directories.
    synchronized void put(String name, long bytes) {
        Path path = key(name);
        if (!path.startsWith(ROOT) || path.equals(ROOT) || isDirectory(path) || bytes < 0) {
            throw new IllegalArgumentException(name);
        }
        for (@Nullable Path dir = path.getParent(); dir != null; dir = dir.getParent()) {
            entries.putIfAbsent(dir, -1L);
        }
        entries.put(path, bytes);
    }

    /// Quick access to virtual locations.
    @Override
    public @Unmodifiable List<FilePlace> places() {
        var jdks = new FilePlace("jdks", "JDK", defaultDirectory(), FilePlaceKind.BOOKMARK);
        if (runtimesOnly) return List.of(jdks);
        return List.of(jdks,
                new FilePlace("instances", "instances", key("/Users/player/games/instances"), FilePlaceKind.BOOKMARK),
                new FilePlace("downloads", "Downloads", key("/Users/player/Downloads"), FilePlaceKind.DOWNLOADS));
    }

    /// Opens at the runtime library.
    @Override
    public Path defaultDirectory() {
        return key("/opt/jdks");
    }

    /// Lists only direct children and supports cancelled chooser requests.
    @Override
    public synchronized @Unmodifiable List<FileEntry> listDirectory(Path directory, CancellationToken cancellation) throws IOException {
        if (!isDirectory(directory)) throw new IOException(directory.toString());
        var result = new ArrayList<FileEntry>();
        for (var item : entries.entrySet()) {
            cancellation.throwIfCancelled();
            var path = item.getKey();
            if (!directory.equals(path.getParent())) continue;
            String name = path.getFileName().toString();
            boolean dir = item.getValue() < 0;
            result.add(new FileEntry(path, name, dir, false, false, true, item.getValue(), null,
                    FileEntry.extractExtension(name, dir)));
        }
        return List.copyOf(result);
    }

    /// Checks typed configuration overrides without accepting unknown paths.
    boolean validPath(String value, boolean directory) {
        if (value.isBlank()) return true;
        @Nullable Path path = resolveInput(ROOT, value);
        if (path == null || !exists(path)) return false;
        return directory ? isDirectory(path) : LauncherStore.RUNTIMES.stream()
                .anyMatch(runtime -> runtime.path().equals(display(path)) || (runtime.path() + "w").equals(display(path)));
    }

    /// Virtual payload size in bytes.
    synchronized long size(String path) {
        return entries.getOrDefault(key(path), 0L);
    }

    /// Checks the in-memory index.
    @Override
    public synchronized boolean exists(Path path) {
        return entries.containsKey(path);
    }

    /// Reports virtual folders only.
    @Override
    public synchronized boolean isDirectory(Path path) {
        return entries.getOrDefault(path, 0L) < 0;
    }

    /// Accepts a single unused child name.
    @Override
    public synchronized Path createDirectory(Path parent, String name) throws IOException {
        @Nullable Path target = resolveInput(parent, name);
        if (target == null || !parent.equals(target.getParent()) || exists(target) || !isDirectory(parent)
                || name.isBlank() || name.contains("/") || name.contains("\\")) throw new IOException(name);
        entries.put(target, -1L);
        return target;
    }

    /// Stops at the virtual root.
    @Override
    public @Nullable Path parentOf(Path path) {
        return path.equals(runtimesOnly ? defaultDirectory() : ROOT) ? null : path.getParent();
    }

    /// Resolves typed absolute or relative names without querying the host.
    @Override
    public @Nullable Path resolveInput(Path currentDirectory, String rawInput) {
        try {
            Path path = currentDirectory.resolve(rawInput).normalize();
            return isWithinRoot(path) ? path : null;
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    /// Only the drive containing the virtual root is addressable.
    @Override
    public boolean isWithinRoot(Path path) {
        return path.normalize().startsWith(runtimesOnly ? defaultDirectory() : ROOT);
    }
}
