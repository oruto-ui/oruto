package org.glavo.oruto.audio;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable telemetry snapshot reported by [AudioEngine#telemetry()].
///
/// @param backendId active backend provider identifier
/// @param actualFormat negotiated output PCM format
/// @param actualBufferFrames negotiated hardware or driver buffer period in frames
/// @param actualShareMode negotiated share mode
/// @param estimatedLatencyNanos backend-reported output latency estimate in nanoseconds
/// @param xrunCount cumulative buffer underrun or overrun count reported by the backend
/// @param callbackCount cumulative render callbacks executed
/// @param callbackMaxNanos longest single render callback execution time in nanoseconds
/// @param callbackP99Nanos approximate 99th-percentile render callback time in nanoseconds
/// @param activeVoices active playing clip voice count at snapshot time
/// @param suspended `true` when hardware output is currently auto-suspended due to idleness
@NotNullByDefault
public record AudioTelemetry(
        String backendId,
        AudioFormat actualFormat,
        int actualBufferFrames,
        AudioShareMode actualShareMode,
        long estimatedLatencyNanos,
        long xrunCount,
        long callbackCount,
        long callbackMaxNanos,
        long callbackP99Nanos,
        int activeVoices,
        boolean suspended
) {
    /// Validates non-null metadata fields.
    public AudioTelemetry {
        Objects.requireNonNull(backendId, "backendId");
        Objects.requireNonNull(actualFormat, "actualFormat");
        Objects.requireNonNull(actualShareMode, "actualShareMode");
    }
}
