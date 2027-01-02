package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.net.WebServer;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Browser host. Construct and run the event loop on the same thread.
@NotNullByDefault
public final class WebPlatformHost extends WebSurfaceOwner implements RemoteEndpointCapability, MultiSessionHostCapability {
    /// Shared controller stream or independent tab stream during session creation.
    private final WebControllers gamepads = new WebControllers();
    /// Independent input scope.
    private @Nullable WebControllers currentPads;

    /// Services owned by the legacy shared loop.
    private final WebHostServices services;
    /// Last interacting tab.
    private @Nullable Connection active;

    /// Returns services belonging to the coordinator loop.
    @Override WebHostServices services() { return services; }

    /// Returns the immutable server settings.
    @Override public WebServerConfig config() { return config; }

    /// Returns native mirror restrictions when present.
    @Override public @Nullable WebMirrorConfig mirror() { return mirror; }

    /// Selects a viewer belonging to the requested window.
    @Override @Nullable Connection viewer(@Nullable WindowSurface owner) {
        if (closed) return null;
        if (active != null && (owner == null || tabs.get(active).window == owner)) return active;
        for (var entry : tabs.entrySet()) {
            if (entry.getValue().window == owner) return entry.getKey();
        }
        return null;
    }

    /// Listener and connection workers owned by this host.
    final WebServer server;
    /// Session policy and resource limits shared by the surfaces.
    final WebServerConfig config;
    /// Serializes UI changes on the creating thread.
    final HostEventLoop loop;
    /// Role policy for a native-owned mirror.
    final @Nullable WebMirrorConfig mirror;
    /// First unused remote pointer identity.
    private int nextPointer = 0x40000000;
    /// Attached peers with input authority.
    private volatile int controllers;
    /// Platform-thread membership notification.
    @Nullable Runnable viewerListener;

    /// Number of interactive connections.
    int controllers() { return controllers; }

    /// Associates raw pointer ownership with its tab.
    @Override void track(Connection peer, WebSurface surface, SurfaceEventListener events, HostPointerEvent event) {
        tabs.get(peer).track(surface, event);
    }

    /// Removes pending gesture captures belonging to a closing surface across all attached peers.
    @Override void releaseCaptures(WebSurface surface) {
        for (var peer : surface.viewers) {
            @Nullable WebTab tab = tabs.get(peer);
            if (tab != null) tab.release(surface);
        }
    }

    /// Allocates distinct high-range identities even for peers using identical pointer IDs.
    @Override int pointer(Connection peer, Wire message) {
        int id = message.integer("pointerId");
        if (mirror == null) return id;
        var ids = tabs.get(peer).pointers;
        if (ids.size() >= 1024 && !ids.containsKey(id)) throw new IllegalArgumentException("Too many pointers");
        if (nextPointer < 0) throw new IllegalArgumentException("Remote pointer namespace exhausted");
        int mapped = ids.computeIfAbsent(id, _ -> nextPointer++);
        String action = message.text("action", "");
        if (action.equals("CANCEL") || action.equals("UP") && message.text("kind","").equals("TOUCH"))
            ids.remove(id);
        return mapped;
    }
    /// Factory for independent tab sessions, absent for mirroring.
    private @Nullable WebSessionHandler handler;
    /// Installed before the isolated listener starts accepting clients.
    private volatile @Nullable WebSessions sessions;
    /// Optional observer invoked on the failing session thread.
    private volatile @Nullable BiConsumer<Long, Throwable> failureHandler;
    /// Tabs attached to the event loop.
    private final Map<Connection, WebTab> tabs = new HashMap<>();
    /// Clipboard for the mirrored primary window.
    private final WebClipboard shared;
    /// Clipboard in scope during a tab callback.
    private @Nullable WebClipboard current;
    /// Single mirrored window, if created.
    private @Nullable WebWindowSurface primary;
    /// Last published number of attached tabs.
    private volatile int connected;
    /// Activation queue exposed only for standalone {@link WebSessionMode#MIRROR_SINGLE_WINDOW}.
    private final @Nullable AppActivationQueue activation;
    /// Last published mirror visibility state used to deduplicate foreground/background transitions.
    private boolean mirrorVisible;
    /// Prevents further sessions after shutdown.
    private boolean closed;
    /// Last identifier assigned to a surface.
    private long sequence;

    /// Listens on a random loopback port with a random token.
    public WebPlatformHost() { this(WebServerConfig.defaults()); }

    /// Binds a mirrored or isolated endpoint. Isolated endpoints wait for a session handler.
    public WebPlatformHost(WebServerConfig config) { this(config, null); }

    /// Starts shared-loop independent tabs with a legacy session factory.
    public WebPlatformHost(WebServerConfig config, @Nullable WebSessionHandler sessionHandler) {
        this(config, config.sessionMode() == WebSessionMode.PER_TAB_INDEPENDENT && !config.isolatedSessions()
                ? Objects.requireNonNull(sessionHandler, "Independent tabs require a session handler")
                : sessionHandler, new WebEventLoop(), null);
    }

    /// Accepts a provider-created loop or borrows an existing loop for a native mirror.
    WebPlatformHost(WebServerConfig config, @Nullable WebSessionHandler sessionHandler, HostEventLoop loop,
                    @Nullable WebMirrorConfig mirror) {
        this.loop = loop;
        this.mirror = mirror;
        check();
        this.config = config;
        if (config.isolatedSessions() && sessionHandler != null) {
            throw new IllegalArgumentException("Use setSessionHandler for isolated browser sessions");
        }
        handler = config.sessionMode() == WebSessionMode.PER_TAB_INDEPENDENT ? sessionHandler : null;
        if (mirror == null && config.sessionMode() == WebSessionMode.MIRROR_SINGLE_WINDOW) {
            activation = new AppActivationQueue();
            activation.emit(new AppActivationEvent.Background());
        } else {
            activation = null;
        }
        shared = new WebClipboard(config, text -> tabs.keySet().forEach(peer -> peer.text(text)));
        server = new WebServer(config, this::connected, this::route, this::disconnected, mirror);
        services = new WebHostServices(this, server);
        if (config.isolatedSessions()) {
            ((WebEventLoop) loop).onExit(this::close);
        } else if (handler != null || config.sessionMode() == WebSessionMode.MIRROR_SINGLE_WINDOW) {
            server.start();
        }
    }

    /// Installs the application factory once, before accepting independent tabs.
    @Override public synchronized void setSessionHandler(BiFunction<PlatformHost, WindowSurface, AutoCloseable> factory) {
        check();
        Objects.requireNonNull(factory);
        if (closed || handler != null || sessions != null || config.sessionMode() != WebSessionMode.PER_TAB_INDEPENDENT) {
            throw new IllegalStateException("No pending independent session listener");
        }
        if (config.isolatedSessions()) sessions = new WebSessions(config, factory, this::sessionFailed);
        else handler = factory::apply;
        server.start();
    }

    /// Receives isolated session failures on their own UI threads. Observers may run concurrently.
    public void setSessionFailureHandler(@Nullable BiConsumer<Long, Throwable> observer) {
        failureHandler = observer;
    }

    /// Reports a failed session without passing the failure to the coordinator.
    private void sessionFailed(long id, Throwable cause) {
        @Nullable var observer = failureHandler;
        if (observer != null) {
            try {
                observer.accept(id, cause);
                return;
            } catch (Throwable error) {
                if (error != cause) cause.addSuppressed(error);
            }
        }
        System.getLogger(WebPlatformHost.class.getName()).log(System.Logger.Level.WARNING,
                "Web session " + id + " failed", cause);
    }

    /// Counts live isolated applications, including those still being initialized or disposed.
    @Override public int activeSessionCount() {
        @Nullable var registry = sessions;
        return registry == null ? 0 : registry.size();
    }

    /// Routes upgrades directly from the transport to the owning UI thread.
    private void connected(Connection peer) {
        @Nullable var registry = sessions;
        if (registry == null) loop.post(() -> open(peer));
        else registry.open(peer, server);
    }

    /// Wakes the departing browser's UI writer even if the coordinator is busy.
    private void disconnected(Connection peer) {
        @Nullable var registry = sessions;
        if (registry == null) loop.post(() -> disconnect(peer));
        else registry.disconnect(peer);
    }

    /// Parse once on the reader. Observers may only negotiate transport and acknowledge frames.
    private void route(Connection peer, String text) {
        try {
            if (!(JSONCodec.parse(text) instanceof Map<?, ?> map)) return;
            Wire wire = new Wire(map);
            if (mirror != null) {
                boolean allowed = switch (wire.type()) {
                    case "client_caps", "display_caps", "frame_ack", "gpu_ack" -> true;
                    case "controller_connected", "controller_disconnected", "controller_state",
                            "pointer_lock_change", "fullscreen_change",
                            "pointer", "key", "ime", "drop", "close_request" -> peer.role() == WebMirrorRole.INTERACTIVE;
                    case "metrics" -> mirror.allowRemoteResize() && peer.role() == WebMirrorRole.INTERACTIVE;
                    default -> false;
                };
                if (!allowed) return;
            }
            @Nullable var registry = sessions;
            if (registry == null) loop.post(() -> receive(peer, wire));
            else registry.route(peer, wire);
        } catch (IllegalArgumentException malformed) {
            peer.close();
        }
    }

    /// Stable browser backend identifier.
    @Override public String name() { return "web"; }
    /// Returns the host thread event loop.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Monotonic time for frame and input timestamps.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// TCP port, or -1 on Unix sockets.
    public int port() { return server.port(); }
    /// Publishes a public favicon.ico for subsequent page loads. The server copies the supplied ICO bytes.
    public void setFavicon(byte[] ico) {
        check();
        server.setFavicon(ico);
    }

    /// Public base address without credentials.
    public @Nullable URI baseURI() { return server.baseURI(); }
    /// Initial browser navigation URL, including credentials when required.
    public @Nullable URI authenticatedURI() {
        @Nullable URI base = baseURI();
        return base == null || authToken() == null ? base : base.resolve("/?token=" + authToken());
    }
    /// Authenticated TCP address, absent for Unix sockets.
    @Override public @Nullable URI endpointURI() { return authenticatedURI(); }
    /// Bound Unix socket name, absent for TCP.
    @Override public @Nullable Path unixSocketPath() { return server.unixSocketPath(); }
    /// Bearer credential for the initial navigation.
    public @Nullable String authToken() { return config.authToken(); }
    /// Number of tabs attached to the platform loop.
    public int connectedClientCount() { return config.isolatedSessions() ? activeSessionCount() : connected; }

    /// Exposes endpoint discovery and the current session clipboard.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WakeLockCapability.class) return type.cast(services.wake);
        if (type == AppActivationCapability.class && activation != null) return type.cast(activation);
        if (type == NavigationHistoryCapability.class && handler != null) return type.cast(services.history);
        if (type == MultiSessionHostCapability.class && config.isolatedSessions()) return type.cast(this);
        if (type == FileDialogCapability.class || type == FileDownloadCapability.class) return type.cast(services.files);
        if (type == DesktopLaunchCapability.class) return type.cast(this);
        if (type == SystemAppearanceCapability.class || type == RemoteEndpointCapability.class) return type.cast(this);
        if (type == PlatformBehaviorCapability.class && mirror == null) return type.cast(services.behaviorCapability);
        if (type == ControllerCapability.class) return type.cast(currentPads == null ? gamepads : currentPads);
        if (type == ClipboardCapability.class) return type.cast(current == null ? shared : current);
        return null;
    }

    /// Allocates a host-local surface identifier.
    @Override public long nextId() { return ++sequence; }

    /// Updates standalone mirror foreground/background state from browser viewer visibility.
    void onMirrorVisibilityChanged(boolean visible) {
        if (activation == null || closed || mirrorVisible == visible) return;
        mirrorVisible = visible;
        activation.emit(visible ? new AppActivationEvent.Foreground() : new AppActivationEvent.Background());
    }

    /// Creates the primary window in mirrored mode on the host thread.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        check();
        if (closed || config.sessionMode() != WebSessionMode.MIRROR_SINGLE_WINDOW || primary != null && !primary.closed())
            throw new IllegalStateException("Cannot create another primary window");
        primary = new WebWindowSurface(this, descriptor.title(), descriptor.initialLogicalSize());
        tabs.forEach((peer, tab) -> connect(peer, tab, primary));
        return primary;
    }

    /// Attaches a peer and replays the window state.
    private void connect(Connection peer, WebTab tab, WebWindowSurface window) {
        tab.window = window;
        window.join(peer);
    }

    /// Starts a tab session or joins the mirrored window when available.
    private void open(Connection peer) {
        if (closed) return;
        WebTab tab = new WebTab(handler == null ? shared : new WebClipboard(config, peer::text),
                handler == null ? gamepads : new WebControllers());
        tabs.put(peer, tab);
        active = peer;
        current = tab.clipboard;
        currentPads = tab.pads;
        try {
            if (handler != null) {
                var window = new WebWindowSurface(this, "Oruto", new Size(1024, 768));
                connect(peer, tab, window);
                try {
                    tab.scope = handler.onSessionOpened(this, window);
                } catch (RuntimeException | Error ex) {
                    tabs.remove(peer);
                    if (active == peer) active = tabs.keySet().stream().findFirst().orElse(null);
                    connected = tabs.size();
                    window.leave(peer);
                    window.close();
                    tab.clipboard.close();
                    throw ex;
                }
            } else if (primary != null && !primary.closed()) connect(peer, tab, primary);
            else peer.text(Wire.message("hello", 0, "title", "Oruto", "webgpu", false, "webgl2", false));
            tab.pads.join(peer);
            if (handler == null && tab.clipboard.observing() && peer.role() == WebMirrorRole.INTERACTIVE)
                peer.text(Wire.message("clipboard_watch", 0, "enabled", true));
            if (peer.role() == WebMirrorRole.INTERACTIVE) controllers++;
            connected = tabs.size();
            if (viewerListener != null) viewerListener.run();
        } finally {
            current = null;
            currentPads = null;
        }
    }

    /// Routes a browser message within its originating clipboard context.
    private void receive(Connection peer, Wire wire) {
        @Nullable WebTab tab = tabs.get(peer);
        if (tab == null) return;
        current = tab.clipboard;
        currentPads = tab.pads;
        try {
            boolean isInteractiveEvent = wire.type().equals("pointer") || wire.type().equals("key") || wire.flag("focused");
            if (isInteractiveEvent) active = peer;
            if (mirror == null && peer.role() == WebMirrorRole.INTERACTIVE) {
                if (wire.type().equals("client_caps")) {
                    boolean apply = active == null || active == peer || active.role() != WebMirrorRole.INTERACTIVE;
                    services.recordClientPlatform(peer, tab, wire.text("clientPlatform", ""), true, apply);
                } else if (isInteractiveEvent && tab.clientBehavior != null) {
                    services.applyBehavior(tab.clientBehavior);
                }
            }
            services.receive(peer, tab, wire);
        } catch (IllegalArgumentException malformed) {
            peer.close();
        } finally {
            current = null;
            currentPads = null;
        }
    }

    /// Releases the departing tab and any independent window it owns.
    private void disconnect(Connection peer) {
        @Nullable WebTab tab = tabs.remove(peer);
        if (tab == null) return;
        if (peer.role() == WebMirrorRole.INTERACTIVE) controllers--;
        connected = tabs.size();
        if (active == peer) active = tabs.keySet().stream().findFirst().orElse(null);
        tab.pads.leave(peer);
        services.files.disconnect(peer);
        if (viewerListener != null) viewerListener.run();
        if (tab.window == null) return;
        if (!closed) tab.cancelCaptures();
        tab.window.leave(peer);
        if (handler == null) return;
        try {
            if (tab.scope != null) tab.scope.close();
        } catch (Exception failure) {
            throw new IllegalStateException("Session cleanup failed", failure);
        } finally {
            tab.window.close();
            tab.clipboard.close();
        }
    }

    /// Stops the listener and waits for isolated sessions to retire on their own threads.
    @Override public synchronized void close() {
        if (!config.isolatedSessions()) check();
        if (closed) return;
        services.wake.releaseAll();
        closed = true;
        if (mirror == null) loop.requestExit();
        @Nullable var registry = sessions;
        if (registry != null) registry.shutdown(server);
        else server.close();
        @Nullable RuntimeException failure = null;
        for (Connection peer : List.copyOf(tabs.keySet())) {
            try { disconnect(peer); }
            catch (RuntimeException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        services.appearanceListener = null;
        services.behaviorListener = null;
        if (activation != null) activation.close();
        try {
            gamepads.setListener(null);
            shared.close();
            if (primary != null) primary.close();
        } finally {
            services.files.close();
        }
        if (failure != null) throw failure;
    }
}
