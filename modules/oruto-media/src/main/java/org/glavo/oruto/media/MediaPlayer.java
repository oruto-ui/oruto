package org.glavo.oruto.media;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.nativeview.NativeViewHandle;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/// Owns one engine and video surface. Create and read signals on the UI thread.
/// Void commands from other threads are posted to the same serial UI executor.
/// Close the player when its last view is no longer needed.
@NotNullByDefault
public final class MediaPlayer implements AutoCloseable {
    /// Preferences used to create this session.
    private final MediaPlayerConfig config;
    /// Writer that owns the reactive graph.
    private final Thread writer = Thread.currentThread();
    /// Serial dispatcher back to the writer.
    private final Executor uiExecutor;
    /// Stable frame mailbox across source changes.
    private final ExternalSurfaceChannel channel = new ExternalSurfaceChannel();
    /// A staged replacement can overlap the retiring view for one commit.
    private final CopyOnWriteArrayList<View> views = new CopyOnWriteArrayList<>();
    /// Native presentation follows the most recently attached live view.
    private final LinkedHashMap<VideoWidget, NativeViewHandle> nativeViews = new LinkedHashMap<>();
    /// Last revision before the current open, excluded from presentation.
    private long previousRevision;
    /// Platform used to adapt providers on every switch.
    private final @Nullable PlatformHost host;
    /// Ordered providers for the current selection.
    private @Unmodifiable List<MediaBackendProvider> candidateChain;
    /// Provider currently handling the source.
    private int activeChainIndex;
    /// Playback session, absent when unavailable.
    private @Nullable MediaEngine engine;
    /// Clock to restore before resuming a replacement engine.
    private @Nullable Duration pendingSeekOnPrepared;
    /// Current backend identity.
    private final Signal<String> backendId = Signal.of("");
    /// Current engine features.
    private final Signal<MediaCapabilities> capabilities = Signal.of(MediaCapabilities.NONE);
    /// Invalidates callbacks across source changes.
    private final AtomicLong generation = new AtomicLong();
    /// Rejects further commands and callbacks immediately on shutdown.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Playback requested during preparation or awaiting engine acknowledgement.
    private boolean playRequested;
    /// At most one pending delivery, tagged to prevent cross-source overwrites.
    private final AtomicReference<@Nullable Position> pendingPosition = new AtomicReference<>();

    /// A clock reading and its source identity.
    @NotNullByDefault
    private record Position(long generation, Duration value) {}

    /// Current playback state.
    private final Signal<MediaState> state = Signal.of(MediaState.IDLE);
    /// Most recently opened source.
    private final Signal<@Nullable MediaSource> source = Signal.of(null);
    /// Latest playback clock reading.
    private final Signal<Duration> position = Signal.of(Duration.ZERO);
    /// Total length, or zero when unknown.
    private final Signal<Duration> duration = Signal.of(Duration.ZERO);
    /// Buffered position.
    private final Signal<Duration> buffered = Signal.of(Duration.ZERO);
    /// Display dimensions, or zero before preparation.
    private final Signal<Size> videoSize = Signal.of(Size.ZERO);
    /// Current streams and selection flags.
    private final Signal<@Unmodifiable List<MediaTrack>> tracks = Signal.of(List.of());
    /// Failure for the current source, cleared on open.
    private final Signal<@Nullable MediaError> error = Signal.of(null);
    /// Audio volume before muting.
    private final FloatSignal volume;
    /// Whether audio is silenced.
    private final BooleanSignal muted;
    /// Playback speed multiplier.
    private final FloatSignal playbackRate;
    /// Whether playback restarts at the end.
    private final BooleanSignal looping;

    /// Creates a player with automatic backend selection and no platform host.
    public static MediaPlayer create(Executor uiExecutor) {
        return create(MediaPlayerConfig.DEFAULT, null, uiExecutor);
    }

    /// Creates a player on the UI thread. An unavailable provider is reported through the error signal.
    public static MediaPlayer create(MediaPlayerConfig config, @Nullable PlatformHost host, Executor uiExecutor) {
        return new MediaPlayer(config, host, uiExecutor);
    }

    /// Initializes the reactive controls before opening the engine.
    private MediaPlayer(MediaPlayerConfig config, @Nullable PlatformHost host, Executor uiExecutor) {
        this.config = Objects.requireNonNull(config);
        this.uiExecutor = Objects.requireNonNull(uiExecutor);
        volume = Signal.ofFloat(config.initialVolume());
        muted = Signal.ofBoolean(config.muted());
        playbackRate = Signal.ofFloat(config.initialPlaybackRate());
        looping = Signal.ofBoolean(config.looping());
        this.host = host;
        candidateChain = MediaBackendRegistry.selectChain(config, host);
        if (candidateChain.isEmpty()) unavailable();
        else replaceEngine(0);
    }

    /// Whether the active presentation surface advertises hardware planar YUV (`NV12`/`P010`) support.
    private volatile boolean prefersPlanarYUVOutput;
    /// Borrowed video output, closed by this player.
    public ExternalSurfaceChannel surfaceChannel() { return channel; }

    /// Updates planar YUV delivery eligibility based on the target surface's {@link PlaneCompositionCapability}.
    public void configurePlaneCapabilities(@Nullable PlaneCompositionCapability capability) {
        boolean enabled = capability != null
                && capability.capabilities().supportsAuxiliaryPlanes()
                && capability.capabilities().supportsYUV();
        prefersPlanarYUVOutput = enabled;
        @Nullable var active = engine;
        if (active != null) {
            active.setPreferPlanarYUV(enabled);
        }
    }

    /// Whether zero-copy planar YUV frame publication is currently enabled.
    public boolean prefersPlanarYUVOutput() {
        return prefersPlanarYUVOutput;
    }

    /// Publishes a planar YUV (`NV12`/`P010`) frame when hardware YUV planes are advertised,
    /// skipping {@code rgbaFallback} completely; otherwise publishes the fallback RGBA frame automatically.
    public long publishPlanarYUVFrame(PlaneBufferHandle.PlanarYUVBuffer buffer,
                                      @Nullable Supplier<@Nullable ExternalPixelFrame> rgbaFallback) {
        Objects.requireNonNull(buffer, "buffer");
        if (prefersPlanarYUVOutput) {
            return channel.submitPlanarYUV(buffer, rgbaFallback);
        }
        if (rgbaFallback == null) {
            return 0L;
        }
        @Nullable var fallback = rgbaFallback.get();
        if (fallback == null) {
            return 0L;
        }
        return channel.submitPixels(fallback.width(), fallback.height(), fallback.strideBytes(),
                fallback.format(), fallback.premultipliedAlpha(), fallback.pixels(), fallback.dirtyRects());
    }

    /// Optional platform presentation path.
    @Nullable NativeHostMediaEngine nativeHostEngine() {
        return engine instanceof NativeHostMediaEngine nativeEngine ? nativeEngine : null;
    }

    /// Transfers presentation before the previous mount retires.
    void attachNative(VideoWidget view, NativeViewHandle handle) {
        nativeViews.put(view, handle);
        activateNativeView();
    }

    /// A retiring view cannot disconnect its replacement.
    void detachNative(VideoWidget view) {
        if (nativeViews.isEmpty()) return;
        boolean active = nativeViews.lastEntry().getKey() == view;
        nativeViews.remove(view);
        if (active && !isClosed()) {
            Objects.requireNonNull(nativeHostEngine()).detach();
            activateNativeView();
        }
    }

    /// Restores the previous live view if the newest mount is rolled back.
    private void activateNativeView() {
        if (nativeViews.isEmpty()) return;
        var owner = nativeViews.lastEntry();
        var nativeEngine = Objects.requireNonNull(nativeHostEngine());
        nativeEngine.setFit(owner.getKey().fit());
        nativeEngine.attach(owner.getValue());
    }

    /// Applies fit changes only to the view presenting this source.
    void updateNativeFit(VideoWidget view) {
        if (!isClosed() && !nativeViews.isEmpty() && nativeViews.lastEntry().getKey() == view) {
            Objects.requireNonNull(nativeHostEngine()).setFit(view.fit());
        }
    }

    /// Per-mount notification with one shared resolver registration per window.
    @NotNullByDefault
    private record View(@Nullable WindowHostSession host, Runnable unregister, Runnable repaint,
                        Runnable detachNative, Runnable attachNative) {}

    /// Shares the single producer listener across overlapping mounts on this writer.
    Runnable attach(@Nullable WindowHostSession host, Runnable repaint, Runnable detachNative, Runnable attachNative) {
        // Keep the channel registered across engine changes, even while a native child is presenting.
        Runnable unregister = views.stream().filter(view -> view.host == host).findFirst()
                .map(View::unregister).orElseGet(() -> host == null ? () -> {} : host.registerExternalSurface(channel));
        var view = new View(host, unregister, repaint, detachNative, attachNative);
        views.add(view);
        if (views.size() == 1 && !isClosed()) {
            channel.setFrameAvailableListener(() -> {
                for (var mount : views) mount.repaint.run();
            });
        }
        return () -> {
            views.remove(view);
            if (views.isEmpty() && !isClosed()) channel.setFrameAvailableListener(null);
            if (views.stream().noneMatch(other -> other.host == host)) unregister.run();
        };
    }

    /// Pauses only if no replacement view has taken over presentation.
    void pauseIfHidden() {
        if (views.isEmpty() && !isClosed() && state.peek() == MediaState.PLAYING) pause();
    }

    /// Latest revision belonging to this source, or zero while waiting for its first frame.
    long frameRevision() {
        long revision = channel.viewRevision();
        return closed.get() || revision <= previousRevision ? 0 : revision;
    }

    /// Whether shutdown has been requested.
    public boolean isClosed() { return closed.get(); }

    /// Original session preferences.
    public MediaPlayerConfig config() { return config; }

    /// Stable provider identifier, or an empty string when unavailable.
    public String backendId() { return backendId.peek(); }

    /// Tracks automatic fallback and explicit switches.
    public ReadableSignal<String> backendIdSignal() { return backendId; }

    /// Session features, empty when unavailable.
    public MediaCapabilities capabilities() { return capabilities.peek(); }

    /// Features of the currently selected engine.
    public ReadableSignal<MediaCapabilities> capabilitiesSignal() { return capabilities; }

    /// Current playback state.
    public ReadableSignal<MediaState> state() { return state; }

    /// Most recently opened source.
    public ReadableSignal<@Nullable MediaSource> source() { return source; }

    /// Latest playback clock reading.
    public ReadableSignal<Duration> position() { return position; }

    /// Total length, or zero when unknown.
    public ReadableSignal<Duration> duration() { return duration; }

    /// Buffered position.
    public ReadableSignal<Duration> buffered() { return buffered; }

    /// Display dimensions, or zero before preparation.
    public ReadableSignal<Size> videoSize() { return videoSize; }

    /// Current streams and selection flags.
    public ReadableSignal<@Unmodifiable List<MediaTrack>> tracks() { return tracks; }

    /// Failure for the current source, cleared on open.
    public ReadableSignal<@Nullable MediaError> error() { return error; }

    /// Audio volume before muting.
    public ReadableFloatSignal volume() { return volume; }

    /// Whether audio is silenced.
    public ReadableBooleanSignal muted() { return muted; }

    /// Playback speed multiplier.
    public ReadableFloatSignal playbackRate() { return playbackRate; }

    /// Whether playback restarts at the end.
    public ReadableBooleanSignal looping() { return looping; }

    /// Runs synchronous UI commands immediately and queues foreign commands in submission order.
    private void command(Runnable action) {
        if (closed.get()) throw new IllegalStateException("MediaPlayer is closed");
        if (Thread.currentThread() == writer) action.run();
        else uiExecutor.execute(() -> {
            if (!closed.get()) action.run();
        });
    }

    /// Switches on the UI thread. Null restores automatic discovery. Unavailable choices leave playback intact.
    public boolean switchBackend(@Nullable String backendId) {
        checkSwitch();
        if (backendId == null) return switchTo(MediaBackendRegistry.available(host));
        for (var provider : candidateChain) {
            if (provider.id().equals(backendId)) return switchBackend(provider);
        }
        return switchTo(MediaBackendRegistry.available(host).stream()
                .filter(provider -> provider.id().equals(backendId)).limit(1).toList());
    }

    /// Pins a provider on the UI thread, reopening the source at its current position.
    public boolean switchBackend(MediaBackendProvider targetProvider) {
        checkSwitch();
        if (!targetProvider.isAvailable(host)) return false;
        return switchTo(List.of(targetProvider.forHost(host)));
    }

    /// Synchronous selection must run on the reactive writer.
    private void checkSwitch() {
        if (closed.get()) throw new IllegalStateException("MediaPlayer is closed");
        if (Thread.currentThread() != writer) throw new IllegalStateException("Backend switching requires the UI thread");
    }

    /// Replaces the chain only after successful selection.
    private boolean switchTo(@Unmodifiable List<MediaBackendProvider> targets) {
        if (targets.isEmpty()) return false;
        candidateChain = targets;
        reopen(source.peek(), 0, true, position.peek(), state.peek().isActive() || playRequested);
        return true;
    }

    /// Disconnects native children before retiring the old engine and restores live controls before attachment.
    private void replaceEngine(int index) {
        if (nativeHostEngine() != null) {
            for (var view : views) view.detachNative.run();
        }
        if (engine != null) engine.close();
        previousRevision = channel.viewRevision();
        activeChainIndex = index;
        var next = candidateChain.get(index).create(config, channel, new Callbacks(), host);
        engine = next;
        next.setVolume(volume.peek());
        next.setMuted(muted.peek());
        next.setPlaybackRate(playbackRate.peek());
        next.setLooping(looping.peek());
        if (next instanceof NativeHostMediaEngine) {
            for (var view : views) view.attachNative.run();
        }
        backendId.set(next.backendId());
        capabilities.set(next.capabilities());
    }

    /// Replaces the current source and retries the preferred provider first.
    public void open(MediaSource value) {
        Objects.requireNonNull(value);
        command(() -> reopen(value, 0, activeChainIndex != 0, null, config.autoPlay()));
    }

    /// Invalidates pending work and publishes the new source and backend as a single change.
    private void reopen(@Nullable MediaSource value, int index, boolean replace, @Nullable Duration restore,
                        boolean resume) {
        long gen = generation.incrementAndGet();
        pendingPosition.set(null);
        previousRevision = channel.viewRevision();
        pendingSeekOnPrepared = value == null ? null : restore;
        playRequested = value != null && resume;
        Signal.batch(() -> {
            if (replace) replaceEngine(index);
            source.set(value);
            state.set(value == null ? MediaState.IDLE : MediaState.OPENING);
            error.set(null);
            position.set(restore == null ? Duration.ZERO : restore);
            duration.set(Duration.ZERO);
            buffered.set(Duration.ZERO);
            videoSize.set(Size.ZERO);
            tracks.set(List.of());
        });
        if (value != null && current(gen)) openOnCurrentEngine(value, gen);
    }

    /// Preserves immediate browser playback requests except when a seek must precede them.
    private void openOnCurrentEngine(MediaSource value, long gen) {
        if (engine == null) {
            unavailable();
        } else if (!candidateChain.get(activeChainIndex).supportsSource(value)) {
            engine.stop();
            if (current(gen)) sourceFailed(new MediaError(MediaErrorCode.UNSUPPORTED_SOURCE, "Unsupported media source", null));
        } else {
            boolean immediate = nativeHostEngine() != null && pendingSeekOnPrepared == null;
            engine.open(value, gen);
            if (immediate && current(gen) && playRequested) engine.play();
        }
    }

    /// Only unsupported input triggers another attempt. Other errors retain their diagnostics.
    private void sourceFailed(MediaError failure) {
        boolean unsupported = failure.code() == MediaErrorCode.UNSUPPORTED_SOURCE
                || failure.code() == MediaErrorCode.UNSUPPORTED_FORMAT;
        if (unsupported && activeChainIndex + 1 < candidateChain.size()) {
            reopen(source.peek(), activeChainIndex + 1, true, pendingSeekOnPrepared,
                    playRequested || state.peek().isActive());
        } else {
            fail(failure);
        }
    }

    /// Starts playback, remembering requests made before preparation completes.
    public void play() {
        command(() -> {
            if (engine == null || source.peek() == null || state.peek().isTerminal()) return;
            playRequested = true;
            if (pendingSeekOnPrepared == null && (state.peek() != MediaState.OPENING || nativeHostEngine() != null)) {
                engine.play();
            }
        });
    }

    /// Pauses playback or cancels an outstanding start request.
    public void pause() {
        command(() -> {
            boolean started = state.peek().isActive() || playRequested
                    && (state.peek() != MediaState.OPENING || nativeHostEngine() != null);
            playRequested = false;
            if (started && engine != null) engine.pause();
        });
    }

    /// Toggles playback, including the outstanding intent during preparation.
    public void togglePlayPause() {
        command(() -> {
            if (state.peek().isActive() || playRequested) pause();
            else play();
        });
    }

    /// Cancels playback and resets the clock.
    public void stop() {
        command(() -> {
            playRequested = false;
            pendingSeekOnPrepared = null;
            if (engine != null && source.peek() != null && !state.peek().isTerminal()) engine.stop();
        });
    }

    /// Seeks to a nonnegative position, capped by the known duration.
    public void seekTo(Duration target) {
        Objects.requireNonNull(target);
        command(() -> {
            if (engine == null || source.peek() == null || state.peek().isTerminal()) return;
            if (pendingSeekOnPrepared != null) {
                pendingSeekOnPrepared = target.isNegative() ? Duration.ZERO : target;
                return;
            }
            var limit = duration.peek();
            engine.seekTo(target.isNegative() ? Duration.ZERO
                    : limit.isPositive() && target.compareTo(limit) > 0 ? limit : target);
        });
    }

    /// Synchronously steps a paused stream on the UI thread, returning false if unsupported.
    public boolean stepFrame(int deltaFrames) {
        if (closed.get()) throw new IllegalStateException("MediaPlayer is closed");
        if (Thread.currentThread() != writer) throw new IllegalStateException("Frame stepping requires the UI thread");
        return engine != null && state.peek() == MediaState.PAUSED && engine.stepFrame(deltaFrames);
    }

    /// Sets audio volume, clamped to the unit interval.
    public void volume(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid volume");
        float next = Math.clamp(value, 0f, 1f);
        command(() -> {
            if (engine != null) engine.setVolume(next);
            volume.set(next);
        });
    }

    /// Silences audio without changing the volume.
    public void muted(boolean value) {
        command(() -> {
            if (engine != null) engine.setMuted(value);
            muted.set(value);
        });
    }

    /// Sets a finite positive playback speed multiplier.
    public void playbackRate(float value) {
        MediaPlayerConfig.checkRate(value);
        command(() -> {
            if (engine != null) engine.setPlaybackRate(value);
            playbackRate.set(value);
        });
    }

    /// Enables or disables automatic restart.
    public void looping(boolean value) {
        command(() -> {
            if (engine != null) engine.setLooping(value);
            looping.set(value);
        });
    }

    /// Selects a stream by identifier, or disables that stream kind with null.
    public void selectTrack(MediaTrackKind kind, @Nullable String trackId) {
        Objects.requireNonNull(kind);
        command(() -> {
            if (engine != null && source.peek() != null && !state.peek().isTerminal()) engine.selectTrack(kind, trackId);
        });
    }

    /// Publishes a missing-provider diagnostic without throwing.
    private void unavailable() {
        fail(new MediaError(MediaErrorCode.BACKEND_UNAVAILABLE, "No available media backend", null));
    }

    /// Publishes failure and diagnostics together.
    private void fail(MediaError failure) {
        playRequested = false;
        Signal.batch(() -> {
            error.set(failure);
            state.set(MediaState.ERROR);
        });
    }

    /// Checks source identity without touching writer-owned signals.
    private boolean current(long gen) {
        return !closed.get() && generation.get() == gen;
    }

    /// Marshals backend events and drops notifications overtaken by another open or close.
    @NotNullByDefault
    private final class Callbacks implements MediaEngineCallbacks {
        /// Rechecks on delivery because the writer can replace the source while work is queued.
        private void post(long gen, Runnable task) {
            if (current(gen)) uiExecutor.execute(() -> {
                if (current(gen) && !state.peek().isTerminal()) task.run();
            });
        }

        /// Updates playback state.
        @Override public void onStateChanged(long gen, MediaState value) {
            post(gen, () -> {
                if (value == MediaState.PLAYING) playRequested = false;
                state.set(value);
            });
        }

        /// Publishes complete metadata before acting on playback intent.
        @Override public void onPrepared(long gen, Duration length, Size size, @Unmodifiable List<MediaTrack> streams) {
            post(gen, () -> {
                Signal.batch(() -> {
                    duration.set(length);
                    videoSize.set(size);
                    tracks.set(List.copyOf(streams));
                    state.set(MediaState.READY);
                });
                if (!current(gen) || engine == null) return;
                @Nullable var restore = pendingSeekOnPrepared;
                pendingSeekOnPrepared = null;
                if (restore != null && restore.isPositive()) seekTo(restore);
                if (current(gen) && playRequested && (restore != null || nativeHostEngine() == null)) engine.play();
            });
        }

        /// Only the transition from empty to pending posts a delivery.
        @Override public void onPositionChanged(long gen, Duration value) {
            if (!current(gen)) return;
            var next = new Position(gen, value);
            @Nullable Position previous;
            do {
                previous = pendingPosition.get();
                if (!current(gen)) return;
            } while (!pendingPosition.compareAndSet(previous, next));
            if (previous == null) uiExecutor.execute(() -> {
                @Nullable var latest = pendingPosition.getAndSet(null);
                if (latest != null && current(latest.generation()) && !state.peek().isTerminal()) {
                    position.set(latest.value());
                }
            });
        }

        /// Updates the buffered extent.
        @Override public void onBufferedChanged(long gen, Duration value) {
            post(gen, () -> buffered.set(value));
        }

        /// Updates intrinsic video dimensions.
        @Override public void onVideoSizeChanged(long gen, Size value) {
            post(gen, () -> videoSize.set(value));
        }

        /// Replaces the exposed stream snapshot.
        @Override public void onTracksChanged(long gen, @Unmodifiable List<MediaTrack> value) {
            post(gen, () -> tracks.set(List.copyOf(value)));
        }

        /// Reports end of stream.
        @Override public void onEnded(long gen) {
            post(gen, () -> {
                playRequested = false;
                state.set(MediaState.ENDED);
            });
        }

        /// Reports a source failure.
        @Override public void onError(long gen, MediaError failure) {
            post(gen, () -> sourceFailed(failure));
        }
    }

    /// Invalidates notifications immediately and releases engine and surface once on the writer.
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        generation.incrementAndGet();
        pendingPosition.set(null);
        if (Thread.currentThread() == writer) shutdown();
        else uiExecutor.execute(this::shutdown);
    }

    /// Completes shutdown even if backend cleanup fails.
    private void shutdown() {
        try (channel) {
            if (engine != null) engine.close();
        } finally {
            state.set(MediaState.CLOSED);
        }
    }
}
