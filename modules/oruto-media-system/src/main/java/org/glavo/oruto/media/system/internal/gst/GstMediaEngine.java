package org.glavo.oruto.media.system.internal.gst;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.media.system.internal.SystemEngine;
import org.glavo.oruto.media.system.internal.MediaAbi;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.system.internal.Calls.*;

/// GStreamer playbin with synchronized RGBA appsink and native audio output.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class GstMediaEngine extends SystemEngine {
    /// GObject and both GStreamer libraries share the process lifetime.
    private static final SymbolLookup LIB = library("gstreamer-1.0").or(library("gstapp-1.0")).or(library("gobject-2.0"));
    /// Export addresses shared across sessions.
    private static final ConcurrentHashMap<String, MemorySegment> FUNCTIONS = new ConcurrentHashMap<>();
    /// GStreamer initialization is process wide.
    private static final boolean AVAILABLE = probe();
    /// Pipeline resources and native hooks.
    private @Nullable Arena lifetime;
    /// Pipeline owner.
    private MemorySegment pipeline = NULL;
    /// Application sink retained separately from the playbin property.
    private MemorySegment sink = NULL;
    /// Message queue.
    private MemorySegment bus = NULL;
    /// Request headers assigned when the URI handler is created.
    private @Unmodifiable Map<String, String> headers = Map.of();
    /// Signal connection to remove at shutdown.
    private long setup;
    /// Last negotiated width.
    private int width;
    /// Last negotiated height.
    private int height;
    /// Last reported playback position.
    private long last;
    /// Speed already negotiated with the demuxer.
    private float applied;
    /// Whether a buffering pause is active.
    private boolean buffering;

    /// Looks up an installed soname.
    private static SymbolLookup library(String name) {
        return SymbolLookup.libraryLookup("lib" + name + ".so.0", Arena.global());
    }

    /// Binds required exports once.
    private static MemorySegment fn(String name) {
        return FUNCTIONS.computeIfAbsent(name, key -> symbol(LIB, key));
    }

    /// Requires a usable plugin registry and both pipeline elements.
    private static boolean probe() {
        if (callIPPP(fn("gst_init_check"), NULL, NULL, NULL) == 0) return false;
        try (var temp = Arena.ofConfined()) {
            for (var name : List.of("playbin", "appsink")) {
                var factory = callPP(fn("gst_element_factory_find"), temp.allocateFrom(name));
                if (factory.equals(NULL)) return false;
                callVP(fn("gst_object_unref"), factory);
            }
        }
        return LIB.find("gst_app_sink_try_pull_sample").isPresent();
    }

    /// Whether this process has both playback and frame extraction support.
    public static boolean available() { return AVAILABLE; }

    /// Creates a worker for a reusable pipeline.
    public GstMediaEngine(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks,
                          MediaCapabilities capabilities) {
        super(config, channel, callbacks, capabilities);
    }

    /// Constructs a native element with an independent strong reference.
    private static MemorySegment element(Arena a, String name) {
        var object = callPPP(fn("gst_element_factory_make"), a.allocateFrom(name), NULL);
        if (object.equals(NULL)) throw new IllegalStateException("Missing element " + name);
        return callPP(fn("gst_object_ref_sink"), object);
    }

    /// GValue uses two eight-byte payload slots on supported platforms.
    private static MemorySegment value(Arena a, long type) {
        return callPPL(fn("g_value_init"), a.allocate(24, 8), type);
    }

    /// Sets a property without calling variadic g_object_set.
    private static void set(Arena a, MemorySegment object, String key, MemorySegment value) {
        callVPPP(fn("g_object_set_property"), object, a.allocateFrom(key), value);
        callVP(fn("g_value_unset"), value);
    }

    /// Reads an integer playbin property.
    private int integer(Arena a, String name) {
        var v = value(a, 24);
        callVPPP(fn("g_object_get_property"), pipeline, a.allocateFrom(name), v);
        int result = callIP(fn("g_value_get_int"), v);
        callVP(fn("g_value_unset"), v);
        return result;
    }

    /// Requests a synchronized video sink before preroll starts.
    @Override protected void load(String url, MediaSource source) {
        var a = Arena.ofShared();
        lifetime = a;
        width = height = 0;
        last = 0;
        applied = 1;
        buffering = false;
        pipeline = element(a, "playbin");
        sink = element(a, "appsink");
        var caps = callPP(fn("gst_caps_from_string"), a.allocateFrom("video/x-raw,format=RGBA"));
        callVPP(fn("gst_app_sink_set_caps"), sink, caps);
        callVP(fn("gst_mini_object_unref"), caps);
        callVPI(fn("gst_app_sink_set_drop"), sink, 1);
        callVPI(fn("gst_app_sink_set_max_buffers"), sink, 2);
        var sync = value(a, 20);
        callVPI(fn("g_value_set_boolean"), sync, 1);
        set(a, sink, "sync", sync);
        var video = value(a, 80);
        callVPP(fn("g_value_set_object"), video, sink);
        set(a, pipeline, "video-sink", video);
        var uri = value(a, 64);
        callVPP(fn("g_value_set_string"), uri, a.allocateFrom(url));
        set(a, pipeline, "uri", uri);
        bus = callPP(fn("gst_element_get_bus"), pipeline);
        headers = source instanceof MediaSource.UriSource remote ? remote.headers() : Map.of();
        installHooks(a);
        settings();
        change(3);
    }

    /// Wakes the worker for asynchronous completion without a paused polling loop.
    private void installHooks(Arena a) {
        try {
            var lookup = MethodHandles.lookup();
            var linker = Linker.nativeLinker();
            var sync = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
            var callback = lookup.findVirtual(GstMediaEngine.class, "message", sync.toMethodType());
            callVPPPP(fn("gst_bus_set_sync_handler"), bus, linker.upcallStub(callback.bindTo(this), sync, a), NULL, NULL);
            if (!headers.isEmpty()) {
                var desc = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS);
                var hook = lookup.findVirtual(GstMediaEngine.class, "source", desc.toMethodType());
                setup = callLPPPPPI(fn("g_signal_connect_data"), pipeline, a.allocateFrom("source-setup"),
                        linker.upcallStub(hook.bindTo(this), desc, a), NULL, NULL, 0);
            }
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    /// Copies event fields before releasing the bus message on the posting thread.
    private int message(MemorySegment owner, MemorySegment msg, MemorySegment data) {
        try {
            int type = msg.reinterpret(MediaAbi.MESSAGE_TYPE + 4).get(JAVA_INT, MediaAbi.MESSAGE_TYPE);
            if ((type & (1 | 2 | 32 | 1 << 21)) != 0) {
                int percent = 100;
                if (type == 32) {
                    try (var temp = Arena.ofConfined()) {
                        var out = temp.allocate(JAVA_INT);
                        callVPP(fn("gst_message_parse_buffering"), msg, out);
                        percent = out.get(JAVA_INT, 0);
                    }
                }
                int progress = percent;
                submit(() -> { if (bus.equals(owner) && current()) receive(type, progress); });
            }
            callVP(fn("gst_mini_object_unref"), msg);
            return 0;
        } catch (Throwable ignored) { return 1; }
    }

    /// Configures souphttpsrc before its first request.
    private void source(MemorySegment owner, MemorySegment object, MemorySegment data) {
        try (var temp = Arena.ofConfined()) {
            var structure = callPP(fn("gst_structure_new_empty"), temp.allocateFrom("headers"));
            try {
                for (var entry : headers.entrySet()) {
                    var field = value(temp, 64);
                    callVPP(fn("g_value_set_string"), field, temp.allocateFrom(entry.getValue()));
                    callVPPP(fn("gst_structure_set_value"), structure, temp.allocateFrom(entry.getKey()), field);
                    callVP(fn("g_value_unset"), field);
                }
                var boxed = value(temp, callL(fn("gst_structure_get_type")));
                callVPP(fn("g_value_set_boxed"), boxed, structure);
                set(temp, object, "extra-headers", boxed);
            } finally {
                callVP(fn("gst_structure_free"), structure);
            }
        } catch (Throwable ignored) {
            // Never unwind across a streaming thread.
        }
    }

    /// Converts pipeline messages into transport transitions.
    private void receive(int type, int progress) {
        switch (type) {
            case 1 -> {
                if (loop) seek(0);
                else state(MediaState.ENDED);
            }
            case 2 -> fail(MediaErrorCode.DECODE_FAILED, "GStreamer could not play the source");
            case 32 -> {
                buffering = progress < 100;
                if (playing) {
                    change(buffering ? 3 : 4);
                    state(buffering ? MediaState.BUFFERING : MediaState.PLAYING);
                }
            }
            case 1 << 21 -> {
                frame(true);
                try (var temp = Arena.ofConfined()) {
                    if (!ready) {
                        prepared(query(temp, "gst_element_query_duration") * 1e-9, width, height, tracks(temp));
                        settings();
                    }
                    position(temp);
                }
            }
        }
    }

    /// Changes the native pipeline state and diagnoses immediate failures.
    private void change(int next) {
        if (callIPI(fn("gst_element_set_state"), pipeline, next) == 0) {
            fail(MediaErrorCode.IO_ERROR, "GStreamer state change failed");
        }
    }

    /// Reads a nanosecond stream property in GST_FORMAT_TIME.
    private long query(Arena temp, String op) {
        var out = temp.allocate(JAVA_LONG);
        return callIPIP(fn(op), pipeline, 3, out) == 0 ? 0 : Math.max(0, out.get(JAVA_LONG, 0));
    }

    /// Publishes a changed presentation clock.
    private void position(Arena temp) {
        long now = query(temp, "gst_element_query_position");
        if (now != last) callbacks.onPositionChanged(generation, Duration.ofNanos(now));
        last = now;
    }

    /// Polls only during running playback, with no blocking pull on shutdown.
    @Override protected void pump() {
        if (!ready || !playing || buffering) return;
        frame(false);
        try (var temp = Arena.ofConfined()) { position(temp); }
    }

    /// The buffering bus notification resumes frame delivery.
    @Override protected boolean needsFrames() { return ready && playing && !buffering; }

    /// Copies the mapped RGBA plane before returning the sample to GStreamer.
    private void frame(boolean preroll) {
        var sample = callPPL(fn(preroll ? "gst_app_sink_try_pull_preroll" : "gst_app_sink_try_pull_sample"), sink, 0);
        if (sample.equals(NULL)) return;
        try (var temp = Arena.ofConfined()) {
            var caps = callPP(fn("gst_sample_get_caps"), sample);
            var info = callPPI(fn("gst_caps_get_structure"), caps, 0);
            int w = dimension(temp, info, "width"), h = dimension(temp, info, "height");
            if (w <= 0 || h <= 0) return;
            if (w != width || h != height) {
                width = w;
                height = h;
                if (ready) callbacks.onVideoSizeChanged(generation, new org.glavo.oruto.base.geometry.Size(w, h));
            }
            var buffer = callPP(fn("gst_sample_get_buffer"), sample);
            var map = temp.allocate(MediaAbi.MAP_SIZE, 8);
            if (callIPPI(fn("gst_buffer_map"), buffer, map, 1) == 0) return;
            try {
                long bytes = map.get(JAVA_LONG, 24);
                int pitch = MediaAbi.pitch(w, h, bytes);
                if (current()) channel.submitPixels(w, h, pitch, GpuTextureFormat.RGBA8_UNORM,
                        false, map.get(ADDRESS, 16).reinterpret(bytes), List.of());
            } finally {
                callVPP(fn("gst_buffer_unmap"), buffer, map);
            }
        } finally {
            callVP(fn("gst_mini_object_unref"), sample);
        }
    }

    /// Reads a fixed integer caps field.
    private static int dimension(Arena a, MemorySegment info, String name) {
        var out = a.allocate(JAVA_INT);
        return callIPPP(fn("gst_structure_get_int"), info, a.allocateFrom(name), out) == 0 ? 0 : out.get(JAVA_INT, 0);
    }

    /// Names used by playbin's current and count properties.
    private static String stream(MediaTrackKind kind) {
        return switch (kind) { case VIDEO -> "video"; case AUDIO -> "audio"; case SUBTITLE -> "text"; };
    }

    /// Lists stream indices and active selections.
    private @Unmodifiable List<MediaTrack> tracks(Arena a) {
        var list = new ArrayList<MediaTrack>();
        for (var kind : MediaTrackKind.values()) {
            int count = integer(a, "n-" + stream(kind));
            int selected = integer(a, "current-" + stream(kind));
            for (int i = 0; i < count; i++) {
                boolean video = kind == MediaTrackKind.VIDEO;
                list.add(new MediaTrack(Integer.toString(i), kind, null, null, i == selected, video ? width : 0,
                        video ? height : 0, 0, 0, 0, null));
            }
        }
        return List.copyOf(list);
    }

    /// Updates the current stream for a single kind.
    @Override protected void select(MediaTrackKind kind, @Nullable String id) {
        try (var a = Arena.ofConfined()) {
            var index = value(a, 24);
            callVPI(fn("g_value_set_int"), index, id == null ? -1 : Integer.parseInt(id));
            set(a, pipeline, "current-" + stream(kind), index);
            callbacks.onTracksChanged(generation, tracks(a));
        }
    }

    /// Applies gain, mute and a changed playback rate.
    @Override protected void settings() {
        try (var a = Arena.ofConfined()) {
            var gain = value(a, 60);
            callVPD(fn("g_value_set_double"), gain, volume);
            set(a, pipeline, "volume", gain);
            var silent = value(a, 20);
            callVPI(fn("g_value_set_boolean"), silent, muted ? 1 : 0);
            set(a, pipeline, "mute", silent);
            if (ready && applied != rate) seek(query(a, "gst_element_query_position") * 1e-9);
        }
    }

    /// Pauses or resumes synchronized audio and video.
    @Override protected void transport(boolean active) {
        change(active && !buffering ? 4 : 3);
        if (active) state(buffering ? MediaState.BUFFERING : MediaState.PLAYING);
    }

    /// Flushes both sinks and requests accurate decoding from the target.
    @Override protected void seek(double seconds) {
        if (callIPDIIILIL(fn("gst_element_seek"), pipeline, rate, 3, 3, 1, Math.round(seconds * 1e9), 0, -1) != 0) {
            applied = rate;
        }
    }

    /// Stops streaming threads before revoking the callback stubs.
    @Override protected void disposeSource() {
        if (!pipeline.equals(NULL)) {
            callIPI(fn("gst_element_set_state"), pipeline, 1);
            if (setup != 0) callVPL(fn("g_signal_handler_disconnect"), pipeline, setup);
            setup = 0;
        }
        if (!bus.equals(NULL)) callVPPPP(fn("gst_bus_set_sync_handler"), bus, NULL, NULL, NULL);
        for (var object : List.of(bus, sink, pipeline)) {
            if (!object.equals(NULL)) callVP(fn("gst_object_unref"), object);
        }
        bus = sink = pipeline = NULL;
        if (lifetime != null) lifetime.close();
        lifetime = null;
    }
}
