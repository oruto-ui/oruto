package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.platform.web.internal.net.Connection;
import java.util.*;
import java.util.function.*;
import java.net.URI;
import java.nio.file.Path;
import java.io.UncheckedIOException;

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
            if (slot.video != null && slot.placement != null) slot.video.replay.values().forEach(peer::text);
        }
    }
    /// Accepts messages only from the slot's own interactive session.
    void receive(Connection peer, Wire message) {
        if (window.host.mirror() != null || !window.viewers.contains(peer) || peer.role() != WebMirrorRole.INTERACTIVE) return;
        @Nullable var slot = slots.get(message.number("id", -1).longValue());
        if (slot == null) return;
        if (slot.video != null && message.type().equals("native_view_video_event")) {
            slot.video.receive(message);
        } else if (slot.listener != null && message.type().equals("native_view_message")) {
            slot.listener.accept(message.text("channel", ""), message.text("payload", ""));
        }
    }
    /// Removes all children.
    void close() { for (var slot : List.copyOf(slots.values())) slot.close(); }

    /// Window-local document or video placement.
    @NotNullByDefault
    private final class Slot implements NativeViewHandle, WebIframeSlotCapability {
        /// Playback transport only on interactive video slots.
        final @Nullable Video video;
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
        Slot(long id, NativeViewSlotConfig config) {
            this.id = id;
            this.config = config;
            video = config.kind() == NativeViewSlotKind.VIDEO && window.host.mirror() == null ? new Video(id) : null;
        }
        /// Slot identity.
        @Override public long viewId() { return id; }
        /// Mirrors never receive embedded documents.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (window.host.mirror() != null || !slots.containsKey(id)) return null;
            if (video != null) return type == WebVideoSlotCapability.class ? type.cast(video) : null;
            return type == WebIframeSlotCapability.class ? type.cast(this) : null;
        }
        /// Converts physical edges to CSS units.
        @Override public void updatePlacement(NativeViewPlacement p) {
            var r = p.physicalBounds();
            var c = p.physicalClip();
            float s = p.scaleFactor();
            var next = Wire.message("native_view_update", window.id, "id", id, "x", r.x()/s, "y", r.y()/s,
                    "w", r.width()/s, "h", r.height()/s, "clipX", c.x()/s, "clipY", c.y()/s,
                    "clipW", c.width()/s, "clipH", c.height()/s, "visible", p.visible(), "occluded", p.occludedByModal(),
                    "label", config.label(), "transparent", config.transparentBackground(), "kind", config.kind().name());
            if (next.equals(placement) || !slots.containsKey(id)) return;
            boolean first = placement == null;
            window.broadcast(placement = next);
            if (first && video != null) video.replay.values().forEach(window::broadcast);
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
            if (window.host.mirror() != null || !slots.containsKey(id)) return;
            clearFrame();
            if (inline) framePath = window.host.services().server.publishFrame(value);
            window.broadcast(document = Wire.message("native_view_iframe", window.id, "id", id,
                    "url", framePath == null ? value : framePath));
        }
        /// Revokes the previous document on navigation and removal.
        private void clearFrame() {
            if (framePath != null) window.host.services().server.removeFrame(framePath);
            framePath = null;
        }
        /// Sends an ephemeral message.
        @Override public void postMessage(String channel, String payload) {
            if (window.host.mirror() == null && slots.containsKey(id))
                window.broadcast(Wire.message("native_view_iframe", window.id, "id", id, "channel", channel, "payload", payload));
        }
        /// Receives structured frame messages.
        @Override public void setMessageListener(@Nullable BiConsumer<String,String> value) { listener = value; }
        /// Requests focus on the frame element.
        @Override public void requestFocus() {
            if (config.kind() == NativeViewSlotKind.IFRAME && slots.containsKey(id))
                window.broadcast(Wire.message("native_view_iframe", window.id, "id", id, "focus", true));
        }
        /// Stores the optional accelerator preemptor.
        @Override public void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) { preemptor = value; }
        /// Retires routing before notifying clients.
        @Override public void close() {
            if (slots.remove(id) == null) return;
            clearFrame();
            if (video != null) video.dispose();
            listener = null;
            preemptor = null;
            document = placement = null;
            window.broadcast(Wire.message("native_view_remove", window.id, "id", id));
        }
    }

    /// One interactive video element, with ordered replay for newly connected tabs.
    @NotNullByDefault
    private final class Video implements WebVideoSlotCapability {
        /// Owning slot identity.
        private final long id;
        /// Latest controls, followed by the open, seek, track and playback requests.
        private final Map<String, String> replay = new LinkedHashMap<>();
        /// Published local resource, if any.
        private @Nullable String mediaPath;
        /// Current browser load, or absent after stop.
        private long generation = -1;
        /// Active engine event sink.
        private @Nullable WebVideoEventListener listener;

        /// Binds to one native child.
        Video(long id) { this.id = id; }

        /// Retains commands until geometry creates the element, then broadcasts live updates.
        private void command(String op, @Nullable Object... fields) {
            @Nullable var slot = slots.get(id);
            if (slot == null) return;
            @Nullable Object[] args = new @Nullable Object[fields.length + 4];
            args[0] = "id";
            args[1] = id;
            args[2] = "op";
            args[3] = op;
            System.arraycopy(fields, 0, args, 4, fields.length);
            String message = Wire.message("native_view_video", window.id, args);
            if (!op.equals("stop")) replay.put(op.equals("pause") ? "play" : op, message);
            if (slot.placement != null) window.broadcast(message);
        }

        /// Drops source-specific commands and any old local URL.
        private void clearSource() {
            generation = -1;
            replay.remove("open");
            replay.remove("seek");
            replay.remove("track");
            replay.remove("play");
            if (mediaPath != null) window.host.services().server.removeMedia(mediaPath);
            mediaPath = null;
        }

        /// Publishes a replacement only for a live slot.
        private void open(long gen, boolean local, Supplier<String> publish) {
            if (!slots.containsKey(id)) return;
            clearSource();
            try {
                String url = publish.get();
                if (local) mediaPath = url;
                generation = gen;
                command("open", "generation", gen, "url", url);
            } catch (UncheckedIOException | IllegalArgumentException failure) {
                stop();
                // Opening a preconfigured source may run inside a guarded mount.
                window.host.eventLoop().post(() -> {
                    if (listener != null && generation < 0) {
                        listener.onError(gen, "IO_ERROR", "Cannot publish media source");
                    }
                });
            }
        }

        /// Navigates directly to a browser URL.
        @Override public void openUrl(long gen, String url) { open(gen, false, () -> url); }

        /// Serves an immutable payload from this session.
        @Override public void openBytes(long gen, byte[] bytes, @Nullable String mimeType) {
            open(gen, true, () -> window.host.services().server.publishMediaBytes(bytes,
                    Objects.requireNonNullElse(mimeType, "application/octet-stream")));
        }

        /// Streams an opened local file without exposing its path to the tab.
        @Override public void openFile(long gen, Path file, @Nullable String mimeType) {
            open(gen, true, () -> window.host.services().server.publishMediaFile(file, mimeType != null ? mimeType :
                    Objects.requireNonNullElse(java.net.URLConnection.guessContentTypeFromName(file.toString()),
                            "application/octet-stream")));
        }

        /// Starts playback.
        @Override public void play() { command("play"); }
        /// Pauses playback.
        @Override public void pause() { command("pause"); }
        /// Releases the current source.
        @Override public void stop() {
            clearSource();
            command("stop");
        }
        /// Seeks in seconds.
        @Override public void seekToSeconds(double seconds) { command("seek", "seconds", seconds); }
        /// Requests audio gain.
        @Override public void setVolume(float volume) { command("volume", "volume", volume); }
        /// Requests mute.
        @Override public void setMuted(boolean muted) { command("muted", "muted", muted); }
        /// Requests playback speed.
        @Override public void setPlaybackRate(float rate) { command("rate", "rate", rate); }
        /// Requests looping.
        @Override public void setLooping(boolean looping) { command("loop", "loop", looping); }
        /// Requests visual fit.
        @Override public void setObjectFit(String fit) { command("fit", "fit", fit); }
        /// Requests stream selection.
        @Override public void selectTrack(String kind, @Nullable String trackId) {
            command("track", "kind", kind, "trackId", trackId);
        }
        /// Subscribes the attached engine.
        @Override public void setEventListener(@Nullable WebVideoEventListener value) { listener = value; }

        /// Decodes browser text tracks without trusting the shape of a remote message.
        private @Unmodifiable List<WebVideoTrackInfo> tracks(Wire m) {
            if (!(m.fields().get("tracks") instanceof List<?> values)) return List.of();
            var tracks = new ArrayList<WebVideoTrackInfo>();
            for (var value : values) {
                if (!(value instanceof Map<?, ?> fields)) continue;
                var track = new Wire(fields);
                tracks.add(new WebVideoTrackInfo(track.text("id", ""), track.text("kind", "SUBTITLE"),
                        fields.get("label") instanceof String label ? label : null,
                        fields.get("language") instanceof String language ? language : null, track.flag("selected")));
            }
            return List.copyOf(tracks);
        }

        /// Delivers only notifications belonging to the current load.
        private void receive(Wire m) {
            long gen = m.number("gen", m.number("generation", -1)).longValue();
            if (listener == null || generation < 0 || gen != generation) return;
            int width = Math.max(0, m.integer("videoWidth")), height = Math.max(0, m.integer("videoHeight"));
            switch (m.text("event", "")) {
                case "prepared" -> listener.onPrepared(gen, m.number("duration", 0).doubleValue(), width, height, tracks(m));
                case "state" -> listener.onState(gen, m.text("state", ""));
                case "position" -> {
                    double seconds = m.number("position", 0).doubleValue();
                    if (!Double.isFinite(seconds) || seconds < 0) return;
                    replay.put("seek", Wire.message("native_view_video", window.id, "id", id,
                            "op", "seek", "seconds", seconds));
                    listener.onPosition(gen, seconds);
                }
                case "buffered" -> listener.onBuffered(gen, m.number("buffered", 0).doubleValue());
                case "size" -> listener.onVideoSize(gen, width, height);
                case "tracks" -> listener.onTracks(gen, tracks(m));
                case "ended" -> {
                    replay.remove("play");
                    listener.onEnded(gen);
                }
                case "error" -> listener.onError(gen, m.text("code", "INTERNAL"), m.text("message", ""));
            }
        }

        /// Releases all replay state and local media.
        private void dispose() {
            listener = null;
            clearSource();
            replay.clear();
        }
    }
}
