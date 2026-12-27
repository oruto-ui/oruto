package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import java.util.List;

/// Browser video notifications tagged with the originating source generation.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebVideoEventListener {
    /// Reports initial metadata. Unknown duration and dimensions are zero.
    void onPrepared(long generation, double durationSeconds, int videoWidth, int videoHeight,
                    @Unmodifiable List<WebVideoTrackInfo> tracks);
    /// Reports PLAYING, PAUSED, BUFFERING or READY.
    void onState(long generation, String state);
    /// Reports the current playback clock.
    void onPosition(long generation, double positionSeconds);
    /// Reports the end of the last buffered interval.
    void onBuffered(long generation, double bufferedSeconds);
    /// Reports a change in video dimensions.
    void onVideoSize(long generation, int videoWidth, int videoHeight);
    /// Replaces the available tracks and selection flags.
    void onTracks(long generation, @Unmodifiable List<WebVideoTrackInfo> tracks);
    /// Reports completion of non-looping playback.
    void onEnded(long generation);
    /// Reports a portable error category and diagnostic text.
    void onError(long generation, String code, String message);
}
