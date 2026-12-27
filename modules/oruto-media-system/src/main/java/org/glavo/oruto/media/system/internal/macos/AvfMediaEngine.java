package org.glavo.oruto.media.system.internal.macos;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.media.system.internal.SystemEngine;
import org.glavo.oruto.media.system.internal.MediaAbi;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.output.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.system.internal.Calls.*;

/// AVPlayer playback with a retained IOSurface mailbox and lazy software readback.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class AvfMediaEngine extends SystemEngine {
    /// Framework symbols used by both the worker and retained presentation callbacks.
    private static final SymbolLookup LIB = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global())
            .or(framework("Foundation")).or(framework("AVFoundation")).or(framework("CoreMedia"))
            .or(framework("CoreVideo")).or(framework("IOSurface")).or(framework("CoreFoundation"));
    /// Objective-C message dispatch.
    private static final MemorySegment SEND = symbol(LIB, "objc_msgSend");
    /// x86-64 uses a separate entry point for returns larger than two registers.
    private static final boolean INTEL = System.getProperty("os.arch").contains("x86")
            || System.getProperty("os.arch").equals("amd64");
    /// Cached framework exports.
    private static final ConcurrentHashMap<String, MemorySegment> FUNCTIONS = new ConcurrentHashMap<>();
    /// Interned selectors.
    private static final ConcurrentHashMap<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
    /// Native clock.
    private MemorySegment player = NULL;
    /// Loaded item retained independently for stream selection.
    private MemorySegment item = NULL;
    /// Video decoder output.
    private MemorySegment output = NULL;
    /// Retained asset.
    private MemorySegment asset = NULL;
    /// Whether a frame has been requested after a discontinuity.
    private long pendingUntil;
    /// Current video width.
    private int width;
    /// Current video height.
    private int height;
    /// Last clock sample.
    private double last;

    /// Opens an installed framework.
    private static SymbolLookup framework(String name) {
        return SymbolLookup.libraryLookup("/System/Library/Frameworks/" + name + ".framework/" + name, Arena.global());
    }

    /// Resolves a named function once per process.
    private static MemorySegment fn(String key) {
        return FUNCTIONS.computeIfAbsent(key, name -> symbol(LIB, name));
    }

    /// Reads an exported NSString or CFString constant.
    private static MemorySegment key(String name) { return fn(name).reinterpret(8).get(ADDRESS, 0); }

    /// Interns a method name with the Objective-C runtime.
    private static MemorySegment sel(String selector) {
        return SELECTORS.computeIfAbsent(selector, name -> {
            try (var a = Arena.ofConfined()) { return callPP(fn("sel_registerName"), a.allocateFrom(name)); }
        });
    }

    /// Resolves an Objective-C class.
    private static MemorySegment type(String name) {
        try (var a = Arena.ofConfined()) { return callPP(fn("objc_getClass"), a.allocateFrom(name)); }
    }

    /// Sends an object-returning unary message.
    private static MemorySegment get(MemorySegment receiver, String name) {
        return callPPP(SEND, receiver, sel(name));
    }

    /// Constructs an autoreleased UTF-8 string.
    private static MemorySegment string(Arena a, String text) {
        return callPPPP(SEND, type("NSString"), sel("stringWithUTF8String:"), a.allocateFrom(text));
    }

    /// Adds an object to a mutable dictionary.
    private static void put(MemorySegment dictionary, MemorySegment key, MemorySegment value) {
        callVPPPP(SEND, dictionary, sel("setObject:forKey:"), value, key);
    }

    /// Starts a worker-local autorelease scope.
    private static MemorySegment pool() { return callP(fn("objc_autoreleasePoolPush")); }

    /// Releases temporary Objective-C objects on the creating thread.
    private static void drain(MemorySegment pool) { callVP(fn("objc_autoreleasePoolPop"), pool); }

    /// Requires both the native clock and pixel-buffer output API.
    public static boolean available() {
        return !type("AVPlayer").equals(NULL) && !type("AVPlayerItemVideoOutput").equals(NULL);
    }

    /// Creates a reusable AVFoundation playback session.
    public AvfMediaEngine(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks,
                          MediaCapabilities capabilities) {
        super(config, channel, callbacks, capabilities);
    }

    /// Requests BGRA output backed by IOSurface whenever supported.
    @Override protected void load(String url, MediaSource source) {
        var pool = pool();
        try (var a = Arena.ofConfined()) {
            var nsUrl = callPPPP(SEND, type("NSURL"), sel("URLWithString:"), string(a, url));
            var options = get(type("NSMutableDictionary"), "dictionary");
            if (source instanceof MediaSource.UriSource remote && !remote.headers().isEmpty()) {
                var headers = get(type("NSMutableDictionary"), "dictionary");
                remote.headers().forEach((name, value) -> put(headers, string(a, name), string(a, value)));
                put(options, string(a, "AVURLAssetHTTPHeaderFieldsKey"), headers);
            }
            asset = callPPPPP(SEND, get(type("AVURLAsset"), "alloc"), sel("initWithURL:options:"), nsUrl, options);
            item = callPPPP(SEND, get(type("AVPlayerItem"), "alloc"), sel("initWithAsset:"), asset);
            var attrs = get(type("NSMutableDictionary"), "dictionary");
            put(attrs, key("kCVPixelBufferPixelFormatTypeKey"),
                    callPPPI(SEND, type("NSNumber"), sel("numberWithUnsignedInt:"), 0x42475241));
            put(attrs, key("kCVPixelBufferIOSurfacePropertiesKey"), get(type("NSDictionary"), "dictionary"));
            output = callPPPP(SEND, get(type("AVPlayerItemVideoOutput"), "alloc"),
                    sel("initWithPixelBufferAttributes:"), attrs);
            callVPPP(SEND, item, sel("addOutput:"), output);
            player = callPPPP(SEND, get(type("AVPlayer"), "alloc"), sel("initWithPlayerItem:"), item);
            if (player.equals(NULL) || output.equals(NULL)) throw new IllegalStateException("AVPlayer initialization failed");
            callVPPL(SEND, player, sel("setActionAtItemEnd:"), 2);
            width = height = 0;
            last = -1;
            settings();
        } finally {
            drain(pool);
        }
    }

    /// Accounts for the distinct structure-return convention on Intel Macs.
    private static MemorySegment clock(Arena a, MemorySegment owner, String name) {
        if (!INTEL) return callTPP(SEND, a, owner, sel(name));
        var result = a.allocate(TIME);
        callVPPP(fn("objc_msgSend_stret"), result, owner, sel(name));
        return result;
    }

    /// Starts a bounded preroll request for seeks, initial presentation and manual steps.
    private void requestFrame() { pendingUntil = System.nanoTime() + 500_000_000L; }

    /// The worker parks after readiness or the last outstanding frame request.
    @Override protected boolean needsFrames() {
        return !ready || playing || pendingUntil != 0 && pendingUntil - System.nanoTime() > 0;
    }

    /// Polls AVPlayer only during active transport, initial preparation and pending frame delivery.
    @Override protected void pump() {
        var pool = pool();
        try (var a = Arena.ofConfined()) {
            long status = callLPP(SEND, item, sel("status"));
            if (status == 2 || callLPP(SEND, player, sel("status")) == 2) {
                fail(MediaErrorCode.IO_ERROR, "AVPlayer could not open the source");
                return;
            }
            if (status != 1) return;
            var t = clock(a, player, "currentTime");
            double now = MediaAbi.seconds(t);
            if (!ready) {
                requestFrame();
                frame(t);
                var streams = tracks();
                if (streams.stream().noneMatch(track -> track.kind() == MediaTrackKind.VIDEO)) pendingUntil = 0;
                prepared(MediaAbi.seconds(clock(a, item, "duration")), width, height, streams);
            } else if (playing || pendingUntil != 0) {
                frame(t);
            }
            if (Double.isFinite(now) && now != last) {
                callbacks.onPositionChanged(generation, time(now));
                last = now;
            }
            if (playing && duration > 0 && now >= duration - .0005) {
                if (loop) {
                    seek(0);
                    transport(true);
                } else {
                    transport(false);
                    state(MediaState.ENDED);
                }
            } else if (playing) {
                state(callLPP(SEND, player, sel("timeControlStatus")) == 1 ? MediaState.BUFFERING : MediaState.PLAYING);
            }
        } finally {
            drain(pool);
        }
    }

    /// Transfers the copy reference to the channel when a shareable surface exists.
    private void frame(MemorySegment time) {
        if (callCPPT(SEND, output, sel("hasNewPixelBufferForItemTime:"), time) == 0) return;
        var pb = callPPPTP(SEND, output, sel("copyPixelBufferForItemTime:itemTimeForDisplay:"), time, NULL);
        if (pb.equals(NULL)) return;
        pendingUntil = 0;
        try {
            int w = Math.toIntExact(callLP(fn("CVPixelBufferGetWidth"), pb));
            int h = Math.toIntExact(callLP(fn("CVPixelBufferGetHeight"), pb));
            int pitch = Math.toIntExact(callLP(fn("CVPixelBufferGetBytesPerRow"), pb));
            if (width != w || height != h) {
                width = w;
                height = h;
                if (ready) callbacks.onVideoSizeChanged(generation, new org.glavo.oruto.base.geometry.Size(w, h));
            }
            if (!current()) return;
            var io = callPP(fn("CVPixelBufferGetIOSurface"), pb);
            int id = io.equals(NULL) ? 0 : callIP(fn("IOSurfaceGetID"), io);
            if (id != 0) {
                callPP(fn("CFRetain"), pb);
                channel.submitSharedTexture(() -> new SharedTextureDescriptor(SharedTextureHandleKind.MACOS_IOSURFACE_ID,
                                Integer.toUnsignedLong(id), w, h, GpuTextureFormat.BGRA8_UNORM, 0x42475241, pitch),
                        false, () -> release(pb), rev -> readback(pb, rev, w, h, pitch));
            } else {
                var copy = readback(pb, 0, w, h, pitch);
                channel.submitPixels(w, h, pitch, copy.format(), false, copy.pixels(), List.of());
            }
        } finally {
            release(pb);
        }
    }

    /// Releases one owned Core Foundation reference.
    private static void release(MemorySegment buffer) { callVP(fn("CFRelease"), buffer); }

    /// Returns independent rows after unlocking the pixel buffer.
    private static ExternalPixelFrame readback(MemorySegment pb, long revision, int w, int h, int pitch) {
        if (callIPL(fn("CVPixelBufferLockBaseAddress"), pb, 1) != 0) throw new IllegalStateException("Pixel lock failed");
        try {
            var copy = MemorySegment.ofArray(new byte[Math.multiplyExact(pitch, h)]);
            copy.copyFrom(callPP(fn("CVPixelBufferGetBaseAddress"), pb).reinterpret(copy.byteSize()));
            return new ExternalPixelFrame(revision, w, h, pitch, GpuTextureFormat.BGRA8_UNORM, false, copy, List.of());
        } finally {
            callIPL(fn("CVPixelBufferUnlockBaseAddress"), pb, 1);
        }
    }

    /// Retrieves the audible or legible selection group.
    private MemorySegment group(MediaTrackKind kind) {
        var characteristic = key(kind == MediaTrackKind.AUDIO ? "AVMediaCharacteristicAudible" : "AVMediaCharacteristicLegible");
        return callPPPP(SEND, asset, sel("mediaSelectionGroupForMediaCharacteristic:"), characteristic);
    }

    /// Returns a checked NSArray element.
    private static MemorySegment at(MemorySegment array, int index) {
        return index < 0 || index >= callLPP(SEND, array, sel("count")) ? NULL
                : callPPPL(SEND, array, sel("objectAtIndex:"), index);
    }

    /// Copies selection labels before the autorelease pool is drained.
    private @Unmodifiable List<MediaTrack> tracks() {
        var list = new ArrayList<MediaTrack>();
        var video = callPPPP(SEND, asset, sel("tracksWithMediaType:"), key("AVMediaTypeVideo"));
        if (callLPP(SEND, video, sel("count")) > 0) {
            list.add(new MediaTrack("0", MediaTrackKind.VIDEO, null, null, true, width, height, 0, 0, 0, null));
        }
        for (var kind : List.of(MediaTrackKind.AUDIO, MediaTrackKind.SUBTITLE)) {
            var group = group(kind);
            if (group.equals(NULL)) continue;
            var options = get(group, "options");
            var selected = callPPPP(SEND, get(item, "currentMediaSelection"),
                    sel("selectedMediaOptionInMediaSelectionGroup:"), group);
            for (int i = 0; i < callLPP(SEND, options, sel("count")); i++) {
                var option = at(options, i);
                var name = get(get(option, "displayName"), "UTF8String");
                list.add(new MediaTrack(Integer.toString(i), kind, name.equals(NULL) ? null
                        : name.reinterpret(65536).getString(0), null, selected.equals(option), 0, 0, 0, 0, 0, null));
            }
        }
        return List.copyOf(list);
    }

    /// Selects a language or subtitle choice on the current item.
    @Override protected void select(MediaTrackKind kind, @Nullable String id) {
        if (kind == MediaTrackKind.VIDEO) return;
        var pool = pool();
        try {
            var group = group(kind);
            if (group.equals(NULL)) return;
            var option = id == null ? NULL : at(get(group, "options"), Integer.parseInt(id));
            callVPPPP(SEND, item, sel("selectMediaOption:inMediaSelectionGroup:"), option, group);
            callbacks.onTracksChanged(generation, tracks());
        } finally {
            drain(pool);
        }
    }

    /// Updates the audio mixer and playback rate without starting a paused item.
    @Override protected void settings() {
        callVPPF(SEND, player, sel("setVolume:"), volume);
        callVPPC(SEND, player, sel("setMuted:"), (byte) (muted ? 1 : 0));
        if (playing) callVPPF(SEND, player, sel("setRate:"), rate);
    }

    /// Controls the platform's synchronized presentation clock.
    @Override protected void transport(boolean active) {
        callVPP(SEND, player, sel(active ? "play" : "pause"));
        if (active) callVPPF(SEND, player, sel("setRate:"), rate);
    }

    /// Requests a frame-accurate seek with zero tolerance.
    @Override protected void seek(double seconds) {
        try (var a = Arena.ofConfined()) {
            var target = callTDI(fn("CMTimeMakeWithSeconds"), a, seconds, 1_000_000);
            var zero = fn("kCMTimeZero").reinterpret(TIME.byteSize());
            callVPPTTT(SEND, player, sel("seekToTime:toleranceBefore:toleranceAfter:"), target, zero, zero);
            requestFrame();
        }
    }

    /// Advances the paused item by a signed number of frames.
    @Override public boolean stepFrame(int count) {
        if (count != 0) submit(() -> {
            if (!ready || playing || !current()) return;
            callVPPL(SEND, item, sel("stepByCount:"), count);
            requestFrame();
        });
        return true;
    }

    /// Detaches the output before releasing the item and asset.
    @Override protected void disposeSource() {
        var pool = pool();
        try {
            callVPP(SEND, player, sel("pause"));
            if (!output.equals(NULL)) callVPPP(SEND, item, sel("removeOutput:"), output);
            for (var object : List.of(player, output, item, asset)) callVPP(SEND, object, sel("release"));
            player = output = item = asset = NULL;
        } finally {
            drain(pool);
        }
    }
}
