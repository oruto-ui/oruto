package cloud.oruto.platform.web;

import cloud.oruto.base.geometry.*;
import cloud.oruto.platform.web.internal.net.Connection;
import cloud.oruto.spi.a11y.AccessibilityCapability;
import cloud.oruto.spi.ime.ImeInputCapability;
import cloud.oruto.spi.surface.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retained surface with per-viewer delivery and demand-driven paint scheduling.
@NotNullByDefault
abstract class WebSurface implements Surface {
    /// Host owning the event thread.
    final WebPlatformHost host;
    /// Stable routing identifier within the host.
    final long id;
    /// Tabs receiving this surface.
    final Set<Connection> viewers = new HashSet<>();
    /// Retained pixels and per-tab delivery state.
    final WebFrames frames;
    /// Surface-local IME and accessibility bridge.
    final WebInput input;
    /// Whether a paint wakeup is already queued.
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /// Latest logical and physical viewport.
    private volatile SurfaceMetrics metrics;
    /// Delay policy for subsequent wakeups.
    private volatile FramePacingConfig pacing = FramePacingConfig.DEFAULT;
    /// Current presentation eligibility.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Application callbacks while a session is installed.
    private @Nullable SurfaceEventListener listener;

    /// Creates an active surface at the initial pixel scale.
    WebSurface(WebPlatformHost host, Size size, float scale) {
        this.host = host;
        id = host.nextId();
        frames = new WebFrames(id, host.config.pngCompressionLevel());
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
    @Override public void setFramePacing(FramePacingConfig config) { pacing = config; }
    /// Replaces or removes the application event sink.
    @Override public void setEventListener(@Nullable SurfaceEventListener listener) { this.listener = listener; }
    /// Offers software presentation, IME and accessibility.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == SoftwarePresentCapability.class) return type.cast(frames);
        if (type == ImeInputCapability.class || type == AccessibilityCapability.class) return type.cast(input);
        return null;
    }

    /// Coalesces pending paint requests and skips inactive surfaces.
    @Override public void requestWakeup() {
        if (state != SurfaceLifecycleState.ACTIVE || !scheduled.compareAndSet(false, true)) return;
        long delay = switch (pacing.mode()) {
            case UNCAPPED -> 0;
            case CAPPED -> Math.max(1, 1000 / pacing.maxFps());
            default -> 16;
        };
        CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS, host.loop::post).execute(() -> {
            scheduled.set(false);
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
        frames.attach(peer);
        input.replay(peer);
    }

    /// Drops all subscriptions owned by this tab.
    void leave(Connection peer) {
        viewers.remove(peer);
        frames.detach(peer);
        input.detach(peer);
    }

    /// Publishes changed logical dimensions or pixel density.
    void resize(Size size, float scale) {
        var next = dimensions(size, scale);
        if (next.equals(metrics)) return;
        metrics = next;
        if (listener != null) listener.onMetricsChanged(next);
    }

    /// Updates presentation eligibility until the surface closes.
    void visible(boolean visible) {
        var next = visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
        if (closed() || state == next) return;
        state = next;
        if (listener != null) listener.onLifecycleChanged(next);
    }

    /// Dispatches acknowledgements and browser input on the host thread.
    void receive(Connection peer, Wire m) {
        if (closed()) return;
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
            case "pointer" -> events.onPointerEvent(new HostPointerEvent(m.integer("pointerId"),
                    HostPointerKind.valueOf(m.text("kind", "MOUSE")), HostPointerAction.valueOf(m.text("action", "MOVE")),
                    m.coordinate("x", 0), m.coordinate("y", 0), m.coordinate("scrollDeltaX", 0),
                    m.coordinate("scrollDeltaY", 0), m.integer("button"), m.integer("buttonsMask"),
                    m.integer("modifiersMask"), host.nanoTime()));
            case "key" -> events.onKeyEvent(new HostKeyEvent(HostKeyAction.valueOf(m.text("action", "DOWN")),
                    m.integer("virtualKeyCode"), m.integer("scanCode"), m.fields().get("text") instanceof String s ? s : null,
                    m.integer("modifiersMask"), host.nanoTime()));
            default -> input.receive(peer, m);
        }
    }

    /// Stops delivery and detaches all remaining viewers on the host thread.
    @Override public void close() {
        host.loop.check();
        if (closed()) return;
        state = SurfaceLifecycleState.CLOSED;
        frames.close();
        for (Connection peer : List.copyOf(viewers)) input.detach(peer);
        viewers.clear();
        if (listener != null) listener.onLifecycleChanged(state);
        listener = null;
    }
}
