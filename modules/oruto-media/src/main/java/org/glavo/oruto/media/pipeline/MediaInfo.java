package org.glavo.oruto.media.pipeline;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.media.MediaTrackKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Container-level and stream-level metadata produced by {@link MediaProbe}.
@NotNullByDefault
public record MediaInfo(
        String containerFormat,
        Duration duration,
        long fileSizeBytes,
        long overallBitrateBps,
        @Unmodifiable List<MediaStreamInfo> streams,
        @Unmodifiable Map<String, String> metadata
) {
    /// Snapshots streams and metadata tags immutably.
    public MediaInfo {
        Objects.requireNonNull(containerFormat, "containerFormat");
        Objects.requireNonNull(duration, "duration");
        streams = List.copyOf(streams);
        metadata = Map.copyOf(metadata);
    }

    /// Returns the preferred non-artwork video stream, or {@code null} when absent.
    public @Nullable MediaStreamInfo primaryVideoStream() {
        @Nullable MediaStreamInfo fallback = null;
        for (var stream : streams) {
            if (stream.kind() != MediaTrackKind.VIDEO || stream.attachedPicture()) continue;
            if (stream.defaultStream()) return stream;
            if (fallback == null) fallback = stream;
        }
        return fallback;
    }

    /// Returns the preferred audio stream, or {@code null} when absent.
    public @Nullable MediaStreamInfo primaryAudioStream() {
        @Nullable MediaStreamInfo fallback = null;
        for (var stream : streams) {
            if (stream.kind() != MediaTrackKind.AUDIO) continue;
            if (stream.defaultStream()) return stream;
            if (fallback == null) fallback = stream;
        }
        return fallback;
    }

    /// Reports whether the container exposes an embedded attached picture stream.
    public boolean hasCoverArt() {
        for (var stream : streams) {
            if (stream.attachedPicture()) return true;
        }
        return false;
    }
}
