package cloud.oruto.platform.web;

import cloud.oruto.base.geometry.Size;
import cloud.oruto.platform.web.internal.net.Connection;
import cloud.oruto.platform.web.internal.net.WebServer;
import cloud.oruto.platform.web.internal.protocol.JsonCodec;
import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.dialog.FileDialogCapability;
import cloud.oruto.spi.dialog.FileDownloadCapability;
import java.util.function.Consumer;
import cloud.oruto.spi.surface.WindowSurface;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Browser host. Construct and run the event loop on the same thread.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebPlatformHost implements PlatformHost, RemoteEndpointCapability, SystemAppearanceCapability {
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
    private final WebServer server;
    /// Session policy and resource limits shared by the surfaces.
    final WebServerConfig config;
    /// Serializes UI changes on the creating thread.
    final WebEventLoop loop = new WebEventLoop();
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
        /// Clipboard shared with the window session.
        final WebClipboard clipboard;
        /// Surface joined by this tab, if already available.
        @Nullable WebWindowSurface window;
        /// Application resources owned by an independent tab.
        @Nullable AutoCloseable scope;

        /// Associates a tab with its clipboard before the window opens.
        Tab(WebClipboard clipboard) { this.clipboard = clipboard; }
    }

    /// Listens on a random loopback port with a random token.
    public WebPlatformHost() { this(WebServerConfig.defaults()); }

    /// Starts a mirrored session.
    public WebPlatformHost(WebServerConfig config) { this(config, null); }

    /// Independent tabs require a session factory.
    public WebPlatformHost(WebServerConfig config, @Nullable WebSessionHandler sessionHandler) {
        this.config = config;
        files = new WebFiles(this);
        handler = config.sessionMode() == WebSessionMode.PER_TAB_INDEPENDENT
                ? Objects.requireNonNull(sessionHandler, "Independent tabs require a session handler") : null;
        shared = new WebClipboard(config, text -> tabs.keySet().forEach(peer -> peer.text(text)));
        server = new WebServer(config, peer -> loop.post(() -> open(peer)),
                (peer, text) -> loop.post(() -> receive(peer, text)), peer -> loop.post(() -> disconnect(peer)));
        server.start();
    }

    /// Stable browser backend identifier.
    @Override public String name() { return "web"; }
    /// Returns the host thread event loop.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Monotonic time for frame and input timestamps.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// TCP port, or -1 on Unix sockets.
    public int port() { return server.port(); }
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
        if (type == SystemAppearanceCapability.class || type == RemoteEndpointCapability.class) return type.cast(this);
        if (type == ClipboardCapability.class) return type.cast(current == null ? shared : current);
        return null;
    }

    /// Allocates a host-local surface identifier.
    long nextId() { return ++sequence; }

    /// Creates the primary window in mirrored mode on the host thread.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        loop.check();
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
        Tab tab = new Tab(handler == null ? shared : new WebClipboard(config, peer::text));
        tabs.put(peer, tab);
        active = peer;
        current = tab.clipboard;
        try {
            if (handler != null) {
                var window = new WebWindowSurface(this, "Oruto", new Size(1024, 768));
                connect(peer, tab, window);
                tab.scope = handler.onSessionOpened(this, window);
            } else if (primary != null && !primary.closed()) connect(peer, tab, primary);
            else peer.text(Wire.message("hello", 0, "title", "Oruto"));
            connected = tabs.size();
        } finally {
            current = null;
        }
    }

    /// Routes a browser message within its originating clipboard context.
    private void receive(Connection peer, String text) {
        @Nullable Tab tab = tabs.get(peer);
        if (tab == null) return;
        current = tab.clipboard;
        try {
            if (!(JsonCodec.parse(text) instanceof Map<?, ?> map)) return;
            Wire wire = new Wire(map);
            if (wire.type().equals("pointer") || wire.type().equals("key") || wire.flag("focused")) active = peer;
            if (wire.type().equals("appearance")) appearance(wire);
            else if (wire.type().equals("file_dialog_result")) files.result(peer, wire);
            else if (wire.type().equals("clipboard_data")) tab.clipboard.receive(wire);
            else if (tab.window != null) tab.window.route(peer, wire);
        } catch (IllegalArgumentException malformed) {
            peer.close();
        } finally {
            current = null;
        }
    }

    /// Releases the departing tab and any independent window it owns.
    private void disconnect(Connection peer) {
        @Nullable Tab tab = tabs.remove(peer);
        if (tab == null) return;
        connected = tabs.size();
        if (active == peer) active = tabs.keySet().stream().findFirst().orElse(null);
        files.disconnect(peer);
        if (tab.window == null) return;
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
        loop.check();
        if (closed) return;
        closed = true;
        loop.requestExit();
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
            shared.close();
            if (primary != null) primary.close();
        } finally {
            files.close();
        }
        if (failure != null) throw failure;
    }
}
