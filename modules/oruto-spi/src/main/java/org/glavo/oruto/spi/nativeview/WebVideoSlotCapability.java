package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.nio.file.Path;

/// Browser-owned media playback on a native video slot.
@NotNullByDefault
@SuppressWarnings("exports")
public interface WebVideoSlotCapability {
    /// Opens a browser URL relative to the document.
    void openUrl(long generation, String url);
    /// Takes a snapshot of encoded bytes with an optional MIME type.
    void openBytes(long generation, byte[] data, @Nullable String mimeType);
    /// Streams a host file when supported.
    void openFile(long generation, Path path, @Nullable String mimeType);
    /// Starts or resumes playback.
    void play();
    /// Suspends playback.
    void pause();
    /// Rewinds playback and releases the current source.
    void stop();
    /// Seeks to an absolute position.
    void seekToSeconds(double seconds);
    /// Changes audio gain in the unit interval.
    void setVolume(float volume);
    /// Silences playback without changing gain.
    void setMuted(boolean muted);
    /// Sets a positive speed multiplier.
    void setPlaybackRate(float rate);
    /// Controls automatic restart at the end.
    void setLooping(boolean looping);
    /// Selects contain, cover, fill or none.
    void setObjectFit(String cssObjectFit);
    /// Selects a track by identifier or disables its kind with null.
    void selectTrack(String kind, @Nullable String trackId);
    /// Replaces or disconnects the event sink.
    void setEventListener(@Nullable WebVideoEventListener listener);
}
