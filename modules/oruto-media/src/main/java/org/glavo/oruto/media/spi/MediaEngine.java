package org.glavo.oruto.media.spi;

import org.glavo.oruto.media.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;

/// A single reusable playback session controlled by the UI writer.
/// Stop publishing previous frames on open and release all producers before close returns.
@NotNullByDefault
public interface MediaEngine extends AutoCloseable {
    /// Stable provider identifier.
    String backendId();

    /// Features available to this session.
    MediaCapabilities capabilities();

    /// Replaces the source and tags all resulting callbacks with the supplied generation.
    void open(MediaSource source, long generation);

    /// Starts or resumes playback.
    void play();

    /// Suspends playback at its current position.
    void pause();

    /// Stops playback and resets the clock.
    void stop();

    /// Requests an absolute playback position.
    void seekTo(Duration position);

    /// Steps by a signed frame count while paused, returning false when unsupported.
    default boolean stepFrame(int deltaFrames) { return false; }

    /// Sets audio volume between zero and one.
    void setVolume(float volume);

    /// Silences audio without changing the volume.
    void setMuted(boolean muted);

    /// Changes the positive playback speed multiplier.
    void setPlaybackRate(float rate);

    /// Controls restart at end of stream.
    void setLooping(boolean looping);

    /// Selects a stream by identifier, or disables the given kind with null.
    void selectTrack(MediaTrackKind kind, @Nullable String trackId);

    /// Hints whether the presentation surface can accept zero-copy planar YUV (`NV12`/`P010`) frames.
    default void setPreferPlanarYUV(boolean preferPlanarYUV) {}

    /// Stops all output and releases backend resources. The player owns the surface.
    @Override void close();
}
