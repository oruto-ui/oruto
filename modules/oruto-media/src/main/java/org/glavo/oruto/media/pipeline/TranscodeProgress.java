package org.glavo.oruto.media.pipeline;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Snapshot of incremental progress emitted during transcoding.
@NotNullByDefault
public record TranscodeProgress(
        Duration encodedTime,
        @Nullable Duration totalDuration,
        double fraction,
        double speedMultiplier,
        long outputBytes
) {
    /// Clamps finite fractions into `[0, 1]` and validates non-negative counters.
    public TranscodeProgress {
        Objects.requireNonNull(encodedTime, "encodedTime");
        if (Double.isFinite(fraction)) {
            fraction = Math.clamp(fraction, 0d, 1d);
        } else {
            fraction = Double.NaN;
        }
        if (!Double.isFinite(speedMultiplier) || speedMultiplier < 0d) {
            speedMultiplier = 0d;
        }
        outputBytes = Math.max(0L, outputBytes);
    }
}
