package cloud.oruto.platform.linux.internal.xcb;

import cloud.oruto.base.geometry.Size;
import cloud.oruto.platform.linux.internal.LinuxPopupPositioner;
import cloud.oruto.spi.surface.*;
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

    /// Applies flip and slide policy, then clamps to screen bounds.
    @Override public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        var rect = LinuxPopupPositioner.position(anchor, size, owner.metrics().logicalSize());
        updateMetrics(rect.size(), host.scale);
        var extent = metrics().physicalSize();
        int point = api.translate(owner.id, api.root, Math.round(rect.x() * host.scale), Math.round(rect.y() * host.scale));
        int x = Math.clamp(point >> 16, 0, Math.max(0, XcbApi.u16(api.screen, 20) - extent.width()));
        int y = Math.clamp((short) point, 0, Math.max(0, XcbApi.u16(api.screen, 22) - extent.height()));
        try (var a = Arena.ofConfined()) {
            api.request("configure_window", id, 15, a.allocateFrom(JAVA_INT, x, y, extent.width(), extent.height()));
        }
        api.request("flush");
    }
}
