package org.glavo.oruto.media.ffmpeg;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Configuration options controlling FFmpeg/FFprobe executable discovery and process timeouts.
@NotNullByDefault
public record FFmpegToolOptions(
        @Nullable Path ffmpegExecutable,
        @Nullable Path ffprobeExecutable,
        Duration probeTimeout,
        Duration shutdownGraceTimeout
) {
    /// Environment variable overriding {@code ffmpeg} executable resolution.
    public static final String ENV_FFMPEG_PATH = "ORUTO_FFMPEG_PATH";
    /// Environment variable overriding {@code ffprobe} executable resolution.
    public static final String ENV_FFPROBE_PATH = "ORUTO_FFPROBE_PATH";

    /// Validates timeout durations.
    public FFmpegToolOptions {
        Objects.requireNonNull(probeTimeout, "probeTimeout");
        Objects.requireNonNull(shutdownGraceTimeout, "shutdownGraceTimeout");
        if (probeTimeout.isZero() || probeTimeout.isNegative()) {
            throw new IllegalArgumentException("probeTimeout must be > 0");
        }
        if (shutdownGraceTimeout.isNegative()) {
            throw new IllegalArgumentException("shutdownGraceTimeout must be >= 0");
        }
    }

    /// Returns default options discovering executables from environment variables or {@code PATH}.
    public static FFmpegToolOptions defaults() {
        return new FFmpegToolOptions(null, null, Duration.ofSeconds(5), Duration.ofSeconds(1));
    }

    /// Resolves the {@code ffmpeg} executable path, or {@code null} when unavailable.
    public @Nullable Path resolveFFmpeg() {
        return resolveExecutable(ffmpegExecutable, ENV_FFMPEG_PATH, "ffmpeg");
    }

    /// Resolves the {@code ffprobe} executable path, or {@code null} when unavailable.
    public @Nullable Path resolveFFprobe() {
        return resolveExecutable(ffprobeExecutable, ENV_FFPROBE_PATH, "ffprobe");
    }

    /// Resolves a CLI tool using explicit override, environment variable, and {@code PATH} lookup.
    private static @Nullable Path resolveExecutable(@Nullable Path explicit, String envVar, String baseName) {
        if (explicit != null) {
            return Files.isRegularFile(explicit) && Files.isExecutable(explicit) ? explicit : null;
        }
        @Nullable String envValue = System.getenv(envVar);
        if (envValue != null && !envValue.isBlank()) {
            Path envPath = Path.of(envValue.trim());
            return Files.isRegularFile(envPath) && Files.isExecutable(envPath) ? envPath : null;
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String fileName = windows ? baseName + ".exe" : baseName;
        @Nullable String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue;
            try {
                Path candidate = Path.of(dir).resolve(fileName);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return candidate;
                }
            } catch (RuntimeException ignored) {
                // Skip malformed PATH entries gracefully.
            }
        }
        return null;
    }
}
