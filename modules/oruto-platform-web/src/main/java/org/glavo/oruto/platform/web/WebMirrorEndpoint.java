package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/// A browser view of a native window. Mutations run on the supplied platform loop.
@NotNullByDefault
public final class WebMirrorEndpoint implements AutoCloseable {
    /// Transport owner borrowing the native loop.
    private final WebPlatformHost host;
    /// Authentication and resize policy.
    private final WebMirrorConfig config;
    /// Primary browser presentation surface.
    private final WebWindowSurface window;
    /// Native popup identities mapped to browser surfaces.
    private final Map<Long, PopupSurface> popups = new HashMap<>();
    /// Optional listener notified when {@link #hasObservers()} transitions.
    private @Nullable Consumer<Boolean> observerPresenceListener;
    /// Last boolean observer-presence value delivered to {@link #observerPresenceListener}.
    private boolean lastObserverPresence;
    /// Optional application viewer listener wrapped while observer-presence tracking is active.
    private @Nullable Runnable userViewerListener;

    /// Binds immediately on the native event loop thread.
    public WebMirrorEndpoint(WebMirrorConfig config, HostEventLoop hostLoop, SurfaceMetrics initialMetrics,
                             String title, SurfaceEventListener inputTarget) {
        this.config = config;
        Objects.requireNonNull(inputTarget);
        var descriptor = new WindowDescriptor(title, initialMetrics.logicalSize(), false, false);
        host = new WebPlatformHost(config.server(), null, hostLoop, config);
        try {
            window = (WebWindowSurface) host.createWindow(descriptor);
            syncMetrics(initialMetrics);
            forward(window, inputTarget);
        } catch (RuntimeException | Error failure) {
            host.close();
            throw failure;
        }
    }

    /// Browser visibility and disconnects must never suspend the native window.
    private static void forward(Surface surface, SurfaceEventListener target) {
        surface.setEventListener(new SurfaceEventListener() {
            @Override public void onPointerEvent(HostPointerEvent event) { target.onPointerEvent(event); }
            @Override public void onKeyEvent(HostKeyEvent event) { target.onKeyEvent(event); }
            @Override public void onCloseRequested() { target.onCloseRequested(); }
            @Override public void onMetricsChanged(SurfaceMetrics metrics) { target.onMetricsChanged(metrics); }
        });
    }

    /// Forms the initial navigation link.
    private URI uri(String token) {
        return Objects.requireNonNullElse(host.baseURI(), URI.create("/")).resolve("/?token=" + token);
    }

    /// Relative to the proxy origin when using a Unix socket.
    public URI observeURI() { return uri(config.observeToken()); }
    /// Privileged link, absent in observation-only mode.
    public @Nullable URI controlURI() { return config.controlToken() == null ? null : uri(config.controlToken()); }
    /// Bound filesystem address, absent on TCP.
    public @Nullable Path unixSocketPath() { return host.unixSocketPath(); }
    /// Bound TCP port or -1 on Unix sockets.
    public int port() { return host.port(); }
    /// Publishes a public favicon.ico for subsequent mirror page loads.
    public void setFavicon(byte[] ico) { host.setFavicon(ico); }

    /// Target for independent raster or GPU presentation.
    public Surface mirrorSurface() { return window; }
    /// Total attached peers.
    public int viewerCount() { return host.connectedClientCount(); }
    /// Fast visibility test for the rendering thread.
    public boolean hasViewers() { return viewerCount() != 0; }
    /// Peers permitted to interact.
    public int controllerCount() { return host.controllers(); }
    /// Peers restricted to observation.
    public int observerCount() { return viewerCount() - controllerCount(); }
    /// Reports whether at least one {@code OBSERVE_ONLY} peer is attached.
    public boolean hasObservers() { return observerCount() > 0; }
    /// Replaces the platform-thread membership callback.
    public void setViewerListener(@Nullable Runnable listener) {
        host.check();
        userViewerListener = listener;
        syncViewerHook();
    }
    /// Observes transitions of {@link #hasObservers()} on the platform thread.
    /// Emits the current state immediately on install and {@code false} on {@link #close()}.
    public void setObserverPresenceListener(@Nullable Consumer<Boolean> listener) {
        host.check();
        observerPresenceListener = listener;
        syncViewerHook();
        if (listener != null) {
            lastObserverPresence = hasObservers();
            listener.accept(lastObserverPresence);
        } else {
            lastObserverPresence = false;
        }
    }
    /// Connects the underlying host listener to both user and observer-presence callbacks.
    private void syncViewerHook() {
        if (userViewerListener == null && observerPresenceListener == null) {
            host.viewerListener = null;
            return;
        }
        host.viewerListener = () -> {
            if (observerPresenceListener != null) {
                boolean present = hasObservers();
                if (present != lastObserverPresence) {
                    lastObserverPresence = present;
                    observerPresenceListener.accept(present);
                }
            }
            if (userViewerListener != null) userViewerListener.run();
        };
    }

    /// Publishes native geometry and reflows owned popups.
    public void syncMetrics(SurfaceMetrics metrics) {
        host.check();
        if (metrics.equals(window.metrics())) return;
        window.syncMetrics(metrics);
        window.popups.values().forEach(WebPopupSurface::reflow);
    }

    /// Updates the title in all tabs.
    public void setTitle(String title) { host.check(); window.setTitle(title); }

    /// Creates an independently rendered child.
    public Surface openMirrorPopup(long popupId, PopupAnchor anchor, Size size) {
        host.check();
        if (popups.containsKey(popupId)) throw new IllegalArgumentException("Duplicate popup");
        var popup = window.createPopup(anchor, size);
        popups.put(popupId, popup);
        return popup;
    }

    /// Routes child input to its own UI writer.
    public Surface openMirrorPopup(long popupId, PopupAnchor anchor, Size size, SurfaceEventListener target) {
        var popup = openMirrorPopup(popupId, anchor, size);
        forward(popup, target);
        return popup;
    }

    /// Updates placement in owner-relative coordinates.
    public void repositionMirrorPopup(long popupId, PopupAnchor anchor, Size size) {
        host.check();
        Objects.requireNonNull(popups.get(popupId)).reposition(anchor, size);
    }

    /// Retires a child and its streams.
    public void closeMirrorPopup(long popupId) {
        host.check();
        @Nullable var popup = popups.remove(popupId);
        if (popup != null) popup.close();
    }

    /// Closes all peers without requesting native loop exit.
    @Override public void close() {
        @Nullable var observer = observerPresenceListener;
        boolean notifyCleared = observer != null && lastObserverPresence;
        observerPresenceListener = null;
        lastObserverPresence = false;
        userViewerListener = null;
        host.viewerListener = null;
        popups.clear();
        host.close();
        if (notifyCleared) observer.accept(false);
    }
}
