package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.platform.web.internal.net.Connection;
import java.util.*;
import java.util.function.*;
import java.net.URI;

/// Window-scoped DOM slot routing. Mirrors receive geometry only.
@NotNullByDefault
final class WebNativeViewHost implements NativeViewHostCapability {
    /// Owner and isolated peer set.
    private final WebWindowSurface window;
    /// Live slots in insertion order.
    private final Map<Long, Slot> slots = new LinkedHashMap<>();
    /// Per-window monotonic slot IDs.
    private long sequence;

    /// Binds the transport to a single window.
    WebNativeViewHost(WebWindowSurface window) { this.window = window; }
    /// Browser child container.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.WEB_DOM; }
    /// No native window pointer.
    @Override public long parentNativeHandle() { return 0; }
    /// Creates an initially hidden frame.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        if (window.closed()) throw new IllegalStateException("Window closed");
        var slot = new Slot(++sequence, config);
        slots.put(sequence, slot);
        return slot;
    }
    /// Replays state for a late subscriber.
    void join(Connection peer) {
        for (var slot : slots.values()) {
            if (slot.placement != null) peer.text(slot.placement);
            if (slot.document != null) peer.text(slot.document);
        }
    }
    /// Accepts messages only from the slot's own interactive session.
    void receive(Connection peer, Wire message) {
        if (window.host.mirror != null || !window.viewers.contains(peer) || peer.role() != WebMirrorRole.INTERACTIVE) return;
        @Nullable var slot = slots.get(message.number("id", -1).longValue());
        if (slot != null && slot.listener != null)
            slot.listener.accept(message.text("channel", ""), message.text("payload", ""));
    }
    /// Removes all children.
    void close() { for (var slot : List.copyOf(slots.values())) slot.close(); }

    /// Live iframe transport.
    @NotNullByDefault
    private final class Slot implements NativeViewHandle, WebIframeSlotCapability {
        /// Slot identity.
        final long id;
        /// Visual configuration.
        final NativeViewSlotConfig config;
        /// Late join replay data.
        @Nullable String placement, document;
        /// Session-local path while displaying an inline document.
        @Nullable String framePath;
        /// Message listener.
        @Nullable BiConsumer<String,String> listener;
        /// Host accelerator callback.
        @Nullable Predicate<HostKeyEvent> preemptor;
        /// Stores identity and preferences.
        Slot(long id, NativeViewSlotConfig config) { this.id = id; this.config = config; }
        /// Slot identity.
        @Override public long viewId() { return id; }
        /// Mirrors never receive embedded documents.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == WebIframeSlotCapability.class && window.host.mirror == null ? type.cast(this) : null;
        }
        /// Converts physical edges to CSS units.
        @Override public void updatePlacement(NativeViewPlacement p) {
            var r = p.physicalBounds();
            var c = p.physicalClip();
            float s = p.scaleFactor();
            var next = Wire.message("native_view_update", window.id, "id", id, "x", r.x()/s, "y", r.y()/s,
                    "w", r.width()/s, "h", r.height()/s, "clipX", c.x()/s, "clipY", c.y()/s,
                    "clipW", c.width()/s, "clipH", c.height()/s, "visible", p.visible(), "occluded", p.occludedByModal(),
                    "label", config.label(), "transparent", config.transparentBackground());
            if (!next.equals(placement) && slots.containsKey(id)) window.broadcast(placement = next);
        }
        /// Navigates only to web URLs.
        @Override public void setUrl(String url) {
            var uri = URI.create(url);
            if (!url.equals("about:blank") && (uri.getHost() == null ||
                    !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))))
                throw new IllegalArgumentException("Invalid iframe URL");
            document(url, false);
        }
        /// Serves inline HTML under its own sandbox policy.
        @Override public void setHtml(String html) { document(html, true); }
        /// Retains only the latest navigation for late subscribers.
        private void document(String value, boolean inline) {
            if (window.host.mirror != null || !slots.containsKey(id)) return;
            clearFrame();
            if (inline) framePath = window.host.server.publishFrame(value);
            window.broadcast(document = Wire.message("native_view_iframe", window.id, "id", id,
                    "url", framePath == null ? value : framePath));
        }
        /// Revokes the previous document on navigation and removal.
        private void clearFrame() {
            if (framePath != null) window.host.server.removeFrame(framePath);
            framePath = null;
        }
        /// Sends an ephemeral message.
        @Override public void postMessage(String channel, String payload) {
            if (window.host.mirror == null && slots.containsKey(id))
                window.broadcast(Wire.message("native_view_iframe", window.id, "id", id, "channel", channel, "payload", payload));
        }
        /// Receives structured frame messages.
        @Override public void setMessageListener(@Nullable BiConsumer<String,String> value) { listener = value; }
        /// Requests focus on the frame element.
        @Override public void requestFocus() {
            if (slots.containsKey(id)) window.broadcast(Wire.message("native_view_iframe", window.id, "id", id, "focus", true));
        }
        /// Stores the optional accelerator preemptor.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) { preemptor = value; }
        /// Retires routing before notifying clients.
        @Override public void close() {
            if (slots.remove(id) == null) return;
            clearFrame();
            listener = null;
            preemptor = null;
            document = placement = null;
            window.broadcast(Wire.message("native_view_remove", window.id, "id", id));
        }
    }
}
