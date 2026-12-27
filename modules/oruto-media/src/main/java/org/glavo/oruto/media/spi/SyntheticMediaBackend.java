package org.glavo.oruto.media.spi;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.media.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/// Explicit test and preview backend with a manually advanced clock and no worker threads.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SyntheticMediaBackend implements MediaBackendProvider {
    /// Software video with simulated stream selection and no audio device.
    private static final MediaCapabilities FEATURES =
            new MediaCapabilities(false, false, true, true, false, true, true);
    /// Output width in pixels.
    private final int width;
    /// Output height in pixels.
    private final int height;
    /// Length of a single pass.
    private final Duration duration;
    /// Frames per second used for seeking and stepping.
    private final float frameRate;
    /// Stream metadata restored on each open.
    private final @Unmodifiable List<MediaTrack> initialTracks;
    /// Sources rejected during probing.
    private final Predicate<MediaSource> failOnSource;
    /// Most recently created test session.
    private volatile @Nullable Session lastSession;

    /// Snapshots the test specification.
    private SyntheticMediaBackend(Builder builder) {
        width = builder.width;
        height = builder.height;
        duration = builder.duration;
        frameRate = builder.frameRate;
        failOnSource = builder.failOnSource;
        initialTracks = builder.tracks != null ? builder.tracks : List.of(
                new MediaTrack("video", MediaTrackKind.VIDEO, "Color bars", null, true,
                        width, height, frameRate, 0, 0, "rgba"));
    }

    /// Starts with a ten-second 320 by 180 clip at 30 frames per second.
    public static Builder builder() { return new Builder(); }

    /// Configuration shared by sessions created from one provider.
    @NotNullByDefault
    public static final class Builder {
        /// Output width.
        private int width = 320;
        /// Output height.
        private int height = 180;
        /// Simulated source length.
        private Duration duration = Duration.ofSeconds(10);
        /// Simulated frame frequency.
        private float frameRate = 30f;
        /// Explicit metadata, or null for a generated video stream.
        private @Nullable @Unmodifiable List<MediaTrack> tracks;
        /// Rejects selected source descriptions without reading them.
        private Predicate<MediaSource> failOnSource = source -> false;

        /// Uses the standard preview clip.
        private Builder() {}

        /// Sets positive dimensions fitting a packed RGBA byte array.
        public Builder videoSize(int width, int height) {
            if (width <= 0 || height <= 0 || (long) width * height > (Integer.MAX_VALUE - 8) / 4) {
                throw new IllegalArgumentException("Invalid video dimensions");
            }
            this.width = width;
            this.height = height;
            return this;
        }

        /// Sets a positive clip length representable in nanoseconds.
        public Builder duration(Duration value) {
            if (!value.isPositive()) throw new IllegalArgumentException("Invalid duration");
            value.toNanos();
            duration = value;
            return this;
        }

        /// Sets a finite positive frame frequency.
        public Builder frameRate(float value) {
            if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException("Invalid frame rate");
            frameRate = value;
            return this;
        }

        /// Supplies the complete initial stream list.
        public Builder tracks(List<MediaTrack> value) {
            tracks = List.copyOf(value);
            return this;
        }

        /// Supplies the complete initial stream list.
        public Builder tracks(MediaTrack... value) { return tracks(List.of(value)); }

        /// Selects sources to reject as unsupported.
        public Builder failOnSource(Predicate<MediaSource> value) {
            failOnSource = Objects.requireNonNull(value);
            return this;
        }

        /// Creates an independent provider.
        public SyntheticMediaBackend build() { return new SyntheticMediaBackend(this); }
    }

    /// Identifier for diagnostics.
    @Override public String id() { return "synthetic"; }

    /// Low priority even in test registries.
    @Override public int priority() { return -1000; }

    /// Simulated playback features.
    @Override public MediaCapabilities capabilities() { return FEATURES; }

    /// No platform services are required.
    @Override public boolean isAvailable(@Nullable PlatformHost host) { return true; }

    /// Tests the configured rejection predicate.
    @Override public boolean supportsSource(MediaSource source) { return !failOnSource.test(source); }

    /// Creates an independent manual clock and frame buffer.
    @Override public Session create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                                    MediaEngineCallbacks callbacks, @Nullable PlatformHost host) {
        var session = new Session(config, channel, callbacks);
        lastSession = session;
        return session;
    }

    /// Returns the latest session, failing if a player has not yet been created.
    public Session lastSession() {
        @Nullable var session = lastSession;
        if (session == null) throw new IllegalStateException("No synthetic session");
        return session;
    }

    /// Manually driven engine. Run controls and clock advances on the UI writer.
    /// Callback injection is independent of playback and safe from decoder test threads.
    @NotNullByDefault
    public final class Session implements MediaEngine {
        /// Borrowed video output.
        private final ExternalSurfaceChannel channel;
        /// Decoder event sink.
        private final MediaEngineCallbacks callbacks;
        /// Reusable tightly packed pixels.
        private final byte[] pixels = new byte[width * height * 4];
        /// Source identity echoed on all notifications.
        private long generation;
        /// Playback position within one pass.
        private long nanos;
        /// Sub-nanosecond remainder carried across consecutive frame steps.
        private double stepRemainder;
        /// Current playback state.
        private MediaState state = MediaState.IDLE;
        /// State to restore after simulated buffering.
        private MediaState beforeBuffering = MediaState.READY;
        /// Selected streams.
        private @Unmodifiable List<MediaTrack> tracks = initialTracks;
        /// Volume before muting.
        private float volume;
        /// Audio mute flag.
        private boolean muted;
        /// Playback clock multiplier.
        private float rate;
        /// Whether to wrap at the end of a pass.
        private boolean looping;

        /// Applies initial control values without starting playback.
        private Session(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks) {
            this.channel = channel;
            this.callbacks = callbacks;
            volume = config.initialVolume();
            muted = config.muted();
            rate = config.initialPlaybackRate();
            looping = config.looping();
        }

        /// Synthetic provider identifier.
        @Override public String backendId() { return id(); }

        /// Session features.
        @Override public MediaCapabilities capabilities() { return FEATURES; }

        /// Most recent open identifier.
        public long generation() { return generation; }

        /// Current engine volume.
        public float volume() { return volume; }

        /// Current engine mute flag.
        public boolean muted() { return muted; }

        /// Current clock multiplier.
        public float playbackRate() { return rate; }

        /// Current loop setting.
        public boolean looping() { return looping; }

        /// Restores the initial streams. The first frame waits for advancement, seeking or stepping.
        @Override public void open(MediaSource source, long generation) {
            this.generation = generation;
            nanos = 0;
            stepRemainder = 0;
            tracks = initialTracks;
            state = MediaState.READY;
            callbacks.onPrepared(generation, duration, new Size(width, height), tracks);
            callbacks.onBufferedChanged(generation, duration);
        }

        /// Publishes a playback transition.
        private void transition(MediaState next) {
            state = next;
            callbacks.onStateChanged(generation, next);
        }

        /// Restarts ended playback or resumes at the current clock position.
        @Override public void play() {
            if (state == MediaState.ENDED) seekTo(Duration.ZERO);
            transition(MediaState.PLAYING);
        }

        /// Freezes the playback clock.
        @Override public void pause() { transition(MediaState.PAUSED); }

        /// Rewinds and waits for another play request.
        @Override public void stop() {
            nanos = 0;
            stepRemainder = 0;
            callbacks.onPositionChanged(generation, Duration.ZERO);
            transition(MediaState.READY);
        }

        /// Advances only while playing, retaining any overshoot across loop boundaries.
        public void advance(Duration delta) {
            if (delta.isNegative()) throw new IllegalArgumentException("Negative time step");
            if (state != MediaState.PLAYING || delta.isZero()) return;
            stepRemainder = 0;
            long length = duration.toNanos();
            long step = Math.round(delta.toNanos() * (double) rate);
            if (looping) step %= length;
            boolean reachedEnd = step >= length - nanos;
            if (reachedEnd) nanos = looping ? step - (length - nanos) : length;
            else nanos += step;
            publishFrame();
            if (reachedEnd && !looping) {
                state = MediaState.ENDED;
                callbacks.onEnded(generation);
            }
        }

        /// Seeks within the clip and publishes the requested frame immediately.
        @Override public void seekTo(Duration target) {
            stepRemainder = 0;
            nanos = target.isNegative() ? 0 : target.compareTo(duration) >= 0 ? duration.toNanos() : target.toNanos();
            publishFrame();
            if (state == MediaState.ENDED && nanos < duration.toNanos()) transition(MediaState.PAUSED);
        }

        /// Moves the paused clock by whole frames with nanosecond rounding.
        @Override public boolean stepFrame(int deltaFrames) {
            if (state != MediaState.PAUSED || deltaFrames == 0) return false;
            double exact = deltaFrames * 1_000_000_000d / frameRate + stepRemainder;
            long step = Math.clamp(Math.round(exact), -nanos, duration.toNanos() - nanos);
            nanos += step;
            stepRemainder = nanos == 0 || nanos == duration.toNanos() ? 0 : exact - step;
            publishFrame();
            return true;
        }

        /// Encodes the frame number in blue over alternating red and green bars.
        private void publishFrame() {
            int index = (int) Math.floor((nanos + 0.5) * frameRate / 1_000_000_000d);
            for (int x = 0; x < width; x++) {
                int bar = (int) (x * 8L / width);
                pixels[4 * x] = (byte) ((bar & 1) == 0 ? 240 : 32);
                pixels[4 * x + 1] = (byte) ((bar & 2) == 0 ? 48 : 224);
                pixels[4 * x + 2] = (byte) (index + bar * 24);
                pixels[4 * x + 3] = (byte) 255;
            }
            for (int y = 1; y < height; y++) System.arraycopy(pixels, 0, pixels, y * width * 4, width * 4);
            channel.submitPixels(width, height, width * 4, GpuTextureFormat.RGBA8_UNORM, false,
                    MemorySegment.ofArray(pixels), List.of());
            callbacks.onPositionChanged(generation, Duration.ofNanos(nanos));
        }

        /// Changes simulated volume.
        @Override public void setVolume(float volume) { this.volume = volume; }

        /// Changes simulated mute state.
        @Override public void setMuted(boolean muted) { this.muted = muted; }

        /// Changes the clock multiplier.
        @Override public void setPlaybackRate(float rate) { this.rate = rate; }

        /// Changes end-of-stream behavior.
        @Override public void setLooping(boolean looping) { this.looping = looping; }

        /// Selects at most one stream of the requested kind.
        @Override public void selectTrack(MediaTrackKind kind, @Nullable String trackId) {
            tracks = tracks.stream().map(track -> track.kind() != kind ? track :
                    new MediaTrack(track.id(), kind, track.label(), track.language(), track.id().equals(trackId),
                            track.width(), track.height(), track.frameRate(), track.sampleRateHz(),
                            track.channelCount(), track.codec())).toList();
            callbacks.onTracksChanged(generation, tracks);
        }

        /// Suspends and restores the previous playback state.
        public void simulateBuffering(boolean value) {
            if (state.isTerminal() || state == MediaState.IDLE) return;
            if (value && state != MediaState.BUFFERING) {
                beforeBuffering = state;
                transition(MediaState.BUFFERING);
            } else if (!value && state == MediaState.BUFFERING) {
                transition(beforeBuffering);
            }
        }

        /// Fails the current source.
        public void simulateError(MediaError failure) {
            if (state == MediaState.CLOSED) return;
            state = MediaState.ERROR;
            callbacks.onError(generation, failure);
        }

        /// Injects a position notification without changing the clock.
        public void injectStaleCallback(long oldGeneration, Duration position) {
            callbacks.onPositionChanged(oldGeneration, position);
        }

        /// Injects an error notification without failing the session.
        public void injectStaleCallback(long oldGeneration, MediaError failure) {
            callbacks.onError(oldGeneration, failure);
        }

        /// Injects an end notification without changing playback.
        public void injectStaleCallback(long oldGeneration) {
            callbacks.onEnded(oldGeneration);
        }

        /// Disables manual advancement.
        @Override public void close() { state = MediaState.CLOSED; }
    }
}
