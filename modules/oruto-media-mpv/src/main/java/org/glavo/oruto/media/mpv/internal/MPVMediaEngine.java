package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.mpv.MPVBackendOptions;
import org.glavo.oruto.media.spi.MediaEngine;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.mpv.internal.MPVNativeABI.NOTIFY;
import static org.glavo.oruto.media.mpv.internal.MPVLayout.HOST;

/// One reusable libmpv client. Only the worker drains events and renders video.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MPVMediaEngine implements MediaEngine {
    /// Unique names allow individual workers to be identified in diagnostics.
    private static final AtomicLong IDS = new AtomicLong();
    /// Upcall stubs must outlive all native callbacks.
    private final Arena lifetime = Arena.ofShared();
    /// Native playback session.
    private final MPVClient client;
    /// Shared downcalls.
    private final MPVBindings api;
    /// Player configuration for the software output.
    private final MPVBackendOptions options;
    /// Actual session capabilities.
    private final MediaCapabilities capabilities;
    /// Borrowed output surface.
    private final ExternalSurfaceChannel channel;
    /// Notifications to the player.
    private final MediaEngineCallbacks callbacks;
    /// Protocol retained through shutdown.
    private final MPVStreams streams;
    /// Context freed before destroying the client.
    private MemorySegment context = NULL;
    /// Consumer of both native notifications.
    private final Thread worker;
    /// Initial drain also handles events queued before callback registration.
    private final AtomicBoolean eventPending = new AtomicBoolean(true);
    /// Coalesces render notifications.
    private final AtomicBoolean framePending = new AtomicBoolean();
    /// Requests worker shutdown.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// A synchronous callback on the worker cannot join its own thread.
    private boolean closeOnExit;
    /// Serializes source replacement with load submission and frame publication.
    private final Object sourceLock = new Object();
    /// The only source permitted to publish.
    private volatile @Nullable MPVPlayback current;
    /// Unique command ID block even when restarting the same generation.
    private long serial;
    /// Last source for restart after stop.
    private @Nullable MediaSource source;
    /// Last generation for restart after stop.
    private long generation;
    /// Loop preference retained across loads.
    private boolean looping;

    /// Starts a paused client with no source.
    public MPVMediaEngine(MPVLibrary library, MPVBackendOptions options, MediaPlayerConfig config,
                          ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks) {
        this.options = options;
        this.channel = channel;
        this.callbacks = callbacks;
        api = library.api;
        looping = config.looping();
        capabilities = new MediaCapabilities(options.hardwareDecoding() && config.hardwareDecoding(),
                false, true, true, true, true, true);
        worker = Thread.ofPlatform().daemon().name("oruto-mpv-worker-" + IDS.incrementAndGet()).unstarted(this::run);
        client = new MPVClient(api);
        try {
            configure(config);
            client.initialize();
            streams = new MPVStreams(client, lifetime);
            var params = lifetime.allocate(2L * HOST.parameterSize(), HOST.pointerBytes());
            HOST.parameter(params, 0, 1, lifetime.allocateFrom("sw"));
            var out = lifetime.allocate(ADDRESS);
            client.check(api.createContext(out, client.handle, params), "Create software render context");
            context = out.get(ADDRESS, 0);
            MPVPlayback.observe(client);
            listen();
            worker.start();
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    /// Disables standalone UI, scripts and user configuration.
    private void configure(MediaPlayerConfig config) {
        client.option("vo", "libmpv");
        client.option("vid", "auto");
        client.option("keep-open", "yes");
        client.option("idle", "yes");
        client.option("pause", "yes");
        client.option("input-default-bindings", "no");
        client.option("input-vo-keyboard", "no");
        client.option("osc", "no");
        client.option("osd-level", "0");
        client.option("terminal", "no");
        client.option("config", "no");
        client.option("load-scripts", "no");
        client.option("ytdl", "no");
        client.option("hwdec", config.hardwareDecoding() && options.hardwareDecoding() ? "auto-copy" : "no");
        client.option("volume", Float.toString(config.initialVolume() * 100));
        client.option("mute", config.muted() ? "yes" : "no");
        client.option("speed", Float.toString(config.initialPlaybackRate()));
        client.option("loop-file", looping ? "inf" : "no");
        options.extraMPVOptions().forEach(client::option);
    }

    /// Registers stable stubs before the worker starts.
    private void listen() {
        try {
            var lookup = MethodHandles.lookup();
            var linker = Linker.nativeLinker();
            var descriptor = NOTIFY.descriptor;
            var events = lookup.findVirtual(MPVMediaEngine.class, "wake", descriptor.toMethodType());
            var frames = lookup.findVirtual(MPVMediaEngine.class, "update", descriptor.toMethodType());
            api.wakeup(client.handle, linker.upcallStub(events.bindTo(this), descriptor, lifetime), NULL);
            api.onUpdate(context, linker.upcallStub(frames.bindTo(this), descriptor, lifetime), NULL);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    /// Native notification only. Calling mpv here could deadlock the client.
    private void wake(MemorySegment opaque) {
        try {
            eventPending.set(true);
            LockSupport.unpark(worker);
        } catch (Throwable ignored) {
            // Never unwind through native code.
        }
    }

    /// Schedules rendering outside mpv's internal locks.
    private void update(MemorySegment opaque) {
        try {
            framePending.set(true);
            LockSupport.unpark(worker);
        } catch (Throwable ignored) {
            // Never unwind through native code.
        }
    }

    /// Drains work to exhaustion and parks indefinitely between notifications.
    private void run() {
        try (var renderer = new MPVRenderer(client, context, options, lifetime)) {
            while (!closed.get()) {
                try {
                    if (eventPending.getAndSet(false)) drain();
                    if (closed.get()) break;
                    @Nullable var playback = current;
                    if (framePending.getAndSet(false) && (api.update(context) & 1L) != 0 && playback != null) {
                        playback.redraw = true;
                    }
                    if (playback != null && playback.redraw && playback.prepared
                            && playback.width > 0 && playback.height > 0) {
                        playback.redraw = false;
                        renderer.render(playback.width, playback.height);
                        synchronized (sourceLock) {
                            if (current == playback && !closed.get()) renderer.publish(channel);
                        }
                    }
                } catch (RuntimeException error) {
                    @Nullable var playback = current;
                    if (playback != null) playback.fail(new MediaError(MediaErrorCode.INTERNAL, error.toString(), error));
                }
                if (!closed.get() && !eventPending.get() && !framePending.get()) LockSupport.park();
            }
        } finally {
            if (closeOnExit) release();
        }
    }

    /// Borrows each event only until the next wait_event call.
    private void drain() {
        while (!closed.get()) {
            var event = api.waitEvent(client.handle, 0).reinterpret(HOST.eventData() + HOST.pointerBytes());
            int type = event.get(JAVA_INT, 0);
            if (type == 0) break;
            @Nullable var playback = current;
            if (playback == null) continue;
            if (type == 5) {
                synchronized (sourceLock) {
                    if (current == playback) playback.event(type, event);
                }
            } else {
                playback.event(type, event);
            }
        }
    }

    /// Stable provider identity.
    @Override public String backendId() { return "mpv"; }

    /// Features enabled for this player.
    @Override public MediaCapabilities capabilities() { return capabilities; }

    /// Places a stop barrier before each load to disambiguate untagged file events.
    @Override public void open(MediaSource source, long generation) {
        String headers = source instanceof MediaSource.URISource uri ? headers(uri.headers()) : "";
        synchronized (sourceLock) {
            current = null;
            this.source = source;
            this.generation = generation;
            streams.clear();
            String url = switch (source) {
                case MediaSource.FileSource file -> file.path().toAbsolutePath().toString();
                case MediaSource.URISource uri -> uri.uri().toASCIIString();
                case MediaSource.BytesSource bytes -> streams.register(generation, bytes.data());
            };
            client.set("pause", "yes");
            client.set("http-header-fields", headers);
            long base = ++serial << 8;
            current = new MPVPlayback(client, callbacks, generation, base, url, looping);
            client.check(client.command(base, "stop"), "Replace source");
        }
    }

    /// Escapes mpv's comma-separated string list and rejects line injection.
    private static String headers(@Unmodifiable Map<String, String> fields) {
        var result = new StringJoiner(",");
        fields.forEach((key, value) -> {
            if (!key.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]+") || value.indexOf('\r') >= 0
                    || value.indexOf('\n') >= 0 || value.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Invalid HTTP header");
            }
            result.add(key + ": " + value.replace("\\", "\\\\").replace(",", "\\,"));
        });
        return result.toString();
    }

    /// Restarts a stopped or completed source.
    @Override public void play() {
        @Nullable var playback = current;
        if (playback == null && source != null) open(source, generation);
        if (playback != null && playback.ended) seekTo(Duration.ZERO);
        client.set("pause", "no");
    }

    /// Suspends playback without unloading the current source.
    @Override public void pause() { client.set("pause", "yes"); }

    /// Stops decoding and resets the playback clock.
    @Override public void stop() {
        synchronized (sourceLock) {
            current = null;
            client.check(client.command("stop"), "Stop");
            streams.clear();
        }
        callbacks.onPositionChanged(generation, Duration.ZERO);
        callbacks.onStateChanged(generation, MediaState.IDLE);
    }

    /// Seeks in seconds with frame-accurate decoding.
    @Override public void seekTo(Duration position) {
        double seconds = position.getSeconds() + position.getNano() * 1e-9;
        client.check(client.command("seek", Double.toString(seconds), "absolute+exact"), "Seek");
    }

    /// Steps the paused decoder in the requested direction.
    @Override public boolean stepFrame(int deltaFrames) {
        if (deltaFrames != 0) {
            client.check(client.command(deltaFrames > 0 ? "frame-step" : "frame-back-step"), "Step frame");
        }
        return true;
    }

    /// Converts normalized volume to mpv's percentage.
    @Override public void setVolume(float volume) { client.set("volume", Float.toString(volume * 100)); }

    /// Toggles audio without changing gain.
    @Override public void setMuted(boolean muted) { client.set("mute", muted ? "yes" : "no"); }

    /// Updates the clock multiplier.
    @Override public void setPlaybackRate(float rate) { client.set("speed", Float.toString(rate)); }

    /// Enables or disables native looping.
    @Override public void setLooping(boolean value) {
        client.set("loop-file", value ? "inf" : "no");
        looping = value;
        @Nullable var playback = current;
        if (playback != null) playback.looping = value;
    }

    /// Selects a stream or disables the specified kind.
    @Override public void selectTrack(MediaTrackKind kind, @Nullable String trackId) {
        client.set(switch (kind) {
            case VIDEO -> "vid";
            case AUDIO -> "aid";
            case SUBTITLE -> "sid";
        }, trackId == null ? "no" : trackId);
    }

    /// Joins the worker before invalidating any native callbacks or handles.
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (Thread.currentThread() == worker) {
            closeOnExit = true;
            return;
        }
        LockSupport.unpark(worker);
        boolean interrupted = false;
        while (worker.isAlive()) {
            try {
                worker.join();
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        try {
            release();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    /// Releases retained media only after all native readers have stopped.
    private void release() {
        try {
            destroy();
        } finally {
            streams.clear();
            current = null;
            source = null;
        }
    }

    /// Ends native ownership of all upcall stubs before freeing their storage.
    private void destroy() {
        try {
            if (context.address() != 0) {
                api.wakeup(client.handle, NULL, NULL);
                api.onUpdate(context, NULL, NULL);
                api.freeContext(context);
            }
        } finally {
            try {
                client.close();
            } finally {
                lifetime.close();
            }
        }
    }
}
