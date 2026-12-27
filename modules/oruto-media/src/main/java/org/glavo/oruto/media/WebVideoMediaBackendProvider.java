package org.glavo.oruto.media;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.nativeview.*;
import org.jetbrains.annotations.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/// Browser-native decoding and presentation for Web and WebAssembly hosts.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebVideoMediaBackendProvider implements MediaBackendProvider {
    /// Browser playback features, subject to codec and device availability.
    private static final MediaCapabilities FEATURES =
            new MediaCapabilities(true, false, true, true, true, true, false);
    /// Only the JVM server can publish a local path.
    private final boolean wasm;

    /// Service discovery entry point.
    public WebVideoMediaBackendProvider() { this(false); }

    /// Binds file support without changing a shared provider.
    private WebVideoMediaBackendProvider(boolean wasm) { this.wasm = wasm; }

    /// Browser-native player identifier.
    @Override public String id() { return "web-video"; }

    /// Prefer browser decoding on compatible hosts.
    @Override public int priority() { return 100; }

    /// Native video and audio capabilities.
    @Override public MediaCapabilities capabilities() { return FEATURES; }

    /// Requires a browser DOM host.
    @Override public boolean isAvailable(@Nullable PlatformHost host) {
        return host != null && (host.name().equals("web") || host.name().equals("wasm"));
    }

    /// Restricts local files to server-backed sessions.
    @Override public MediaBackendProvider forHost(@Nullable PlatformHost host) {
        boolean browserOnly = host != null && host.name().equals("wasm");
        return browserOnly == wasm ? this : new WebVideoMediaBackendProvider(browserOnly);
    }

    /// Browser media elements cannot attach custom request headers.
    @Override public boolean supportsSource(MediaSource source) {
        return switch (source) {
            case MediaSource.FileSource ignored -> !wasm;
            case MediaSource.BytesSource ignored -> true;
            case MediaSource.UriSource url -> {
                @Nullable var scheme = url.uri().getScheme();
                yield url.headers().isEmpty() && (scheme == null || switch (scheme.toLowerCase(Locale.ROOT)) {
                    case "http", "https", "blob", "data" -> true;
                    default -> false;
                });
            }
        };
    }

    /// Creates a controller that can receive commands before its first mount.
    @Override public NativeHostMediaEngine create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                                                  MediaEngineCallbacks callbacks, @Nullable PlatformHost host) {
        return new Engine(config, callbacks);
    }

    /// Retains the latest intent across DOM replacement. All slot operations run on the platform thread.
    @NotNullByDefault
    private static final class Engine implements NativeHostMediaEngine, WebVideoEventListener {
        /// Player event sink.
        private final MediaEngineCallbacks callbacks;
        /// Live interactive slot, absent for mirrors.
        private @Nullable WebVideoSlotCapability slot;
        /// Source retained for a future attachment or restart.
        private @Nullable MediaSource source;
        /// Source identity echoed by the browser.
        private long generation;
        /// Whether the slot has a live URL.
        private boolean loaded;
        /// A stopped source stays unpublished across remounts until play is requested.
        private boolean stopped;
        /// Initial metadata has already reached the player.
        private boolean prepared;
        /// Playback should resume when attached.
        private boolean playing;
        /// Last known or requested playback position.
        private double seconds;
        /// Unmuted gain.
        private float volume;
        /// Audio suppression.
        private boolean muted;
        /// Requested speed.
        private float rate;
        /// Automatic restart policy.
        private boolean looping;
        /// Native object fit.
        private String fit = "contain";
        /// Whether the application explicitly selected or disabled captions.
        private boolean captionsConfigured;
        /// Selected subtitle identifier.
        private @Nullable String captions;

        /// Starts detached with the configured controls.
        Engine(MediaPlayerConfig config, MediaEngineCallbacks callbacks) {
            this.callbacks = callbacks;
            volume = config.initialVolume();
            muted = config.muted();
            rate = config.initialPlaybackRate();
            looping = config.looping();
        }

        /// Provider identity.
        @Override public String backendId() { return "web-video"; }

        /// Native session features.
        @Override public MediaCapabilities capabilities() { return FEATURES; }

        /// Applies controls before loading, particularly mute for browser autoplay policy.
        @Override public void attach(NativeViewHandle handle) {
            detach();
            slot = handle.queryCapability(WebVideoSlotCapability.class);
            if (slot == null) return;
            slot.setEventListener(this);
            slot.setObjectFit(fit);
            slot.setVolume(volume);
            slot.setMuted(muted);
            slot.setPlaybackRate(rate);
            slot.setLooping(looping);
            load();
        }

        /// Replays one source and the latest clock, track and playback requests.
        private void load() {
            if (slot == null || source == null || loaded || stopped) return;
            loaded = true;
            switch (source) {
                case MediaSource.UriSource url -> slot.openUrl(generation, url.uri().toString());
                case MediaSource.BytesSource bytes -> slot.openBytes(generation, bytes.data(), bytes.mimeType());
                case MediaSource.FileSource file -> slot.openFile(generation, file.path(), null);
            }
            if (seconds > 0) slot.seekToSeconds(seconds);
            if (captionsConfigured) slot.selectTrack("SUBTITLE", captions);
            if (playing) slot.play();
        }

        /// Stops delivery from the previous element.
        @Override public void detach() {
            @Nullable var previous = slot;
            slot = null;
            boolean release = loaded;
            loaded = false;
            if (previous != null) {
                try {
                    previous.setEventListener(null);
                } finally {
                    if (release) previous.stop();
                }
            }
        }

        /// Fits the element without changing playback.
        @Override public void setFit(ImageFit value) {
            fit = value.name().toLowerCase(Locale.ROOT);
            if (slot != null) slot.setObjectFit(fit);
        }

        /// New sources start at zero without inheriting the previous stream selection.
        @Override public void open(MediaSource value, long gen) {
            source = value;
            generation = gen;
            seconds = 0;
            playing = loaded = stopped = prepared = captionsConfigured = false;
            captions = null;
            load();
        }

        /// Requests playback, reopening a stopped source if necessary.
        @Override public void play() {
            playing = true;
            stopped = false;
            if (!loaded) load();
            else if (slot != null) slot.play();
        }

        /// Detached playback has no DOM event to acknowledge a pause.
        @Override public void pause() {
            playing = false;
            if (slot != null && loaded) slot.pause();
            else callbacks.onStateChanged(generation, MediaState.PAUSED);
        }

        /// Releases the current URL and rewinds the retained source.
        @Override public void stop() {
            playing = loaded = false;
            stopped = true;
            seconds = 0;
            if (slot != null) slot.stop();
            callbacks.onPositionChanged(generation, Duration.ZERO);
            callbacks.onStateChanged(generation, MediaState.READY);
        }

        /// Sets the initial or live playback clock.
        @Override public void seekTo(Duration position) {
            seconds = position.getSeconds() + position.getNano() / 1_000_000_000d;
            if (slot != null && loaded) slot.seekToSeconds(seconds);
        }

        /// Remembers gain across mounts.
        @Override public void setVolume(float value) {
            volume = value;
            if (slot != null) slot.setVolume(value);
        }

        /// Remembers mute across mounts.
        @Override public void setMuted(boolean value) {
            muted = value;
            if (slot != null) slot.setMuted(value);
        }

        /// Remembers speed across mounts.
        @Override public void setPlaybackRate(float value) {
            rate = value;
            if (slot != null) slot.setPlaybackRate(value);
        }

        /// Remembers looping across mounts.
        @Override public void setLooping(boolean value) {
            looping = value;
            if (slot != null) slot.setLooping(value);
        }

        /// Browser text tracks support one visible subtitle at a time.
        @Override public void selectTrack(MediaTrackKind kind, @Nullable String id) {
            if (kind != MediaTrackKind.SUBTITLE) return;
            captionsConfigured = true;
            captions = id;
            if (slot != null && loaded) slot.selectTrack(kind.name(), id);
        }

        /// Releases the browser resource even when the view remains mounted.
        @Override public void close() {
            source = null;
            detach();
        }

        /// Unknown or live durations have no finite length.
        private static Duration time(double value) {
            return value > 0 && Double.isFinite(value) ? Duration.ofNanos(Math.round(value * 1e9)) : Duration.ZERO;
        }

        /// Converts browser metadata without exposing unrecognized track types.
        private static @Unmodifiable List<MediaTrack> tracks(@Unmodifiable List<WebVideoTrackInfo> values) {
            var result = new ArrayList<MediaTrack>();
            for (var track : values) {
                if (track.id().isEmpty()) continue;
                @Nullable var kind = switch (track.kind().toUpperCase(Locale.ROOT)) {
                    case "SUBTITLE", "SUBTITLES", "CAPTIONS", "TEXT" -> MediaTrackKind.SUBTITLE;
                    case "VIDEO" -> MediaTrackKind.VIDEO;
                    case "AUDIO" -> MediaTrackKind.AUDIO;
                    default -> null;
                };
                if (kind != null) result.add(new MediaTrack(track.id(), kind, track.label(), track.language(),
                        track.selected(), 0, 0, 0, 0, 0, null));
            }
            return List.copyOf(result);
        }

        /// Late tabs and remounts must not reset an already playing session to ready.
        @Override public void onPrepared(long gen, double duration, int width, int height,
                                         @Unmodifiable List<WebVideoTrackInfo> values) {
            if (gen != generation || !loaded || prepared) return;
            prepared = true;
            callbacks.onPrepared(gen, time(duration), new Size(width, height), tracks(values));
        }

        /// Accepts only browser playback transitions.
        @Override public void onState(long gen, String value) {
            if (gen != generation || !loaded) return;
            switch (value) {
                case "PLAYING" -> playing = true;
                case "PAUSED", "READY" -> playing = false;
                case "BUFFERING" -> {}
                default -> { return; }
            }
            callbacks.onStateChanged(gen, MediaState.valueOf(value));
        }

        /// Keeps a resume position for replacement slots.
        @Override public void onPosition(long gen, double value) {
            if (gen != generation || !loaded || !Double.isFinite(value) || value < 0) return;
            seconds = value;
            callbacks.onPositionChanged(gen, time(value));
        }

        /// Updates buffered time.
        @Override public void onBuffered(long gen, double value) {
            if (loaded) callbacks.onBufferedChanged(gen, time(value));
        }

        /// Updates intrinsic size after a stream change.
        @Override public void onVideoSize(long gen, int width, int height) {
            if (loaded && gen == generation) callbacks.onVideoSizeChanged(gen, new Size(width, height));
        }

        /// Publishes subtitle changes.
        @Override public void onTracks(long gen, @Unmodifiable List<WebVideoTrackInfo> values) {
            if (loaded && gen == generation) callbacks.onTracksChanged(gen, tracks(values));
        }

        /// Clears resume intent on completion.
        @Override public void onEnded(long gen) {
            if (gen != generation || !loaded) return;
            playing = false;
            callbacks.onEnded(gen);
        }

        /// Maps unknown browser failures to an internal diagnostic.
        @Override public void onError(long gen, String code, String message) {
            if (gen != generation || !loaded) return;
            playing = false;
            MediaErrorCode category;
            try {
                category = MediaErrorCode.valueOf(code);
            } catch (IllegalArgumentException unknown) {
                category = MediaErrorCode.INTERNAL;
            }
            callbacks.onError(gen, new MediaError(category, message, null));
        }
    }
}
