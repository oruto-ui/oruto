package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import org.jetbrains.annotations.Unmodifiable;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// Sandbox-isolated DOM children positioned over a browser canvas.
@NotNullByDefault
final class WasmNativeViewHost implements NativeViewHostCapability, AutoCloseable {
    /// Current presentation element.
    private JSObject canvas;
    /// Children still accepting browser events.
    private final ArrayList<Slot> slots = new ArrayList<>();
    /// Slot names are never reused within a window.
    private int sequence;
    /// Disallows new children after window teardown.
    private boolean closed;

    /// Binds the host without installing any listeners until the first child mounts.
    WasmNativeViewHost(JSObject canvas) { this.canvas = canvas; }

    /// Keeps live documents attached when switching renderers.
    void replaceCanvas(JSObject canvas) {
        this.canvas = canvas;
        for (var slot : slots) rebind(slot.binding, canvas);
    }

    /// Browser child container.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.WEB_DOM; }

    /// DOM elements have no native pointer.
    @Override public long parentNativeHandle() { return 0; }

    /// Creates a hidden document until the first layout commit.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        if (closed) throw new IllegalStateException("Window closed");
        Slot slot = switch (config.kind()) {
            case IFRAME -> new IframeSlot(++sequence, config);
            case VIDEO -> new VideoSlot(++sequence, config);
        };
        slots.add(slot);
        return slot;
    }

    /// Removes all documents and listeners even when the window closes before unmount.
    @Override public void close() {
        closed = true;
        while (!slots.isEmpty()) slots.getLast().close();
    }

    /// Shared native placement and canvas alignment.
    @NotNullByDefault
    private abstract class Slot implements NativeViewHandle {
        /// Frame name and message routing key.
        private final int id;
        /// Browser element and event subscriptions.
        final JSObject binding;
        /// Last committed layout.
        private @Nullable NativeViewPlacement placement;
        /// Retired children ignore late calls.
        boolean removed;

        /// Routes messages from this frame only.
        Slot(int id, NativeViewSlotConfig config) {
            this.id = id;
            binding = create(canvas, id, JSString.of(config.label()), config.transparentBackground(),
                    config.kind() == NativeViewSlotKind.VIDEO, this::receive);
        }

        /// Stable frame identity.
        @Override public long viewId() { return id; }

        /// Delivers messages to the active transport.
        abstract void receive(JSObject event);

        /// Disconnects the attached engine.
        abstract void disconnect();

        /// Converts physical edges to the logical canvas coordinate system.
        @Override public void updatePlacement(NativeViewPlacement next) {
            if (removed || next.equals(placement)) return;
            placement = next;
            var r = next.physicalBounds();
            var c = next.physicalClip();
            float s = next.scaleFactor();
            place(binding, r.x()/s, r.y()/s, r.width()/s, r.height()/s,
                    (c.y()-r.y())/s, (r.right()-c.right())/s, (r.bottom()-c.bottom())/s, (c.x()-r.x())/s,
                    next.visible() && !next.occludedByModal() && !c.isEmpty());
        }

        /// Transfers keyboard input to the frame.
        @Override public void requestFocus() { if (!removed) focus(binding); }

        /// Browsers do not forward sandboxed child key events to the host.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {}

        /// Retires the channel before removing the element.
        @Override public void close() {
            if (removed) return;
            removed = true;
            disconnect();
            slots.remove(this);
            remove(binding);
        }
    }

    /// Sandboxed document and message channel.
    @NotNullByDefault
    private final class IframeSlot extends Slot implements WebIframeSlotCapability {
        /// Receiver for the attached engine.
        private @Nullable BiConsumer<String, String> listener;

        /// Creates the document element.
        IframeSlot(int id, NativeViewSlotConfig config) { super(id, config); }

        /// Exposes the document transport while mounted.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return !removed && type == WebIframeSlotCapability.class ? type.cast(this) : null;
        }

        /// Routes a structured message from this frame.
        @Override void receive(JSObject event) {
            if (listener != null) listener.accept(event.get("channel", String.class), event.get("payload", String.class));
        }

        /// Drops the document listener.
        @Override void disconnect() { listener = null; }

        /// Navigates to an absolute web URL or an empty document.
        @Override public void setURL(String url) {
            var uri = URI.create(url);
            if (!url.equals("about:blank") && (uri.getHost() == null ||
                    !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))))
                throw new IllegalArgumentException("Invalid iframe URL");
            if (!removed) navigate(binding, JSString.of(url), false);
        }

        /// Replaces the sandboxed inline document.
        @Override public void setHTML(String html) {
            if (!removed) navigate(binding, JSString.of(html), true);
        }

        /// Sends a structured application message.
        @Override public void postMessage(String channel, String payload) {
            if (!removed) send(binding, JSString.of(channel), JSString.of(payload));
        }

        /// Replaces the attached engine's receiver.
        @Override public void setMessageListener(@Nullable BiConsumer<String, String> value) {
            if (!removed) listener = value;
        }

    }

    /// Browser video with event-driven playback and a revocable byte source.
    @NotNullByDefault
    private final class VideoSlot extends Slot implements WebVideoSlotCapability {
        /// Attached playback controller.
        private @Nullable WebVideoEventListener listener;
        /// Active load generation filtering stale browser events.
        private long generation = -1;

        /// Creates a pointer-transparent video.
        VideoSlot(int id, NativeViewSlotConfig config) { super(id, config); }

        /// Exposes only the video capability.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return !removed && type == WebVideoSlotCapability.class ? type.cast(this) : null;
        }

        /// Replaces the event sink.
        @Override public void setEventListener(@Nullable WebVideoEventListener value) {
            if (!removed) listener = value;
        }

        /// Releases callbacks before revoking the media URL.
        @Override void disconnect() { listener = null; }

        /// Copies stream metadata without retaining browser objects.
        private @Unmodifiable List<WebVideoTrackInfo> tracks(JSObject event) {
            var result = new ArrayList<WebVideoTrackInfo>();
            eachTrack(event, track -> result.add(new WebVideoTrackInfo(track.get("id", String.class),
                    track.get("kind", String.class), track.get("label", String.class),
                    track.get("language", String.class), track.get("selected", Boolean.class))));
            return List.copyOf(result);
        }

        /// Forwards metadata and clock changes on the browser writer.
        @Override void receive(JSObject event) {
            if (listener == null || removed) return;
            long gen = event.get("gen", Double.class).longValue();
            if (generation < 0 || gen != generation) return;
            switch (event.get("event", String.class)) {
                case "prepared" -> listener.onPrepared(gen, event.get("duration", Double.class),
                        event.get("videoWidth", Integer.class), event.get("videoHeight", Integer.class), tracks(event));
                case "state" -> listener.onState(gen, event.get("state", String.class));
                case "position" -> {
                    double seconds = event.get("position", Double.class);
                    if (!Double.isFinite(seconds) || seconds < 0) return;
                    listener.onPosition(gen, seconds);
                }
                case "buffered" -> listener.onBuffered(gen, event.get("buffered", Double.class));
                case "size" -> listener.onVideoSize(gen, event.get("videoWidth", Integer.class),
                        event.get("videoHeight", Integer.class));
                case "tracks" -> listener.onTracks(gen, tracks(event));
                case "ended" -> listener.onEnded(gen);
                case "error" -> listener.onError(gen, event.get("code", String.class), event.get("message", String.class));
            }
        }

        /// Opens a browser URL.
        @Override public void openURL(long gen, String url) {
            if (removed) return;
            generation = gen;
            loadURL(binding, gen, url);
        }

        /// Creates a browser-owned Blob from the encoded payload.
        @Override public void openBytes(long gen, byte[] data, @Nullable String mimeType) {
            if (removed) return;
            generation = gen;
            loadBytes(binding, gen, data, mimeType == null ? "" : mimeType);
        }

        /// Browser-local applications cannot open host paths.
        @Override public void openFile(long gen, Path path, @Nullable String mimeType) {
            stop();
            if (listener != null) listener.onError(gen, "UNSUPPORTED_SOURCE",
                    "Local file paths are not supported in WebAssembly");
        }

        /// Sends a single command while the DOM element is attached.
        private void command(String op, double value, String text) {
            if (!removed) control(binding, op, value, text);
        }

        /// Starts playback.
        @Override public void play() { command("play", 0, ""); }
        /// Pauses playback.
        @Override public void pause() { command("pause", 0, ""); }
        /// Releases the active source.
        @Override public void stop() { command("stop", 0, ""); }
        /// Updates the playback clock.
        @Override public void seekToSeconds(double seconds) { command("seek", seconds, ""); }
        /// Updates audio gain.
        @Override public void setVolume(float volume) { command("volume", volume, ""); }
        /// Silences playback.
        @Override public void setMuted(boolean muted) { command("muted", muted ? 1 : 0, ""); }
        /// Updates playback speed.
        @Override public void setPlaybackRate(float rate) { command("rate", rate, ""); }
        /// Updates looping.
        @Override public void setLooping(boolean looping) { command("loop", looping ? 1 : 0, ""); }
        /// Selects object fit.
        @Override public void setObjectFit(String fit) { command("fit", 0, fit); }
        /// Updates subtitle selection.
        @Override public void selectTrack(String kind, @Nullable String trackId) {
            if ("SUBTITLE".equals(kind)) command("track", 0, trackId == null ? "" : trackId);
        }
    }

    /// Enumerates the track snapshot synchronously.
    @JS.Coerce
    @JS(args = {"event", "receive"}, value = "for (const track of event.tracks) receive(track);")
    private static native void eachTrack(JSObject event, Consumer<JSObject> receive);

    /// Loads a URL using the shared DOM controller.
    @JS.Coerce
    @JS(args = {"slot", "generation", "url"}, value = "slot.video({op:'open', generation, url});")
    private static native void loadURL(JSObject slot, double generation, String url);

    /// Transfers encoded bytes only once per source.
    @JS.Coerce
    @JS(args = {"slot", "generation", "bytes", "mimeType"},
            value = "slot.video({op:'open', generation, bytes, mimeType});")
    private static native void loadBytes(JSObject slot, double generation, byte[] bytes, String mimeType);

    /// Maps scalar controls to the common browser command vocabulary.
    @JS.Coerce
    @JS(args = {"slot", "op", "value", "text"}, value = """
            switch (op) {
                case "seek": slot.video({op, seconds:value}); break;
                case "track": slot.video({op, trackId:text || null}); break;
                case "fit": slot.video({op, fit:text}); break;
                case "loop": case "muted": slot.video({op, [op]:!!value}); break;
                default: slot.video({op, [op]:value});
            }
            """)
    private static native void control(JSObject slot, String op, double value, String text);

    /// Tracks the canvas viewport independently of layout commits and device scale.
    @JS.Coerce
    @JS(args = {"canvas", "id", "label", "transparent", "video", "receive"}, value = VideoScript.SOURCE + """
            const frame = document.createElement(video ? "video" : "iframe");
            frame.name = String(id);
            frame.title = label;
            frame.referrerPolicy = "no-referrer";
            if (!video) frame.setAttribute("sandbox", "allow-scripts allow-forms");
            Object.assign(frame.style, {position:"fixed", border:"0", display:"none", transformOrigin:"0 0",
                background:video || transparent ? "transparent" : "white"});
            const events = new AbortController();
            const options = {signal:events.signal, capture:true};
            const slot = {frame, canvas, events, id, origin:null, x:0, y:0, visible:false};
            slot.align = () => {
                const c = slot.canvas, r = c.getBoundingClientRect();
                if (!slot.visible || !r.width || !r.height || !c.clientWidth || !c.clientHeight) {
                    frame.style.display = "none";
                    return;
                }
                const sx = r.width / c.clientWidth, sy = r.height / c.clientHeight;
                Object.assign(frame.style, {display:"block", left:(r.left + slot.x * sx) + "px",
                    top:(r.top + slot.y * sy) + "px", transform:"scale(" + sx + "," + sy + ")"});
            };
            window.addEventListener("scroll", slot.align, options);
            window.addEventListener("resize", slot.align, options);
            if (video) slot.video = bindVideo(frame, receive);
            else window.addEventListener("message", event => {
                const m = event.data;
                if (event.source === frame.contentWindow && event.origin === slot.origin && m?.id === id &&
                    typeof m.channel === "string" && typeof m.payload === "string") receive(m);
            }, options);
            document.body.append(frame);
            return slot;
            """)
    private static native JSObject create(JSObject canvas, int id, JSString label, boolean transparent,
                                          boolean video, Consumer<JSObject> receive);

    /// Reanchors a live child without navigating it.
    @JS(args = {"slot", "canvas"}, value = "slot.canvas = canvas; slot.align();")
    private static native void rebind(JSObject slot, JSObject canvas);

    /// Applies rectangular clipping and modal visibility.
    @JS.Coerce
    @JS(args = {"slot", "x", "y", "w", "h", "top", "right", "bottom", "left", "visible"}, value = """
            Object.assign(slot, {x, y, visible});
            const insets = [top, right, bottom, left].map(n => Math.max(0, n) + "px").join(" ");
            Object.assign(slot.frame.style, {width:w + "px", height:h + "px", clipPath:"inset(" + insets + ")"});
            slot.align();
            """)
    private static native void place(JSObject slot, float x, float y, float w, float h,
                                     float top, float right, float bottom, float left, boolean visible);

    /// Inline and same-origin documents cannot access the host page.
    @JS.Coerce
    @JS(args = {"slot", "value", "inline"}, value = """
            const frame = slot.frame, url = new URL(inline ? "about:blank" : value);
            const external = url.origin !== location.origin && url.origin !== "null";
            slot.origin = external ? url.origin : "null";
            frame.setAttribute("sandbox", external ? "allow-scripts allow-forms allow-same-origin" : "allow-scripts allow-forms");
            if (inline) frame.srcdoc = value;
            else {
                frame.removeAttribute("srcdoc");
                frame.src = url.href;
            }
            """)
    private static native void navigate(JSObject slot, JSString value, boolean inline);

    /// Opaque sandbox origins require wildcard delivery to the specific child window.
    @JS(args = {"slot", "channel", "payload"}, value = """
            if (slot.origin) slot.frame.contentWindow?.postMessage({id:slot.id, channel, payload},
                slot.origin === "null" ? "*" : slot.origin);
            """)
    private static native void send(JSObject slot, JSString channel, JSString payload);

    /// Focuses the child without scrolling the host.
    @JS(args = {"slot"}, value = "slot.frame.focus({preventScroll:true});")
    private static native void focus(JSObject slot);

    /// Disconnects listeners and the child browsing context.
    @JS(args = {"slot"}, value = "slot.events.abort(); slot.video?.({op:'stop'}); slot.frame.remove();")
    private static native void remove(JSObject slot);
}
