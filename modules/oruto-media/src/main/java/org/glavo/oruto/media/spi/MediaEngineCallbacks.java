package org.glavo.oruto.media.spi;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.media.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.List;

/// Decoder notifications from any thread. Use the generation supplied to the originating open call.
@SuppressWarnings("exports")
@NotNullByDefault
public interface MediaEngineCallbacks {
    /// Reports a playback transition.
    void onStateChanged(long generation, MediaState state);

    /// Publishes initial metadata and readiness as a single update. Unknown duration and size are zero.
    void onPrepared(long generation, Duration duration, Size videoSize, @Unmodifiable List<MediaTrack> tracks);

    /// Reports the playback clock. Intermediate positions may be coalesced.
    void onPositionChanged(long generation, Duration position);

    /// Reports the buffered position.
    void onBufferedChanged(long generation, Duration buffered);

    /// Reports a change in display dimensions.
    void onVideoSizeChanged(long generation, Size videoSize);

    /// Replaces the stream list including selection flags.
    void onTracksChanged(long generation, @Unmodifiable List<MediaTrack> tracks);

    /// Reports the end of non-looping playback.
    void onEnded(long generation);

    /// Reports a failure of the current source.
    void onError(long generation, MediaError error);
}
