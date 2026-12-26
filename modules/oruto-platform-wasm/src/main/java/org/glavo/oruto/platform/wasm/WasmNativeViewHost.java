package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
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
        var slot = new Slot(++sequence, config);
        slots.add(slot);
        return slot;
    }

    /// Removes all documents and listeners even when the window closes before unmount.
    @Override public void close() {
        closed = true;
        while (!slots.isEmpty()) slots.getLast().close();
    }

    /// Owns one iframe and its message channel.
    @NotNullByDefault
    private final class Slot implements NativeViewHandle, WebIframeSlotCapability {
        /// Frame name and message routing key.
        private final int id;
        /// Browser element and event subscriptions.
        private final JSObject binding;
        /// Receiver for the attached engine.
        private @Nullable BiConsumer<String, String> listener;
        /// Last committed layout.
        private @Nullable NativeViewPlacement placement;
        /// Retired children ignore late calls.
        private boolean removed;

        /// Routes messages from this frame only.
        Slot(int id, NativeViewSlotConfig config) {
            this.id = id;
            binding = create(canvas, id, JSString.of(config.label()), config.transparentBackground(), event -> {
                if (listener != null) listener.accept(event.get("channel", String.class), event.get("payload", String.class));
            });
        }

        /// Stable frame identity.
        @Override public long viewId() { return id; }

        /// Exposes the DOM transport while mounted.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return !removed && type == WebIframeSlotCapability.class ? type.cast(this) : null;
        }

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

        /// Navigates to an absolute web URL or an empty document.
        @Override public void setUrl(String url) {
            var uri = URI.create(url);
            if (!url.equals("about:blank") && (uri.getHost() == null ||
                    !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))))
                throw new IllegalArgumentException("Invalid iframe URL");
            if (!removed) navigate(binding, JSString.of(url), false);
        }

        /// Replaces the sandboxed inline document.
        @Override public void setHtml(String html) {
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

        /// Transfers keyboard input to the frame.
        @Override public void requestFocus() { if (!removed) focus(binding); }

        /// Browsers do not forward sandboxed child key events to the host.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {}

        /// Retires the channel before removing the element.
        @Override public void close() {
            if (removed) return;
            removed = true;
            listener = null;
            slots.remove(this);
            remove(binding);
        }
    }

    /// Tracks the canvas viewport independently of layout commits and device scale.
    @JS.Coerce
    @JS(args = {"canvas", "id", "label", "transparent", "receive"}, value = """
            const frame = document.createElement("iframe");
            frame.name = String(id);
            frame.title = label;
            frame.referrerPolicy = "no-referrer";
            frame.setAttribute("sandbox", "allow-scripts allow-forms");
            Object.assign(frame.style, {position:"fixed", border:"0", display:"none", transformOrigin:"0 0",
                background:transparent ? "transparent" : "white"});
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
            window.addEventListener("message", event => {
                const m = event.data;
                if (event.source === frame.contentWindow && event.origin === slot.origin && m?.id === id &&
                    typeof m.channel === "string" && typeof m.payload === "string") receive(m);
            }, options);
            document.body.append(frame);
            return slot;
            """)
    private static native JSObject create(JSObject canvas, int id, JSString label, boolean transparent,
                                          Consumer<JSObject> receive);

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
    @JS(args = {"slot"}, value = "slot.events.abort(); slot.frame.remove();")
    private static native void remove(JSObject slot);
}
