package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.surface.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A browser viewport shared by one or more tabs.
@NotNullByDefault
final class WebWindowSurface extends WebSurface implements WindowSurface {
    /// DOM children share this window's tab set.
    private final WebNativeViewHost nativeViews = new WebNativeViewHost(this);
    /// Live browser display gamut and dynamic-range capability.
    private final WebDisplayTopology displayTopology;

    /// Exposes optional browser child slots and display color capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == DisplayTopologyCapability.class) return type.cast(displayTopology);
        return type == org.glavo.oruto.spi.nativeview.NativeViewHostCapability.class ? type.cast(nativeViews)
                : super.queryCapability(type);
    }

    /// Open popups in creation order.
    final Map<Long, WebPopupSurface> popups = new LinkedHashMap<>();
    /// Attached tabs reporting a hidden document.
    private final Set<Connection> hidden = new HashSet<>();
    /// Browser title for current and future viewers.
    private String title;
    /// Visibility requested by the application.
    private boolean shown = true;

    /// Uses unit scale until the first browser metrics arrive.
    WebWindowSurface(WebSurfaceOwner host, String title, Size size) {
        super(host, size, 1);
        this.title = title;
        this.displayTopology = new WebDisplayTopology(id, size, 1f);
    }

    /// Updates the title of every mirrored tab.
    @Override public void setTitle(String title) {
        this.title = title;
        broadcast(Wire.message("window_title", id, "title", title));
    }

    /// Allows rendering only while the application requests visibility.
    @Override public void setVisible(boolean visible) {
        shown = visible;
        refreshVisibility();
    }

    /// Suspends the window and its popups when no tab is visible.
    private void refreshVisibility() {
        visible(shown && !viewers.isEmpty() && hidden.size() < viewers.size());
        for (var popup : popups.values()) popup.visible(lifecycleState() == SurfaceLifecycleState.ACTIVE);
    }

    /// Suspends both the window and its child canvases.
    @Override public void hibernate() {
        super.hibernate();
        for (var popup : popups.values()) popup.hibernate();
    }

    /// Resumes the child canvases with the owner.
    @Override public void resume() {
        super.resume();
        for (var popup : popups.values()) popup.resume();
    }

    /// Opens a child canvas in all attached tabs.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        if (closed()) throw new IllegalStateException("Window closed");
        var popup = new WebPopupSurface(this, anchor, size);
        popups.put(popup.id, popup);
        viewers.forEach(popup::join);
        return popup;
    }

    /// Introduces the window before replaying its frames and open popups.
    @Override void join(Connection peer) {
        var size = metrics().logicalSize();
        peer.text(Wire.message("hello", id, "title", title, "width", size.width(), "height", size.height(),
                "scaleFactor", metrics().scaleFactor(), "maxUploadBytes", host.config().maxUploadBytes(),
                "webgpu", host.config().webGpuEnabled(), "webgl2", host.config().webGl2Enabled(),
                "mirror", host.mirror() != null,
                "interactive", peer.role() == WebMirrorRole.INTERACTIVE,
                "allowRemoteResize", host.mirror() != null && host.mirror().allowRemoteResize()));
        super.join(peer);
        nativeViews.join(peer);
        popups.values().forEach(popup -> popup.join(peer));
        refreshVisibility();
    }

    /// Unsubscribes the tab from both the window and its popups.
    @Override void leave(Connection peer) {
        hidden.remove(peer);
        super.leave(peer);
        for (var popup : popups.values()) popup.leave(peer);
        refreshVisibility();
    }

    /// Routes input only to surfaces owned by this window.
    void route(Connection peer, Wire m) {
        if (closed()) return;
        long target = m.number("surfaceId", id).longValue();
        if (target != id && target != 0) {
            @Nullable WebPopupSurface popup = popups.get(target);
            if (popup != null) popup.receive(peer, m);
            return;
        }
        switch (m.type()) {
            case "native_view_message", "native_view_video_event" -> nativeViews.receive(peer, m);
            case "metrics" -> {
                Size nextSize = new Size(m.coordinate("width", 0), m.coordinate("height", 0));
                float nextScale = m.coordinate("scaleFactor", 1);
                resize(nextSize, nextScale);
                displayTopology.updateMetrics(nextSize, nextScale);
                for (var popup : popups.values()) popup.reflow();
            }
            case "display_caps" -> displayTopology.updateColorCaps(
                    m.text("colorGamut", "srgb"),
                    m.text("dynamicRange", "standard"),
                    m.number("hdrHeadroom", 1f).floatValue());
            case "visibility" -> {
                if (m.flag("visible")) hidden.remove(peer);
                else hidden.add(peer);
                refreshVisibility();
            }
            default -> receive(peer, m);
        }
    }

    /// Closes all child canvases before retiring the window.
    @Override public void close() {
        for (var popup : List.copyOf(popups.values())) popup.close();
        nativeViews.close();
        hidden.clear();
        super.close();
    }
}
