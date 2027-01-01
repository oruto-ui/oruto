package org.glavo.oruto.media.pipeline;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.media.MediaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Request describing audio waveform peak extraction over an optional time window.
@NotNullByDefault
public record WaveformExtractRequest(
        MediaSource source,
        int bucketCount,
        @Nullable Duration startTime,
        @Nullable Duration duration
) {
    /// Validates source, bucket count, and non-negative time bounds.
    public WaveformExtractRequest {
        Objects.requireNonNull(source, "source");
        if (bucketCount < 1) throw new IllegalArgumentException("bucketCount must be >= 1: " + bucketCount);
        if (startTime != null && startTime.isNegative()) {
            throw new IllegalArgumentException("startTime must be >= 0: " + startTime);
        }
        if (duration != null && (duration.isZero() || duration.isNegative())) {
            throw new IllegalArgumentException("duration must be > 0: " + duration);
        }
    }

    /// Creates a full-stream waveform extraction request.
    public static WaveformExtractRequest of(MediaSource source, int bucketCount) {
        return new WaveformExtractRequest(source, bucketCount, null, null);
    }
}
