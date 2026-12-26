package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.xdg.internal.XdgPopupPositioner;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Override-redirect popup positioned in root coordinates.
@NotNullByDefault
final class XcbPopupSurface extends XcbSurface implements PopupSurface {
    /// Logical anchor owner.
    final XcbWindowSurface owner;
    /// Last requested placement.
    private PopupAnchor anchor;

    /// Places the popup before mapping.
    XcbPopupSurface(XcbWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, true);
        this.owner = owner;
        this.anchor = anchor;
        api.words(id, "WM_TRANSIENT_FOR", 33, owner.id);
        reposition(anchor, size);
        api.request("map_window", id);
        api.request("flush");
    }

    /// Current anchor in owner coordinates.
    @Override public PopupAnchor anchor() { return anchor; }

    /// Applies flip and slide policy in root coordinates, then clamps to screen bounds.
    @Override public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        int origin = api.translate(owner.id, api.root, 0, 0);
        float ox = (origin >> 16) / host.scale;
        float oy = ((short) origin) / host.scale;
        var box = anchor.anchorRectLogical();
        var rootAnchor = new PopupAnchor(
                new org.glavo.oruto.base.geometry.Rect(box.x() + ox, box.y() + oy, box.width(), box.height()),
                anchor.offsetLogical(), anchor.flipRule());
        int screenW = XcbApi.u16(api.screen, 20);
        int screenH = XcbApi.u16(api.screen, 22);
        var rect = XdgPopupPositioner.position(rootAnchor, size, new Size(screenW / host.scale, screenH / host.scale));
        updateMetrics(rect.size(), host.scale);
        var extent = metrics().physicalSize();
        int x = Math.clamp(Math.round(rect.x() * host.scale), 0, Math.max(0, screenW - extent.width()));
        int y = Math.clamp(Math.round(rect.y() * host.scale), 0, Math.max(0, screenH - extent.height()));
        try (var a = Arena.ofConfined()) {
            api.request("configure_window", id, 15, a.allocateFrom(JAVA_INT, x, y, extent.width(), extent.height()));
        }
        api.request("flush");
    }
}
