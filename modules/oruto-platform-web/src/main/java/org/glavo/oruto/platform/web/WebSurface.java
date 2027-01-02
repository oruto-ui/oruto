package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.surface.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained surface with per-viewer delivery and demand-driven paint scheduling.
@NotNullByDefault
abstract class WebSurface implements Surface, HibernationCapability, CursorCapability, DropTargetCapability {
    /// Frame submission is independent of the UI event loop.
    @Override public boolean supportsIndependentPresentation() { return true; }

    /// Sampling period for independent animation ticks.
    @Override public long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(16_666_667L);
    }

    /// Host owning the event thread.
    final WebSurfaceOwner host;
    /// Stable routing identifier within the host.
    final long id;
    /// Tabs receiving this surface.
    final Set<Connection> viewers = new HashSet<>();
    /// Retained pixels and per-tab delivery state.
    final WebFrames frames;
    /// Negotiates presentation with every attached viewer.
    private final WebGPUSession gpu = new WebGPUSession(this);
    /// Surface-local IME and accessibility bridge.
    final WebInput input;
    /// Whether a paint wakeup is already queued.
    /// Shared frame-pacing wakeup coordinator.
    private final PacedWakeupController pacingController = new PacedWakeupController();
    /// Latest logical and physical viewport.
    private volatile SurfaceMetrics metrics;
    /// Current presentation eligibility.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Application callbacks while a session is installed.
    private @Nullable SurfaceEventListener listener;

    /// Last advertised pointer shape.
    private CursorShape cursor = CursorShape.DEFAULT;
    /// Optional drop receiver.
    private @Nullable DropTargetHandler dropHandler;

    /// Publishes pointer changes to current viewers.
    @Override public void setCursor(CursorShape shape) {
        if (cursor == shape) return;
        cursor = shape;
        broadcast(cursorMessage());
    }

    /// Maps platform-neutral shapes to CSS cursor names.
    private String cursorMessage() {
        String css = switch (cursor) {
            case RESIZE_EW -> "ew-resize";
            case RESIZE_NS -> "ns-resize";
            case RESIZE_NESW -> "nesw-resize";
            case RESIZE_NWSE -> "nwse-resize";
            default -> cursor.name().toLowerCase(Locale.ROOT).replace('_', '-');
        };
        return Wire.message("cursor", id, "cursor", css);
    }

    /// Installs the window-local receiver.
    @Override public void setDropHandler(@Nullable DropTargetHandler handler) { dropHandler = handler; }

    /// Creates an active surface at the initial pixel scale.
    WebSurface(WebSurfaceOwner host, Size size, float scale) {
        this.host = host;
        id = host.nextId();
        frames = new WebFrames(id, host.config().rasterCompressionMode(), host.config().deflateCompressionLevel());
        input = new WebInput(this);
        metrics = dimensions(size, scale);
    }

    /// Converts logical extents to bounded physical dimensions.
    private static SurfaceMetrics dimensions(Size size, float scale) {
        int w = Math.round(size.width() * scale), h = Math.round(size.height() * scale);
        if (!WebFrames.valid(w, h) || scale < 0.1f || scale > 16)
            throw new IllegalArgumentException("Invalid surface dimensions");
        return new SurfaceMetrics(size, new IntSize(w, h), scale, Rect.EMPTY);
    }

    /// Returns the wire identifier.
    @Override public long surfaceId() { return id; }
    /// The surface is never rebound to a different window.
    @Override public long surfaceGeneration() { return 1; }
    /// Returns the most recent viewport metrics.
    @Override public SurfaceMetrics metrics() { return metrics; }
    /// Reports visibility and final closure.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }
    /// Selects the pacing policy for future paint requests.
    @Override public void setFramePacing(FramePacingConfig config) { pacingController.setFramePacing(config); }
    /// Replaces or removes the application event sink.
    @Override public void setEventListener(@Nullable SurfaceEventListener listener) { this.listener = listener; }
    /// Offers software presentation, IME and accessibility.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.oruto.spi.controller.ControllerCapability.class) return host.queryCapability(type);
        if (type == HibernationCapability.class || type == CursorCapability.class || type == DropTargetCapability.class) return type.cast(this);
        if (type == RemoteGPUCapability.class) return type.cast(gpu);
        if (type == SoftwarePresentCapability.class) return type.cast(frames);
        if (type == IMEInputCapability.class || type == AccessibilityCapability.class) return type.cast(input);
        return null;
    }

    /// Coalesces pending paint requests and skips inactive surfaces.
    @Override public void requestWakeup() {
        if (state != SurfaceLifecycleState.ACTIVE || !pacingController.requestWakeup()) return;
        long delay = switch (pacingController.framePacing().mode()) {
            case UNCAPPED -> 0;
            case CAPPED -> Math.max(1, 1000 / pacingController.framePacing().maxFps());
            default -> gpu.streaming() ? 8 : 16;
        };
        CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS, host.eventLoop()::post).execute(() -> {
            pacingController.clearPending();
            pacingController.markPresented(System.nanoTime());
            if (state == SurfaceLifecycleState.ACTIVE && listener != null) listener.onPaintRequested();
        });
    }

    /// Returns whether the surface has been permanently retired.
    boolean closed() { return state == SurfaceLifecycleState.CLOSED; }

    /// Queues a control message for every viewer.
    void broadcast(String message) { viewers.forEach(peer -> peer.text(message)); }

    /// Starts delivery with retained pixels and current input state.
    void join(Connection peer) {
        viewers.add(peer);
        peer.text(cursorMessage());
        gpu.join(peer);
        frames.attach(peer);
        input.replay(peer);
    }

    /// Drops all subscriptions owned by this tab.
    void leave(Connection peer) {
        viewers.remove(peer);
        frames.detach(peer);
        gpu.leave(peer);
        input.detach(peer);
        if (viewers.isEmpty()) suspendStorage();
    }

    /// Drains presentation before releasing both pixel buffers.
    @Override public void hibernate() { suspendStorage(); }

    /// Releases this canvas independently from child surfaces.
    private void suspendStorage() {
        host.check();
        if (closed() || state == SurfaceLifecycleState.HIBERNATED) return;
        state = SurfaceLifecycleState.HIBERNATED;
        gpu.reset();
        try {
            if (listener != null) listener.onLifecycleChanged(state);
        } finally {
            if (state == SurfaceLifecycleState.HIBERNATED) frames.hibernate();
        }
    }

    /// Allows a fresh presentation after idle hibernation.
    @Override public void resume() {
        host.check();
        visible(true);
    }

    /// Publishes changed logical dimensions or pixel density.
    void syncMetrics(SurfaceMetrics next) {
        if (next.equals(metrics)) return;
        metrics = next;
        broadcast(Wire.message("mirror_metrics", id, "width", next.logicalSize().width(),
                "height", next.logicalSize().height(), "scaleFactor", next.scaleFactor()));
    }

    /// Applies client-controlled viewport changes.
    void resize(Size size, float scale) {
        var next = dimensions(size, scale);
        if (next.equals(metrics)) return;
        metrics = next;
        if (listener != null) listener.onMetricsChanged(next);
    }

    /// Updates presentation eligibility until the surface closes.
    void visible(boolean visible) {
        var next = visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
        if (closed() || state == next || !visible && state == SurfaceLifecycleState.HIBERNATED) return;
        if (visible) frames.resume();
        state = next;
        if (listener != null) listener.onLifecycleChanged(next);
    }

    /// Dispatches acknowledgements and browser input on the host thread.
    void receive(Connection peer, Wire m) {
        if (closed()) return;
        if (m.type().equals("client_caps")) {
            frames.updateClientCaps(peer, m.flag("deflateRaw"));
        }
        if (gpu.receive(peer, m)) return;
        if (m.type().equals("drop")) {
            if (dropHandler != null) host.services().files.drop(m, dropHandler);
            return;
        }
        if (m.type().equals("frame_ack")) {
            frames.acknowledge(peer, m.number("frameId", -1).longValue());
            return;
        }
        @Nullable SurfaceEventListener events = listener;
        if (events == null) {
            input.receive(peer, m);
            return;
        }
        switch (m.type()) {
            case "focus" -> events.onFocusChanged(m.flag("focused"));
            case "close_request" -> events.onCloseRequested();
            case "pointer" -> {
                var action = HostPointerAction.valueOf(m.text("action", "MOVE"));
                boolean scroll = action == HostPointerAction.SCROLL
                        || action == HostPointerAction.MAGNIFY || action == HostPointerAction.ROTATE;
                var kind = HostPointerKind.valueOf(m.text("kind", "MOUSE"));
                int buttons = m.integer("buttonsMask");
                var tool = kind != HostPointerKind.PEN ? HostStylusTool.NONE
                        : (buttons & 32) != 0 || m.flag("eraser") ? HostStylusTool.ERASER : HostStylusTool.TIP;
                var event = new HostPointerEvent(host.pointer(peer, m), kind,
                        action, m.coordinate("x", 0), m.coordinate("y", 0), m.coordinate("scrollDeltaX", 0),
                        m.coordinate("scrollDeltaY", 0), m.integer("button"), buttons,
                        m.integer("modifiersMask"), host.nanoTime(),
                        scroll ? HostScrollSource.valueOf(m.text("scrollSource", "UNKNOWN")) : HostScrollSource.UNKNOWN,
                        scroll ? HostScrollPhase.valueOf(m.text("scrollPhase", "NONE")) : HostScrollPhase.NONE,
                        scroll && m.flag("preciseScroll"), scroll && m.flag("momentumScroll"),
                        scroll ? m.coordinate("gestureScale", 1) : 1,
                        scroll ? m.coordinate("gestureRotationRadians", 0) : 0,
                        tool, m.coordinate("pressure", buttons == 0 ? 0 : 1),
                        (float) Math.toRadians(m.coordinate("tiltX", 0)),
                        (float) Math.toRadians(m.coordinate("tiltY", 0)),
                        (float) Math.toRadians(m.coordinate("twist", 0)),
                        m.coordinate("movementX", 0), m.coordinate("movementY", 0));
                host.track(peer, this, events, event);
                events.onPointerEvent(event);
            }
            case "key" -> {
                @Nullable String text = m.fields().get("text") instanceof String s ? s : null;
                @Nullable String logical = m.fields().get("logicalCharacter") instanceof String s ? s : null;
                @Nullable String shifted = m.fields().get("shiftedLogicalCharacter") instanceof String s ? s : null;
                int hid = m.integer("hidUsageCode");
                boolean altGraph = m.fields().get("altGraph") instanceof Boolean b && b;
                events.onKeyEvent(new HostKeyEvent(HostKeyAction.valueOf(m.text("action", "DOWN")),
                        m.integer("virtualKeyCode"), m.integer("scanCode"), text,
                        m.integer("modifiersMask"), host.nanoTime(), hid, logical, shifted, altGraph));
            }
            default -> input.receive(peer, m);
        }
    }

    /// Current event listener, or null after shutdown.
    @Nullable SurfaceEventListener currentListener() { return listener; }

    /// Stops delivery and detaches all remaining viewers on the host thread.
    @Override public void close() {
        host.check();
        if (closed()) return;
        state = SurfaceLifecycleState.CLOSED;
        host.releaseCaptures(this);
        dropHandler = null;
        gpu.reset();
        frames.close();
        for (Connection peer : List.copyOf(viewers)) input.detach(peer);
        viewers.clear();
        if (listener != null) listener.onLifecycleChanged(state);
        listener = null;
    }
}
