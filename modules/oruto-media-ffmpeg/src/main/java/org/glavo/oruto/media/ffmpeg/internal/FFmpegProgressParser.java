package org.glavo.oruto.media.ffmpeg.internal;

import java.time.Duration;
import org.glavo.oruto.media.pipeline.TranscodeProgress;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateful parser converting {@code ffmpeg -progress pipe:1 -nostats} key-value blocks into {@link TranscodeProgress}.
@NotNullByDefault
public final class FFmpegProgressParser {
    /// Expected total output duration, or {@code null} when unknown.
    private final @Nullable Duration totalDuration;
    /// Latest parsed encoded time.
    private Duration encodedTime = Duration.ZERO;
    /// Latest parsed speed multiplier.
    private double speedMultiplier;
    /// Latest parsed output byte count.
    private long outputBytes;

    /// Creates a parser optionally normalized against {@code totalDuration}.
    public FFmpegProgressParser(@Nullable Duration totalDuration) {
        this.totalDuration = totalDuration != null && !totalDuration.isZero() && !totalDuration.isNegative()
                ? totalDuration : null;
    }

    /// Feeds one line of {@code -progress pipe:1} output and returns a snapshot when a progress block completes.
    public @Nullable TranscodeProgress acceptLine(String line) {
        int eq = line.indexOf('=');
        if (eq <= 0) return null;
        String key = line.substring(0, eq).trim();
        String value = line.substring(eq + 1).trim();
        switch (key) {
            case "out_time_us", "out_time_ms" -> {
                long micros = parseNonNegativeLong(value);
                if (micros >= 0L) encodedTime = Duration.ofNanos(micros * 1_000L);
            }
            case "total_size" -> {
                long bytes = parseNonNegativeLong(value);
                if (bytes >= 0L) outputBytes = bytes;
            }
            case "speed" -> {
                double speed = parseSpeed(value);
                if (speed >= 0d) speedMultiplier = speed;
            }
            case "progress" -> {
                boolean finished = "end".equals(value);
                double fraction;
                if (totalDuration == null) {
                    fraction = finished ? 1d : Double.NaN;
                } else if (finished) {
                    fraction = 1d;
                } else {
                    fraction = Math.clamp((double) encodedTime.toNanos() / totalDuration.toNanos(), 0d, 1d);
                }
                return new TranscodeProgress(encodedTime, totalDuration, fraction, speedMultiplier, outputBytes);
            }
            default -> {}
        }
        return null;
    }

    /// Parses a non-negative integer value or returns `-1` for `"N/A"` or malformed values.
    private static long parseNonNegativeLong(String value) {
        if (value.isEmpty() || "N/A".equalsIgnoreCase(value)) return -1L;
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0L ? parsed : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    /// Parses a speed token such as `"2.45x"` or returns `-1` for `"N/A"` or malformed values.
    private static double parseSpeed(String value) {
        if (value.isEmpty() || "N/A".equalsIgnoreCase(value)) return -1d;
        String stripped = value.endsWith("x") || value.endsWith("X")
                ? value.substring(0, value.length() - 1).trim() : value;
        try {
            double parsed = Double.parseDouble(stripped);
            return Double.isFinite(parsed) && parsed >= 0d ? parsed : -1d;
        } catch (NumberFormatException ignored) {
            return -1d;
        }
    }
}
