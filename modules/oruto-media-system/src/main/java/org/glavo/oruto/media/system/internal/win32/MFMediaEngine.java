package org.glavo.oruto.media.system.internal.win32;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.media.system.internal.SystemEngine;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.win32.abi.Win32COM;
import org.glavo.oruto.win32.abi.Win32Libraries;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.glavo.oruto.media.system.internal.MediaABI.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.system.internal.Calls.*;

/// Media Foundation frame server using an independent multithread-protected D3D11 device.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MFMediaEngine extends SystemEngine {
    /// Media Foundation entry points.
    private static final SymbolLookup MF = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("mfplat.dll"), Arena.global());
    /// COM apartment and class creation.
    private static final SymbolLookup COM = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("ole32.dll"), Arena.global());
    /// Automation string ownership.
    private static final SymbolLookup BSTR = SymbolLookup.libraryLookup(Win32Libraries.system32Dll("oleaut32.dll"), Arena.global());
    /// Device creation.
    private static final MemorySegment CREATE = symbol(SymbolLookup.libraryLookup(Win32Libraries.system32Dll("d3d11.dll"), Arena.global()),
            "D3D11CreateDevice");
    /// Whether this thread owns a COM apartment.
    private boolean apartment;
    /// Whether Media Foundation started.
    private boolean startup;
    /// Whether worker-local Media Foundation initialization completed.
    private boolean initialized;
    /// Worker scratch storage.
    private final Arena arena = Arena.ofShared();
    /// Timestamp returned by OnVideoStreamTick.
    private final MemorySegment timestamp = arena.allocate(JAVA_LONG);
    /// Destination rectangle.
    private final MemorySegment rect = arena.allocate(JAVA_INT, 4);
    /// Opaque black border.
    private final MemorySegment black = arena.allocateFrom(JAVA_INT, 0xff000000);
    /// D3D11_MAPPED_SUBRESOURCE.
    private final MemorySegment mapped = arena.allocate(16, 8);
    /// Device owning the textures.
    private MemorySegment device = NULL;
    /// Immediate copy context.
    private MemorySegment context = NULL;
    /// Shared device manager.
    private MemorySegment manager = NULL;
    /// Media engine class factory.
    private MemorySegment factory = NULL;
    /// Current frame server.
    private MemorySegment engine = NULL;
    /// Decoder destination.
    private MemorySegment target = NULL;
    /// CPU-readable texture.
    private MemorySegment staging = NULL;
    /// Current frame width.
    private int width;
    /// Current frame height.
    private int height;
    /// Whether the next pump should check for a paused frame.
    private boolean preroll;

    /// Probes required exports without starting COM on the UI thread.
    public static boolean available() {
        return MF.find("MFStartup").isPresent() && MF.find("MFCreateAttributes").isPresent()
                && MF.find("MFCreateDXGIDeviceManager").isPresent();
    }

    /// Initializes the worker's preferences.
    public MFMediaEngine(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks,
                         MediaCapabilities capabilities) {
        super(config, channel, callbacks, capabilities);
    }

    /// Throws with the original HRESULT for native setup failures.
    private static void check(int hr) {
        if (hr < 0) throw new IllegalStateException("Media Foundation HRESULT 0x" + Integer.toHexString(hr));
    }

    /// Releases one COM reference.
    private static void release(MemorySegment object) {
        if (!object.equals(NULL)) callIP(slot(object, 2), object);
    }

    /// Starts the MTA, media runtime and shared device manager once per worker, rolling back on failure.
    private void initialize(Arena temp) {
        try {
            int comHr = callIPI(symbol(COM, "CoInitializeEx"), NULL, 0);
            // RPC_E_CHANGED_MODE (0x80010106) means the thread already owns a COM apartment.
            if (comHr != 0x80010106) {
                check(comHr);
                apartment = true;
            }
            check(callIII(symbol(MF, "MFStartup"), 0x20070, 1));
            startup = true;
            var out = temp.allocate(ADDRESS);
            var ctx = temp.allocate(ADDRESS);
            int hr = -1;
            for (int flags : new int[]{0x820, 0x20, 0}) {
                hr = callIPIPIPIIPPP(CREATE, NULL, flags == 0 ? 5 : 1, NULL, flags | 0x20, NULL, 0, 7, out, NULL, ctx);
                if (hr >= 0) break;
            }
            check(hr);
            device = out.get(ADDRESS, 0);
            context = ctx.get(ADDRESS, 0);
            check(callIPPP(slot(device, 0), device, guid(temp, "9b7e4e00-342c-4106-a19f-4f2704f689f0"), out));
            var multithread = out.get(ADDRESS, 0);
            callIPI(slot(multithread, Win32COM.D3D11Slots.MULTITHREAD_SET_PROTECTED), multithread, 1);
            release(multithread);
            var token = temp.allocate(JAVA_INT);
            check(callIPP(symbol(MF, "MFCreateDXGIDeviceManager"), token, out));
            manager = out.get(ADDRESS, 0);
            check(callIPPI(slot(manager, 7), manager, device, token.get(JAVA_INT, 0)));
            check(callIPPIPP(symbol(COM, "CoCreateInstance"), guid(temp, "b44392da-499b-446b-a4cb-005fead0e6d5"),
                    NULL, 1, guid(temp, "4d645ace-26aa-4688-9be1-df3516990b93"), out));
            factory = out.get(ADDRESS, 0);
            initialized = true;
        } catch (RuntimeException | Error ex) {
            releaseResources();
            throw ex;
        }
    }

    /// Creates a fresh notification identity for each source, isolating delayed events.
    @Override protected void load(String url, MediaSource source) {
        try (var temp = Arena.ofConfined()) {
            if (!initialized) initialize(temp);
            if (factory.equals(NULL)) throw new IllegalStateException("Media Foundation initialization failed");
            var out = temp.allocate(ADDRESS);
            check(callIPI(symbol(MF, "MFCreateAttributes"), out, 3));
            var attrs = out.get(ADDRESS, 0);
            long gen = generation;
            var notify = new MFNotify((event, arg) -> submit(() -> {
                if (gen == generation && current() && !engine.equals(NULL)) event(event, arg);
            }));
            try {
                check(callIPPP(slot(attrs, 27), attrs, guid(temp, "c60381b8-83a4-41f8-a3d0-de05076849a9"), notify.object));
                check(callIPPP(slot(attrs, 27), attrs, guid(temp, "065702da-1094-486d-8617-ee7cc4ee4648"), manager));
                check(callIPPI(slot(attrs, 21), attrs, guid(temp, "5066893c-8cf9-42bc-8b8a-472212e52726"), 87));
                check(callIPIPP(slot(factory, 3), factory, 0, attrs, out));
                engine = out.get(ADDRESS, 0);
            } finally {
                release(attrs);
                notify.release();
            }
            settings();
            var bstr = callPP(symbol(BSTR, "SysAllocString"), temp.allocateFrom(url, StandardCharsets.UTF_16LE));
            try {
                check(callIPP(slot(engine, 6), engine, bstr));
            } finally {
                callVP(symbol(BSTR, "SysFreeString"), bstr);
            }
            check(callIP(slot(engine, 12), engine));
        }
    }

    /// Dispatches the event values declared by mfmediaengine.h.
    private void event(int event, long arg) {
        switch (event) {
            case 5 -> fail(error(arg), "Media Foundation playback error " + arg);
            case 9 -> {
                if (ready && playing && callIP(slot(engine, 20), engine) != 0) {
                    playing = false;
                    state(MediaState.PAUSED);
                }
            }
            case METADATA, FORMAT_CHANGE -> {
                size();
                if (!ready) {
                    boolean audio = callIP(slot(engine, 39), engine) != 0;
                    var tracks = new java.util.ArrayList<MediaTrack>();
                    if (width > 0) tracks.add(new MediaTrack("video", MediaTrackKind.VIDEO, null, null,
                            true, width, height, 0, 0, 0, null));
                    if (audio) tracks.add(new MediaTrack("audio", MediaTrackKind.AUDIO, null, null,
                            true, 0, 0, 0, 0, 0, null));
                    prepared(callDP(slot(engine, 19), engine), width, height, List.copyOf(tracks));
                }
                preroll = true;
            }
            case 11, 17, 1009 -> preroll = true;
            case 12, 1005 -> { if (playing) state(MediaState.BUFFERING); }
            case 13, 1006 -> { if (playing) state(MediaState.PLAYING); }
            case 18 -> callbacks.onPositionChanged(generation, time(callDP(slot(engine, 16), engine)));
            case 19 -> { if (!loop) state(MediaState.ENDED); }
        }
    }

    /// Retires both textures together when the native video size changes.
    private void size() {
        if (callIP(slot(engine, 38), engine) == 0) return;
        try (var temp = Arena.ofConfined()) {
            var w = temp.allocate(JAVA_INT);
            var h = temp.allocate(JAVA_INT);
            if (callIPPP(slot(engine, 40), engine, w, h) < 0) return;
            int x = w.get(JAVA_INT, 0), y = h.get(JAVA_INT, 0);
            if (x <= 0 || y <= 0 || x == width && y == height) return;
            textures();
            width = x;
            height = y;
            rect.set(JAVA_INT, 8, x);
            rect.set(JAVA_INT, 12, y);
            target = texture(temp, false);
            staging = texture(temp, true);
            if (ready) callbacks.onVideoSizeChanged(generation, new org.glavo.oruto.base.geometry.Size(x, y));
        }
    }

    /// Builds a BGRA render target or its identically sized staging resource.
    private MemorySegment texture(Arena temp, boolean cpu) {
        var desc = temp.allocateFrom(JAVA_INT, width, height, 1, 1, 87, 1, 0,
                cpu ? 3 : 0, cpu ? 0 : 0x20, cpu ? 0x20000 : 0, 0);
        var out = temp.allocate(ADDRESS);
        check(callIPPPP(slot(device, Win32COM.D3D11Slots.DEVICE_CREATE_TEXTURE_2D), device, desc, NULL, out));
        return out.get(ADDRESS, 0);
    }

    /// Copies only newly due samples, honoring the staging texture's padded pitch.
    @Override protected void pump() {
        if (!playing && !preroll) return;
        preroll = false;
        if (target.equals(NULL) && ready) size();
        if (target.equals(NULL) || callIPP(slot(engine, 44), engine, timestamp) != 0) return;
        check(callIPPPPP(slot(engine, 43), engine, target, NULL, rect, black));
        callVPPP(slot(context, Win32COM.D3D11Slots.CONTEXT_COPY_RESOURCE), context, staging, target);
        check(callIPPIIIP(slot(context, Win32COM.D3D11Slots.CONTEXT_MAP), context, staging, 0, 1, 0, mapped));
        try {
            int pitch = mapped.get(JAVA_INT, 8);
            if (current()) channel.submitPixels(width, height, pitch, GPUTextureFormat.BGRA8_UNORM, false,
                    mapped.get(ADDRESS, 0).reinterpret((long) pitch * height), List.of());
        } finally {
            callVPPI(slot(context, Win32COM.D3D11Slots.CONTEXT_UNMAP), context, staging, 0);
        }
    }

    /// Uses the engine's native audio mixer, transport and playback clock.
    @Override protected void settings() {
        check(callIPD(slot(engine, 37), engine, volume));
        check(callIPI(slot(engine, 35), engine, muted ? 1 : 0));
        check(callIPI(slot(engine, 31), engine, loop ? 1 : 0));
        check(callIPD(slot(engine, 24), engine, rate));
    }

    /// Starts or pauses the native clock.
    @Override protected void transport(boolean active) { check(callIP(slot(engine, active ? 32 : 33), engine)); }

    /// Seeks to a presentation timestamp.
    @Override protected void seek(double seconds) { check(callIPD(slot(engine, 17), engine, seconds)); }

    /// Releases staging and render targets.
    private void textures() {
        release(target);
        release(staging);
        target = staging = NULL;
        width = height = 0;
    }

    /// Shutdown detaches the event sink before releasing the final COM reference.
    @Override protected void disposeSource() {
        if (!engine.equals(NULL)) {
            callIP(slot(engine, 42), engine);
            release(engine);
            engine = NULL;
        }
        textures();
        preroll = false;
    }

    /// Releases worker-local COM and Media Foundation state cleanly.
    private void releaseResources() {
        release(factory);
        release(manager);
        release(context);
        release(device);
        factory = manager = context = device = NULL;
        if (startup) {
            startup = false;
            callI(symbol(MF, "MFShutdown"));
        }
        if (apartment) {
            apartment = false;
            callV(symbol(COM, "CoUninitialize"));
        }
        initialized = false;
    }

    /// Balances worker-local initialization in reverse order.
    @Override protected void shutdown() {
        releaseResources();
        arena.close();
    }
}
