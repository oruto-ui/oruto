package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;

/// A browser view of a native window. Mutations run on the supplied platform loop.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebMirrorEndpoint implements AutoCloseable {
    /// Transport owner borrowing the native loop.
    private final WebPlatformHost host;
    /// Authentication and resize policy.
    private final WebMirrorConfig config;
    /// Primary browser presentation surface.
    private final WebWindowSurface window;
    /// Native popup identities mapped to browser surfaces.
    private final Map<Long, PopupSurface> popups = new HashMap<>();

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
        return Objects.requireNonNullElse(host.baseUri(), URI.create("/")).resolve("/?token=" + token);
    }

    /// Relative to the proxy origin when using a Unix socket.
    public URI observeUri() { return uri(config.observeToken()); }
    /// Privileged link, absent in observation-only mode.
    public @Nullable URI controlUri() { return config.controlToken() == null ? null : uri(config.controlToken()); }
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
    /// Replaces the platform-thread membership callback.
    public void setViewerListener(@Nullable Runnable listener) { host.check(); host.viewerListener = listener; }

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
        setViewerListener(null);
        popups.clear();
        host.close();
    }
}
