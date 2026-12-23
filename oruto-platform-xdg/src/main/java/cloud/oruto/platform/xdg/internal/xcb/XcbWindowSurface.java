package cloud.oruto.platform.xdg.internal.xcb;

import cloud.oruto.base.geometry.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import static java.nio.charset.StandardCharsets.UTF_8;

/// ICCCM top level.
@NotNullByDefault
final class XcbWindowSurface extends XcbSurface implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability {
    /// Resolves the client origin after WM reparenting.
    @Override public Rect screenBounds() {
        int xy = api.translate(id,api.root,0,0);
        var reply = api.reply("get_geometry",api.request("get_geometry",id));
        try {
            float s = metrics().scaleFactor();
            return new Rect((xy >> 16)/s,(short)xy/s,XcbApi.u16(reply,16)/s,XcbApi.u16(reply,18)/s);
        } finally { api.free(reply); }
    }

    /// Configures all four geometry fields together.
    @Override public void setScreenBounds(Rect bounds) {
        float s = metrics().scaleFactor();
        try (var a = java.lang.foreign.Arena.ofConfined()) {
            api.request("configure_window",id,15,a.allocateFrom(java.lang.foreign.ValueLayout.JAVA_INT,
                    Math.round(bounds.x()*s),Math.round(bounds.y()*s),Math.max(1,Math.round(bounds.width()*s)),
                    Math.max(1,Math.round(bounds.height()*s))));
            api.request("flush");
        }
    }

    /// Current accepted material.
    @Override public WindowBackdrop backdrop() { return WindowBackdrop.NONE; }

    /// Compositor availability.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE;
    }

    /// No portable X11 blur protocol.
    @Override public boolean setBackdrop(WindowBackdrop value) { return isBackdropSupported(value); }

    /// Sets properties before the first map.
    XcbWindowSurface(XcbHost host, WindowDescriptor descriptor) {
        super(host, descriptor.initialLogicalSize(), false);
        api.words(id, "WM_PROTOCOLS", 4, api.atom("WM_DELETE_WINDOW"));
        if (!descriptor.decorated()) setTitlebarMode(TitlebarMode.MERGED);
        if (!descriptor.resizable()) {
            var size = metrics().physicalSize();
            api.words(id, "WM_NORMAL_HINTS", 41, 48, 0, 0, 0, 0, size.width(), size.height(),
                    size.width(), size.height(), 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
        setTitle(descriptor.title());
    }

    /// Publishes the UTF-8 title.
    @Override public void setTitle(String title) {
        api.bytes(id, api.atom("_NET_WM_NAME"), api.atom("UTF8_STRING"), title.getBytes(UTF_8));
        api.bytes(id, api.atom("WM_NAME"), 31, title.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        api.request("flush");
    }

    /// Requests mapping or unmapping.
    @Override public void setVisible(boolean visible) {
        api.request(visible ? "map_window" : "unmap_window", id);
        api.request("flush");
    }

    /// Creates an override-redirect child overlay.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new XcbPopupSurface(this, anchor, size);
    }

    /// Retires dependent popups first.
    @Override protected void destroy() {
        for (var w : java.util.List.copyOf(host.windows.values())) {
            if (w instanceof XcbPopupSurface popup && popup.owner == this) popup.close();
        }
        super.destroy();
    }
}
