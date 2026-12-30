package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.mpv.MPVProbeStatus;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/// Filesystem discovery without loading any native code.
@NotNullByDefault
public final class MPVLibraryResolver {
    /// Absolute files or bare system loader names in priority order.
    @NotNullByDefault
    public record Resolution(@Unmodifiable List<Path> candidates, MPVProbeStatus status, @Nullable String message) {
        /// Freezes discovery results before the first load.
        public Resolution { candidates = List.copyOf(candidates); }
    }

    /// Utility class.
    private MPVLibraryResolver() {}

    /// An explicit setting is authoritative even when it is invalid.
    public static Resolution resolveCandidates(@Nullable Path explicitPath, @Nullable Path configuredPath,
                                                @Nullable String sysProp, @Nullable String envVar, String osName) {
        String os = osName.toLowerCase(Locale.ROOT);
        boolean mac = os.contains("mac") || os.contains("darwin");
        boolean windows = os.startsWith("windows");
        var names = windows ? List.of("libmpv-2.dll", "mpv-2.dll", "mpv-1.dll")
                : mac ? List.of("libmpv.2.dylib", "libmpv.dylib")
                : List.of("libmpv.so.2", "libmpv.so.1", "libmpv.so");
        @Nullable Path path = explicitPath != null ? explicitPath : configuredPath;
        if (path == null) {
            @Nullable String setting = sysProp == null || sysProp.isBlank() ? envVar : sysProp;
            try {
                if (setting != null && !setting.isBlank()) path = Path.of(setting);
            } catch (InvalidPathException invalid) {
                return new Resolution(List.of(), MPVProbeStatus.NOT_FOUND, invalid.getMessage());
            }
        }
        var candidates = new ArrayList<Path>();
        if (path != null) {
            path = path.toAbsolutePath().normalize();
            if (!Files.exists(path)) return new Resolution(List.of(), MPVProbeStatus.NOT_FOUND, "Missing path: " + path);
            boolean directory = Files.isDirectory(path);
            if (!directory) {
                String file = path.getFileName().toString();
                if (!file.equalsIgnoreCase("mpv.exe") && !file.equalsIgnoreCase("mpv")) {
                    return new Resolution(List.of(path), MPVProbeStatus.OK, null);
                }
                path = path.getParent();
            }
            addDirectory(candidates, path, names);
            addDirectory(candidates, path.resolve("lib"), names);
            if (mac) {
                addDirectory(candidates, path.resolve("Contents/MacOS/lib"), names);
                addDirectory(candidates, path.resolve("Contents/Frameworks"), names);
            }
            if (candidates.isEmpty()) {
                return new Resolution(List.of(), MPVProbeStatus.NO_LIBMPV_IN_DIRECTORY,
                        "The standalone mpv executable is insufficient. Install the libmpv shared library ("
                                + String.join(", ", names) + ") in " + path);
            }
        } else {
            ProcessHandle.current().info().command().map(Path::of).map(Path::getParent).ifPresent(dir -> {
                addDirectory(candidates, dir, names);
                addDirectory(candidates, dir.resolve("lib"), names);
            });
            if (!windows) {
                var dirs = mac ? List.of("/opt/homebrew/lib", "/usr/local/lib", "/Applications/mpv.app/Contents/MacOS/lib",
                        "/Applications/mpv.app/Contents/Frameworks")
                        : List.of("/usr/local/lib", "/usr/lib", "/usr/lib64", "/usr/lib/x86_64-linux-gnu",
                        "/usr/lib/aarch64-linux-gnu");
                for (String dir : dirs) addDirectory(candidates, Path.of(dir), names);
            }
            for (String name : names) candidates.add(Path.of(name));
        }
        return new Resolution(candidates, MPVProbeStatus.OK, null);
    }

    /// Adds only existing regular files, retaining the platform's preferred filename order.
    private static void addDirectory(List<Path> result, Path directory, List<String> names) {
        for (String name : names) {
            var file = directory.resolve(name);
            if (Files.isRegularFile(file)) result.add(file);
        }
    }
}
