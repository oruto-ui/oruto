package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.net.WebServer;
import org.glavo.oruto.platform.web.internal.protocol.JsonCodec;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import java.util.function.Consumer;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Browser host. Construct and run the event loop on the same thread.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebPlatformHost implements PlatformHost, DesktopLaunchCapability, RemoteEndpointCapability, SystemAppearanceCapability {
    /// Shared controller stream or independent tab stream during session creation.
    private final WebControllers gamepads = new WebControllers();
    /// Independent input scope.
    private @Nullable WebControllers currentPads;

    /// Host-scoped staging area and pending dialogs.
    final WebFiles files;
    /// Latest browser preferences.
    private SystemAppearance appearance = SystemAppearance.DEFAULT;
    /// Optional application notification.
    private @Nullable Consumer<SystemAppearance> appearanceListener;
    /// Last interacting tab.
    private @Nullable Connection active;

    /// Returns the latest preferences received from the browser.
    @Override public SystemAppearance currentAppearance() { return appearance; }

    /// Replaces the preference change listener.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        appearanceListener = listener;
    }

    /// Publishes changed snapshots on the host thread.
    private void appearance(Wire wire) {
        var next = new SystemAppearance(ColorScheme.valueOf(wire.text("colorScheme", "LIGHT")),
                wire.flag("highContrast"), wire.flag("reducedMotion"));
        if (next.equals(appearance)) return;
        appearance = next;
        if (appearanceListener != null) appearanceListener.accept(next);
    }

    /// Selects a viewer belonging to the requested window.
    @Nullable Connection viewer(@Nullable WindowSurface owner) {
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

    /// Rejects mutations outside the owning loop.
    void check() {
        if (!loop.isPlatformThread()) throw new IllegalStateException("Not the platform thread");
    }

    /// Pending pointer capture tied to its owning surface so closing a popup drops stale cancellation callbacks.
    @NotNullByDefault
    private record Capture(WebSurface surface, Runnable cancel) {}

    /// Cancels unfinished remote gestures without affecting native pointers.
    void track(Connection peer, WebSurface surface, SurfaceEventListener events, HostPointerEvent event) {
        var captures = tabs.get(peer).captures;
        int id = event.pointerId();
        switch (event.action()) {
            case DOWN -> captures.put(id, new Capture(surface, () -> {
                if (surface.closed()) return;
                @Nullable var current = surface.currentListener();
                if (current == null) return;
                current.onPointerEvent(new HostPointerEvent(id, event.kind(),
                        HostPointerAction.CANCEL, event.logicalX(), event.logicalY(), 0, 0, 0, 0, 0, nanoTime()));
            }));
            case CANCEL -> captures.remove(id);
            case UP -> { if (event.buttonsMask() == 0) captures.remove(id); }
            default -> {}
        }
    }

    /// Removes pending gesture captures belonging to a closing surface across all attached peers.
    void releaseCaptures(WebSurface surface) {
        for (var peer : surface.viewers) {
            @Nullable Tab tab = tabs.get(peer);
            if (tab != null) tab.captures.values().removeIf(c -> c.surface() == surface);
        }
    }

    /// Allocates distinct high-range identities even for peers using identical pointer IDs.
    int pointer(Connection peer, Wire message) {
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
    private final @Nullable WebSessionHandler handler;
    /// Tabs attached to the event loop.
    private final Map<Connection, Tab> tabs = new HashMap<>();
    /// Clipboard for the mirrored primary window.
    private final WebClipboard shared;
    /// Clipboard in scope during a tab callback.
    private @Nullable WebClipboard current;
    /// Single mirrored window, if created.
    private @Nullable WebWindowSurface primary;
    /// Last published number of attached tabs.
    private volatile int connected;
    /// Prevents further sessions after shutdown.
    private boolean closed;
    /// Last identifier assigned to a surface.
    private long sequence;

    /// One independently disposable browser connection.
    @NotNullByDefault
    private static final class Tab {
        /// Stable remote input identities until contact ends.
        final Map<Integer, Integer> pointers = new HashMap<>();
        /// Gesture captures requiring cancellation on disconnect.
        final Map<Integer, Capture> captures = new HashMap<>();
        /// Clipboard shared with the window session.
        final WebClipboard clipboard;
        /// Input stream for this session.
        final WebControllers pads;
        /// Surface joined by this tab, if already available.
        @Nullable WebWindowSurface window;
        /// Application resources owned by an independent tab.
        @Nullable AutoCloseable scope;

        /// Associates a tab with its clipboard before the window opens.
        Tab(WebClipboard clipboard, WebControllers pads) { this.clipboard = clipboard; this.pads = pads; }
    }

    /// Listens on a random loopback port with a random token.
    public WebPlatformHost() { this(WebServerConfig.defaults()); }

    /// Starts a mirrored session.
    public WebPlatformHost(WebServerConfig config) { this(config, null); }

    /// Independent tabs require a session factory.
    public WebPlatformHost(WebServerConfig config, @Nullable WebSessionHandler sessionHandler) {
        this(config, sessionHandler, new WebEventLoop(), null);
    }

    /// Borrows an existing loop for a native mirror.
    WebPlatformHost(WebServerConfig config, @Nullable WebSessionHandler sessionHandler, HostEventLoop loop,
                    @Nullable WebMirrorConfig mirror) {
        this.loop = loop;
        this.mirror = mirror;
        check();
        this.config = config;
        files = new WebFiles(this);
        handler = config.sessionMode() == WebSessionMode.PER_TAB_INDEPENDENT
                ? Objects.requireNonNull(sessionHandler, "Independent tabs require a session handler") : null;
        shared = new WebClipboard(config, text -> tabs.keySet().forEach(peer -> peer.text(text)));
        server = new WebServer(config, peer -> loop.post(() -> open(peer)),
                this::route, peer -> loop.post(() -> disconnect(peer)), mirror);
        server.start();
    }

    /// Parse once on the reader. Observers may only negotiate transport and acknowledge frames.
    private void route(Connection peer, String text) {
        try {
            if (!(JsonCodec.parse(text) instanceof Map<?, ?> map)) return;
            Wire wire = new Wire(map);
            if (mirror != null) {
                boolean allowed = switch (wire.type()) {
                    case "client_caps", "frame_ack", "gpu_ack" -> true;
                    case "controller_connected", "controller_disconnected", "controller_state",
                            "pointer", "key", "ime", "drop", "close_request" -> peer.role() == WebMirrorRole.INTERACTIVE;
                    case "metrics" -> mirror.allowRemoteResize() && peer.role() == WebMirrorRole.INTERACTIVE;
                    default -> false;
                };
                if (!allowed) return;
            }
            loop.post(() -> receive(peer, wire));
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
    public @Nullable URI baseUri() { return server.baseUri(); }
    /// Initial browser navigation URL, including credentials when required.
    public @Nullable URI authenticatedUri() {
        @Nullable URI base = baseUri();
        return base == null || authToken() == null ? base : base.resolve("/?token=" + authToken());
    }
    /// Authenticated TCP address, absent for Unix sockets.
    @Override public @Nullable URI endpointUri() { return authenticatedUri(); }
    /// Bound Unix socket name, absent for TCP.
    @Override public @Nullable Path unixSocketPath() { return server.unixSocketPath(); }
    /// Bearer credential for the initial navigation.
    public @Nullable String authToken() { return config.authToken(); }
    /// Number of tabs attached to the platform loop.
    public int connectedClientCount() { return connected; }

    /// Exposes endpoint discovery and the current session clipboard.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == FileDialogCapability.class || type == FileDownloadCapability.class) return type.cast(files);
        if (type == DesktopLaunchCapability.class) return type.cast(this);
        if (type == SystemAppearanceCapability.class || type == RemoteEndpointCapability.class) return type.cast(this);
        if (type == ControllerCapability.class) return type.cast(currentPads == null ? gamepads : currentPads);
        if (type == ClipboardCapability.class) return type.cast(current == null ? shared : current);
        return null;
    }

    /// Allocates a host-local surface identifier.
    long nextId() { return ++sequence; }

    /// Creates the primary window in mirrored mode on the host thread.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        check();
        if (closed || handler != null || primary != null && !primary.closed())
            throw new IllegalStateException("Cannot create another primary window");
        primary = new WebWindowSurface(this, descriptor.title(), descriptor.initialLogicalSize());
        tabs.forEach((peer, tab) -> connect(peer, tab, primary));
        return primary;
    }

    /// Attaches a peer and replays the window state.
    private void connect(Connection peer, Tab tab, WebWindowSurface window) {
        tab.window = window;
        window.join(peer);
    }

    /// Starts a tab session or joins the mirrored window when available.
    private void open(Connection peer) {
        if (closed) return;
        Tab tab = new Tab(handler == null ? shared : new WebClipboard(config, peer::text),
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
        @Nullable Tab tab = tabs.get(peer);
        if (tab == null) return;
        current = tab.clipboard;
        currentPads = tab.pads;
        try {
            if (wire.type().equals("pointer") || wire.type().equals("key") || wire.flag("focused")) active = peer;
            if (wire.type().startsWith("controller_")) tab.pads.receive(peer, wire);
            else if (wire.type().equals("appearance")) appearance(wire);
            else if (wire.type().equals("file_dialog_result")) files.result(peer, wire);
            else if (wire.type().equals("clipboard_changed")) tab.clipboard.changed();
            else if (wire.type().equals("clipboard_data")) tab.clipboard.receive(wire);
            else if (tab.window != null) tab.window.route(peer, wire);
        } catch (IllegalArgumentException malformed) {
            peer.close();
        } finally {
            current = null;
            currentPads = null;
        }
    }

    /// Releases the departing tab and any independent window it owns.
    private void disconnect(Connection peer) {
        @Nullable Tab tab = tabs.remove(peer);
        if (tab == null) return;
        if (peer.role() == WebMirrorRole.INTERACTIVE) controllers--;
        connected = tabs.size();
        if (active == peer) active = tabs.keySet().stream().findFirst().orElse(null);
        tab.pads.leave(peer);
        files.disconnect(peer);
        if (viewerListener != null) viewerListener.run();
        if (tab.window == null) return;
        if (!closed) tab.captures.values().forEach(c -> c.cancel().run());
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

    /// Stops the listener and disposes every session on the host thread.
    @Override public void close() {
        check();
        if (closed) return;
        closed = true;
        if (mirror == null) loop.requestExit();
        server.close();
        @Nullable RuntimeException failure = null;
        for (Connection peer : List.copyOf(tabs.keySet())) {
            try { disconnect(peer); }
            catch (RuntimeException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
        }
        appearanceListener = null;
        try {
            gamepads.setListener(null);
            shared.close();
            if (primary != null) primary.close();
        } finally {
            files.close();
        }
        if (failure != null) throw failure;
    }

    /// Notifies the active interactive tab. Browser popup policy remains authoritative.
    @Override public CompletableFuture<Boolean> openUri(URI uri) {
        String value = DesktopLaunchCapability.validateExternalUri(uri).toASCIIString();
        @Nullable var tab = viewer(null);
        if (tab == null || tab.role() != WebMirrorRole.INTERACTIVE) return CompletableFuture.completedFuture(false);
        tab.text(Wire.message("open_uri", 0, "uri", value));
        return CompletableFuture.completedFuture(true);
    }

    /// Local paths never cross the browser connection.
    @Override public CompletableFuture<Boolean> openPath(Path path) {
        DesktopLaunchCapability.validateLocalPath(path);
        return CompletableFuture.completedFuture(false);
    }

    /// Browsers cannot reveal server-side files.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) { return openPath(path); }
}
