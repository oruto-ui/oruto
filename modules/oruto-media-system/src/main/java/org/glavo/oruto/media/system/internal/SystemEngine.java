package org.glavo.oruto.media.system.internal;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngine;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/// Serializes platform calls and ownership transitions on one native playback thread.
@NotNullByDefault
public abstract class SystemEngine implements MediaEngine {
    /// Worker identity for diagnostics.
    private static final AtomicLong IDS = new AtomicLong();
    /// Borrowed presentation target.
    protected final ExternalSurfaceChannel channel;
    /// Writer notifications.
    protected final MediaEngineCallbacks callbacks;
    /// Advertised platform features.
    private final MediaCapabilities capabilities;
    /// Queued commands from the UI and native notifications.
    private final ConcurrentLinkedQueue<Runnable> commands = new ConcurrentLinkedQueue<>();
    /// Signals synchronous retirement.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Single owner of the native playback graph.
    private final Thread worker;
    /// Active callback identity.
    protected long generation;
    /// Only the writer may change this value to suppress late frames.
    private volatile long requested;
    /// Temporary snapshot used for native URL-only APIs.
    private @Nullable Path file;
    /// Whether a graph is attached.
    private boolean loaded;
    /// Playback intent during buffering.
    protected boolean playing;
    /// Loop preference.
    protected boolean loop;
    /// Output gain.
    protected float volume;
    /// Audio suppression.
    protected boolean muted;
    /// Positive clock multiplier.
    protected float rate;
    /// Media duration in seconds.
    protected double duration;
    /// Whether initial metadata has been published.
    protected boolean ready;
    /// Whether this source failed.
    private boolean failed;
    /// Last published transport state.
    private MediaState state = MediaState.IDLE;

    /// Allocates the worker without publishing a partially constructed subclass.
    protected SystemEngine(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks,
                           MediaCapabilities capabilities) {
        this.channel = channel;
        this.callbacks = callbacks;
        this.capabilities = capabilities;
        loop = config.looping();
        volume = config.initialVolume();
        muted = config.muted();
        rate = config.initialPlaybackRate();
        worker = Thread.ofPlatform().daemon().name("oruto-system-media-" + IDS.incrementAndGet()).unstarted(this::run);
    }

    /// Starts the completed platform implementation.
    public final SystemEngine start() { worker.start(); return this; }

    /// Stable registry identity.
    @Override public final String backendId() { return "system"; }

    /// Features available from this platform.
    @Override public final MediaCapabilities capabilities() { return capabilities; }

    /// Schedules work without blocking the native caller.
    protected final void submit(Runnable task) {
        if (closed.get()) return;
        commands.add(task);
        LockSupport.unpark(worker);
    }

    /// Whether output still belongs to the current source.
    protected final boolean current() { return !closed.get() && generation == requested && !failed; }

    /// Runs native work only when requested or while a frame is due.
    private void run() {
        try {
            while (!closed.get()) {
                try {
                    @Nullable Runnable task;
                    while (!closed.get() && (task = commands.poll()) != null) task.run();
                    if (closed.get()) break;
                    if (loaded && current()) pump();
                } catch (RuntimeException failure) {
                    fail(MediaErrorCode.DECODE_FAILED, failure.toString());
                }
                if (failed && loaded) unload();
                if (closed.get() || !commands.isEmpty()) continue;
                if (loaded && current() && needsFrames()) LockSupport.parkNanos(10_000_000L);
                else LockSupport.park();
            }
        } finally {
            try {
                unload();
            } finally {
                shutdown();
                commands.clear();
            }
        }
    }

    /// Native sessions are retired before their temporary files.
    private void unload() {
        loaded = false;
        try {
            disposeSource();
        } finally {
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException error) {
                    file.toFile().deleteOnExit();
                }
                file = null;
            }
        }
    }

    /// Copies byte sources into a private file for APIs that consume URLs.
    private String url(MediaSource source) throws IOException {
        return switch (source) {
            case MediaSource.FileSource local -> local.path().toAbsolutePath().toUri().toASCIIString();
            case MediaSource.UriSource remote -> remote.uri().toASCIIString();
            case MediaSource.BytesSource bytes -> {
                String suffix = switch (bytes.mimeType()) {
                    case "audio/wav", "audio/x-wav" -> ".wav";
                    case "audio/mpeg" -> ".mp3";
                    case "video/webm" -> ".webm";
                    case "video/mp4" -> ".mp4";
                    case null, default -> ".bin";
                };
                file = Files.createTempFile("oruto-media-", suffix);
                Files.write(file, bytes.data());
                yield file.toUri().toASCIIString();
            }
        };
    }

    /// Replaces the graph and preserves live audio and rate settings.
    @Override public final void open(MediaSource source, long generation) {
        requested = generation;
        submit(() -> {
            unload();
            this.generation = generation;
            failed = playing = ready = false;
            duration = 0;
            state = MediaState.OPENING;
            if (!current()) return;
            try {
                load(url(source), source);
                loaded = true;
            } catch (IOException error) {
                fail(MediaErrorCode.IO_ERROR, error.toString());
            }
        });
    }

    /// Publishes a finite, nonnegative time.
    protected static Duration time(double seconds) {
        return Double.isFinite(seconds) && seconds > 0 ? Duration.ofNanos(Math.round(seconds * 1e9)) : Duration.ZERO;
    }

    /// Publishes the initial metadata once per source.
    protected final void prepared(double seconds, int width, int height, @Unmodifiable List<MediaTrack> tracks) {
        if (ready || !current()) return;
        duration = Double.isFinite(seconds) && seconds > 0 ? seconds : 0;
        ready = true;
        state = MediaState.READY;
        callbacks.onPrepared(generation, time(duration), new Size(width, height), tracks);
    }

    /// Suppresses duplicate and stale state changes.
    protected final void state(MediaState next) {
        if (!current() || next == state) return;
        state = next;
        if (next == MediaState.ENDED) {
            playing = false;
            callbacks.onEnded(generation);
        } else callbacks.onStateChanged(generation, next);
    }

    /// Terminates polling and reports one error.
    protected final void fail(MediaErrorCode code, String message) {
        if (!current()) return;
        failed = true;
        playing = false;
        callbacks.onError(generation, new MediaError(code, message, null));
    }

    /// Resumes the clock, seeking to the start after completion.
    @Override public final void play() {
        submit(() -> {
            if (!loaded || !current()) return;
            if (state == MediaState.ENDED) seek(0);
            playing = true;
            transport(true);
        });
    }

    /// Suspends frame requests.
    @Override public final void pause() {
        submit(() -> {
            playing = false;
            if (loaded && current()) {
                transport(false);
                state(MediaState.PAUSED);
            }
        });
    }

    /// Rewinds without replacing the graph.
    @Override public final void stop() {
        submit(() -> {
            playing = false;
            if (loaded && current()) {
                transport(false);
                seek(0);
                callbacks.onPositionChanged(generation, Duration.ZERO);
                state(MediaState.READY);
            }
        });
    }

    /// Sets an absolute playback position.
    @Override public final void seekTo(Duration target) {
        submit(() -> {
            if (loaded && current()) {
                seek(target.getSeconds() + target.getNano() * 1e-9);
                if (state == MediaState.ENDED) state(MediaState.PAUSED);
            }
        });
    }

    /// Changes normalized gain.
    @Override public final void setVolume(float value) { submit(() -> { volume = value; update(); }); }

    /// Silences audio without changing gain.
    @Override public final void setMuted(boolean value) { submit(() -> { muted = value; update(); }); }

    /// Changes the desired playback speed.
    @Override public final void setPlaybackRate(float value) { submit(() -> { rate = value; update(); }); }

    /// Controls end-of-stream restart.
    @Override public final void setLooping(boolean value) { submit(() -> { loop = value; update(); }); }

    /// Defers settings until a graph exists.
    private void update() { if (loaded && current()) settings(); }

    /// Selects a stream when the platform exposes alternatives.
    @Override public final void selectTrack(MediaTrackKind kind, @Nullable String id) {
        submit(() -> { if (ready && current()) select(kind, id); });
    }

    /// Optional platform stream selection.
    protected void select(MediaTrackKind kind, @Nullable String id) {}

    /// Opens a native playback graph.
    protected abstract void load(String url, MediaSource source);
    /// Applies current playback settings.
    protected abstract void settings();
    /// Resumes or suspends the native clock.
    protected abstract void transport(boolean active);
    /// Seeks in seconds.
    protected abstract void seek(double seconds);
    /// Drains events and any pending frame.
    protected abstract void pump();
    /// Whether the graph needs timed presentation work.
    protected boolean needsFrames() { return playing; }
    /// Releases the current graph, including any partially created objects.
    protected abstract void disposeSource();
    /// Balances thread-specific initialization.
    protected void shutdown() {}

    /// Waits for native shutdown, preserving caller interruption.
    @Override public final void close() {
        closed.set(true);
        LockSupport.unpark(worker);
        if (Thread.currentThread() == worker) return;
        boolean interrupted = false;
        while (worker.isAlive()) {
            try {
                worker.join();
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
