package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.net.WebServer;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One browser connection with its own platform thread, capabilities and initial viewport.
@NotNullByDefault
public final class WebSessionHost extends WebSurfaceOwner {
    /// Unique within the listening endpoint.
    private final long sessionId;
    /// Only recipient of this session's messages.
    private final Connection peer;
    /// Immutable browser policy.
    private final WebServerConfig config;
    /// Constructed on the session thread before accepting input.
    private final WebEventLoop loop = new WebEventLoop();
    /// File and preference state owned by this session.
    private final WebHostServices services;
    /// All browser input and pending operations for this connection.
    private final WebTab tab;
    /// Cross-thread disconnect and application exit guard.
    private final AtomicBoolean closing = new AtomicBoolean();
    /// Surface and request identity sequence local to this connection.
    private long sequence;

    /// Binds a new platform to an authenticated peer on its own thread.
    WebSessionHost(long sessionId, Connection peer, WebServerConfig config, WebServer server) {
        this.sessionId = sessionId;
        this.peer = peer;
        this.config = config;
        services = new WebHostServices(this, server);
        tab = new WebTab(new WebClipboard(config, peer::text), new WebControllers());
    }

    /// Starts and retires the application on this thread even when a callback throws.
    void run(BiFunction<PlatformHost, WindowSurface, AutoCloseable> handler) throws Exception {
        var files = services.files;
        var window = new WebWindowSurface(this, "Oruto", new Size(1024, 768));
        AutoCloseable application = this::releaseApplication;
        try (files; window; application) {
            if (closing.get()) return;
            tab.window = window;
            window.join(peer);
            tab.pads.join(peer);
            tab.scope = Objects.requireNonNull(handler.apply(this, window));
            loop.runLoop();
        } finally {
            services.wake.releaseAll();
            services.appearanceListener = null;
            services.behaviorListener = null;
            tab.pads.setListener(null);
            tab.pads.leave(peer);
            tab.window = null;
        }
    }

    /// Unblocks pending browser operations before application shutdown waits for background tasks.
    private void releaseApplication() throws Exception {
        close();
        @Nullable var scope = tab.scope;
        tab.scope = null;
        try (scope) {
            services.files.disconnect(peer);
            tab.clipboard.close();
            tab.cancelCaptures();
        }
    }

    /// Routes a parsed message directly to this connection's single writer.
    void post(Wire wire) {
        loop.post(() -> {
            if (wire.type().equals("client_caps")) {
                services.recordClientPlatform(peer, tab, wire.text("clientPlatform", ""), true, true);
            }
            services.receive(peer, tab, wire);
        });
    }

    /// Returns this session's stable diagnostic identifier.
    public long sessionId() { return sessionId; }

    /// Browser backend identifier used by application launch defaults.
    @Override public String name() { return "web"; }

    /// Returns this session's UI queue.
    @Override public HostEventLoop eventLoop() { return loop; }

    /// Monotonic clock for UI and presentation deadlines.
    @Override public long nanoTime() { return System.nanoTime(); }

    /// Returns the endpoint's immutable settings.
    @Override public WebServerConfig config() { return config; }

    /// Returns the session-local browser services.
    @Override WebHostServices services() { return services; }

    /// Allocates identifiers within the connection.
    @Override public long nextId() { return ++sequence; }

    /// The session handler receives the only top-level window.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        throw new UnsupportedOperationException("Use the supplied browser window or create a popup");
    }

    /// Only a window in this session can initiate file and URI operations.
    @Override @Nullable Connection viewer(@Nullable WindowSurface owner) {
        return !closing.get() && (owner == null || owner == tab.window) ? peer : null;
    }

    /// Exposes stable capabilities even outside input callbacks.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WakeLockCapability.class) return type.cast(services.wake);
        if (type == ControllerCapability.class) return type.cast(tab.pads);
        if (type == ClipboardCapability.class) return type.cast(tab.clipboard);
        if (type == DesktopLaunchCapability.class || type == SystemAppearanceCapability.class) return type.cast(this);
        if (type == PlatformBehaviorCapability.class) return type.cast(services.behaviorCapability);
        if (type == FileDialogCapability.class || type == FileDownloadCapability.class) return type.cast(services.files);
        return null;
    }

    /// Tracks gestures until release or disconnect.
    @Override void track(Connection peer, WebSurface surface, SurfaceEventListener events, HostPointerEvent event) {
        tab.track(surface, event);
    }

    /// Retires gestures belonging to a closed surface.
    @Override void releaseCaptures(WebSurface surface) { tab.release(surface); }

    /// Requests owner-thread teardown without waiting for callbacks on another thread.
    @Override public void close() {
        if (closing.compareAndSet(false, true)) loop.requestExit();
    }
}
