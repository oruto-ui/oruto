package org.glavo.oruto.media.system.internal.macos;

import org.glavo.oruto.macos.objc.ObjcRuntime;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.media.system.internal.SystemEngine;
import org.glavo.oruto.media.system.internal.MediaABI;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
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
@SuppressWarnings({"restricted", "try"})
public final class AVFMediaEngine extends SystemEngine {
    /// Framework symbols used by both the worker and retained presentation callbacks.
    private static final SymbolLookup LIB = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global())
            .or(framework("Foundation")).or(framework("AVFoundation")).or(framework("CoreMedia"))
            .or(framework("CoreVideo")).or(framework("IOSurface")).or(framework("CoreFoundation"));
    /// Cached framework exports.
    private static final ConcurrentHashMap<String, MemorySegment> FUNCTIONS = new ConcurrentHashMap<>();
    /// Runtime and dispatch functions resolved against AVFoundation's frameworks.
    private static final ObjcRuntime OBJC = new ObjcRuntime((name, fd) -> Linker.nativeLinker().downcallHandle(fn(name), fd));
    /// Ordinary Objective-C dispatch for scalar and pointer results.
    private static final MemorySegment SEND = fn(ObjcRuntime.messageSymbol(0));
    /// CMTime is returned through caller-provided storage on Intel.
    private static final boolean CLOCK_STRET = ObjcRuntime.usesStret(TIME.byteSize());
    /// Entry point corresponding to the CMTime result convention.
    private static final MemorySegment CLOCK_SEND = fn(ObjcRuntime.messageSymbol(TIME.byteSize()));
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

    /// Opens an installed framework via {@link ObjcRuntime#frameworkPath(String)}.
    private static SymbolLookup framework(String name) {
        return SymbolLookup.libraryLookup(ObjcRuntime.frameworkPath(name), Arena.global());
    }

    /// Resolves a named function once per process.
    private static MemorySegment fn(String key) {
        return FUNCTIONS.computeIfAbsent(key, name -> symbol(LIB, name));
    }

    /// Reads an exported NSString or CFString constant.
    private static MemorySegment key(String name) { return fn(name).reinterpret(8).get(ADDRESS, 0); }

    /// Sends an object-returning unary message.
    private static MemorySegment get(MemorySegment receiver, String name) {
        return callPPP(SEND, receiver, OBJC.selector(name));
    }

    /// Constructs an autoreleased UTF-8 string.
    private static MemorySegment string(Arena a, String text) {
        return callPPPP(SEND, OBJC.cls("NSString"), OBJC.selector("stringWithUTF8String:"), a.allocateFrom(text));
    }

    /// Adds an object to a mutable dictionary.
    private static void put(MemorySegment dictionary, MemorySegment key, MemorySegment value) {
        callVPPPP(SEND, dictionary, OBJC.selector("setObject:forKey:"), value, key);
    }

    /// Requires both the native clock and pixel-buffer output API.
    public static boolean available() {
        return !OBJC.cls("AVPlayer").equals(NULL) && !OBJC.cls("AVPlayerItemVideoOutput").equals(NULL);
    }

    /// Creates a reusable AVFoundation playback session.
    public AVFMediaEngine(MediaPlayerConfig config, ExternalSurfaceChannel channel, MediaEngineCallbacks callbacks,
                          MediaCapabilities capabilities) {
        super(config, channel, callbacks, capabilities);
    }

    /// Requests BGRA output backed by IOSurface whenever supported.
    @Override protected void load(String url, MediaSource source) {
        try (var pool = OBJC.pool(); var a = Arena.ofConfined()) {
            var nsUrl = callPPPP(SEND, OBJC.cls("NSURL"), OBJC.selector("URLWithString:"), string(a, url));
            var options = get(OBJC.cls("NSMutableDictionary"), "dictionary");
            if (source instanceof MediaSource.URISource remote && !remote.headers().isEmpty()) {
                var headers = get(OBJC.cls("NSMutableDictionary"), "dictionary");
                remote.headers().forEach((name, value) -> put(headers, string(a, name), string(a, value)));
                put(options, string(a, "AVURLAssetHTTPHeaderFieldsKey"), headers);
            }
            asset = callPPPPP(SEND, get(OBJC.cls("AVURLAsset"), "alloc"), OBJC.selector("initWithURL:options:"), nsUrl, options);
            item = callPPPP(SEND, get(OBJC.cls("AVPlayerItem"), "alloc"), OBJC.selector("initWithAsset:"), asset);
            var attrs = get(OBJC.cls("NSMutableDictionary"), "dictionary");
            put(attrs, key("kCVPixelBufferPixelFormatTypeKey"),
                    callPPPI(SEND, OBJC.cls("NSNumber"), OBJC.selector("numberWithUnsignedInt:"), 0x42475241));
            put(attrs, key("kCVPixelBufferIOSurfacePropertiesKey"), get(OBJC.cls("NSDictionary"), "dictionary"));
            output = callPPPP(SEND, get(OBJC.cls("AVPlayerItemVideoOutput"), "alloc"),
                    OBJC.selector("initWithPixelBufferAttributes:"), attrs);
            callVPPP(SEND, item, OBJC.selector("addOutput:"), output);
            player = callPPPP(SEND, get(OBJC.cls("AVPlayer"), "alloc"), OBJC.selector("initWithPlayerItem:"), item);
            if (player.equals(NULL) || output.equals(NULL)) throw new IllegalStateException("AVPlayer initialization failed");
            callVPPL(SEND, player, OBJC.selector("setActionAtItemEnd:"), 2);
            width = height = 0;
            last = -1;
            settings();
        }
    }

    /// Accounts for the distinct structure-return convention on Intel Macs.
    private static MemorySegment clock(Arena a, MemorySegment owner, String name) {
        if (!CLOCK_STRET) return callTPP(CLOCK_SEND, a, owner, OBJC.selector(name));
        var result = a.allocate(TIME);
        callVPPP(CLOCK_SEND, result, owner, OBJC.selector(name));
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
        try (var pool = OBJC.pool(); var a = Arena.ofConfined()) {
            long status = callLPP(SEND, item, OBJC.selector("status"));
            if (status == 2 || callLPP(SEND, player, OBJC.selector("status")) == 2) {
                fail(MediaErrorCode.IO_ERROR, "AVPlayer could not open the source");
                return;
            }
            if (status != 1) return;
            var t = clock(a, player, "currentTime");
            double now = MediaABI.seconds(t);
            if (!ready) {
                requestFrame();
                frame(t);
                var streams = tracks();
                if (streams.stream().noneMatch(track -> track.kind() == MediaTrackKind.VIDEO)) pendingUntil = 0;
                prepared(MediaABI.seconds(clock(a, item, "duration")), width, height, streams);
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
                state(callLPP(SEND, player, OBJC.selector("timeControlStatus")) == 1 ? MediaState.BUFFERING : MediaState.PLAYING);
            }
        }
    }

    /// Transfers the copy reference to the channel when a shareable surface exists.
    private void frame(MemorySegment time) {
        if (callCPPT(SEND, output, OBJC.selector("hasNewPixelBufferForItemTime:"), time) == 0) return;
        var pb = callPPPTP(SEND, output, OBJC.selector("copyPixelBufferForItemTime:itemTimeForDisplay:"), time, NULL);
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
                                Integer.toUnsignedLong(id), w, h, GPUTextureFormat.BGRA8_UNORM, 0x42475241, pitch),
                        false, () -> OBJC.cfRelease(pb), rev -> readback(pb, rev, w, h, pitch));
            } else {
                var copy = readback(pb, 0, w, h, pitch);
                channel.submitPixels(w, h, pitch, copy.format(), false, copy.pixels(), List.of());
            }
        } finally {
            OBJC.cfRelease(pb);
        }
    }

    /// Returns independent rows after unlocking the pixel buffer.
    private static ExternalPixelFrame readback(MemorySegment pb, long revision, int w, int h, int pitch) {
        if (callIPL(fn("CVPixelBufferLockBaseAddress"), pb, 1) != 0) throw new IllegalStateException("Pixel lock failed");
        try {
            var copy = MemorySegment.ofArray(new byte[Math.multiplyExact(pitch, h)]);
            copy.copyFrom(callPP(fn("CVPixelBufferGetBaseAddress"), pb).reinterpret(copy.byteSize()));
            return new ExternalPixelFrame(revision, w, h, pitch, GPUTextureFormat.BGRA8_UNORM, false, copy, List.of());
        } finally {
            callIPL(fn("CVPixelBufferUnlockBaseAddress"), pb, 1);
        }
    }

    /// Retrieves the audible or legible selection group.
    private MemorySegment group(MediaTrackKind kind) {
        var characteristic = key(kind == MediaTrackKind.AUDIO ? "AVMediaCharacteristicAudible" : "AVMediaCharacteristicLegible");
        return callPPPP(SEND, asset, OBJC.selector("mediaSelectionGroupForMediaCharacteristic:"), characteristic);
    }

    /// Returns a checked NSArray element.
    private static MemorySegment at(MemorySegment array, int index) {
        return index < 0 || index >= callLPP(SEND, array, OBJC.selector("count")) ? NULL
                : callPPPL(SEND, array, OBJC.selector("objectAtIndex:"), index);
    }

    /// Copies selection labels before the autorelease pool is drained.
    private @Unmodifiable List<MediaTrack> tracks() {
        var list = new ArrayList<MediaTrack>();
        var video = callPPPP(SEND, asset, OBJC.selector("tracksWithMediaType:"), key("AVMediaTypeVideo"));
        if (callLPP(SEND, video, OBJC.selector("count")) > 0) {
            list.add(new MediaTrack("0", MediaTrackKind.VIDEO, null, null, true, width, height, 0, 0, 0, null));
        }
        for (var kind : List.of(MediaTrackKind.AUDIO, MediaTrackKind.SUBTITLE)) {
            var group = group(kind);
            if (group.equals(NULL)) continue;
            var options = get(group, "options");
            var selected = callPPPP(SEND, get(item, "currentMediaSelection"),
                    OBJC.selector("selectedMediaOptionInMediaSelectionGroup:"), group);
            for (int i = 0; i < callLPP(SEND, options, OBJC.selector("count")); i++) {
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
        try (var pool = OBJC.pool()) {
            var group = group(kind);
            if (group.equals(NULL)) return;
            var option = id == null ? NULL : at(get(group, "options"), Integer.parseInt(id));
            callVPPPP(SEND, item, OBJC.selector("selectMediaOption:inMediaSelectionGroup:"), option, group);
            callbacks.onTracksChanged(generation, tracks());
        }
    }

    /// Updates the audio mixer and playback rate without starting a paused item.
    @Override protected void settings() {
        callVPPF(SEND, player, OBJC.selector("setVolume:"), volume);
        callVPPC(SEND, player, OBJC.selector("setMuted:"), (byte) (muted ? 1 : 0));
        if (playing) callVPPF(SEND, player, OBJC.selector("setRate:"), rate);
    }

    /// Controls the platform's synchronized presentation clock.
    @Override protected void transport(boolean active) {
        callVPP(SEND, player, OBJC.selector(active ? "play" : "pause"));
        if (active) callVPPF(SEND, player, OBJC.selector("setRate:"), rate);
    }

    /// Requests a frame-accurate seek with zero tolerance.
    @Override protected void seek(double seconds) {
        try (var a = Arena.ofConfined()) {
            var target = callTDI(fn("CMTimeMakeWithSeconds"), a, seconds, 1_000_000);
            var zero = fn("kCMTimeZero").reinterpret(TIME.byteSize());
            callVPPTTT(SEND, player, OBJC.selector("seekToTime:toleranceBefore:toleranceAfter:"), target, zero, zero);
            requestFrame();
        }
    }

    /// Advances the paused item by a signed number of frames.
    @Override public boolean stepFrame(int count) {
        if (count != 0) submit(() -> {
            if (!ready || playing || !current()) return;
            callVPPL(SEND, item, OBJC.selector("stepByCount:"), count);
            requestFrame();
        });
        return true;
    }

    /// Detaches the output before releasing the item and asset.
    @Override protected void disposeSource() {
        try (var pool = OBJC.pool()) {
            callVPP(SEND, player, OBJC.selector("pause"));
            if (!output.equals(NULL)) callVPPP(SEND, item, OBJC.selector("removeOutput:"), output);
            for (var object : List.of(player, output, item, asset)) callVPP(SEND, object, OBJC.selector("release"));
            player = output = item = asset = NULL;
        }
    }
}
