package org.glavo.oruto.platform.sdl3.internal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// SDL discovery order, independent of process loading state.
@NotNullByDefault
public final class SDL3LibraryResolver {
    /// Static helpers only.
    private SDL3LibraryResolver() {}

    /// An explicit selection never falls through to a different installation.
    public static @Unmodifiable List<String> candidates(String osName, @Nullable String option,
            @Nullable String property, @Nullable String variable, @Nullable Path executableDirectory) {
        var os = osName.toLowerCase(Locale.ROOT);
        boolean windows = os.startsWith("windows");
        boolean mac = os.contains("mac") || os.contains("darwin");
        var names = windows ? List.of("SDL3.dll") : mac
                ? List.of("libSDL3.0.dylib", "libSDL3.dylib", "SDL3.framework/SDL3")
                : List.of("libSDL3.so.0", "libSDL3.so");
        @Nullable String override = option != null ? option : property != null ? property : variable;
        if (override != null) {
            if (override.isBlank()) return List.of();
            Path path = Path.of(override).toAbsolutePath();
            if (Files.isRegularFile(path)) return List.of(path.toString());
            return names.stream().map(path::resolve).filter(Files::isRegularFile).map(Path::toString).toList();
        }
        var dirs = new ArrayList<Path>();
        if (executableDirectory != null) {
            dirs.add(executableDirectory);
            dirs.add(executableDirectory.resolve("lib"));
        }
        if (os.contains("haiku")) {
            dirs.add(Path.of("/boot/system/lib"));
            dirs.add(Path.of("/boot/home/config/non-packaged/lib"));
        } else if (mac) {
            dirs.add(Path.of("/opt/homebrew/lib"));
            dirs.add(Path.of("/usr/local/lib"));
            dirs.add(Path.of("/Library/Frameworks"));
        } else if (!windows) {
            for (var dir : List.of("/usr/local/lib", "/usr/lib", "/usr/lib64", "/usr/lib/x86_64-linux-gnu",
                    "/usr/lib/aarch64-linux-gnu", "/usr/lib/i386-linux-gnu")) dirs.add(Path.of(dir));
        }
        var result = new ArrayList<String>();
        for (var dir : dirs) for (var name : names) result.add(dir.resolve(name).toString());
        result.addAll(names);
        return List.copyOf(result);
    }

    /// Candidate files and loader names for this process.
    static @Unmodifiable List<String> current(@Nullable String option) {
        return candidates(System.getProperty("os.name", ""), option, System.getProperty("oruto.sdl3.library"),
                System.getenv("ORUTO_SDL3_LIBRARY"), ProcessHandle.current().info().command()
                        .map(Path::of).map(Path::getParent).orElse(null));
    }
}
