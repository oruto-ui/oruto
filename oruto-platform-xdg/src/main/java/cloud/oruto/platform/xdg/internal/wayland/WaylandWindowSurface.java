package cloud.oruto.platform.xdg.internal.wayland;

import cloud.oruto.base.geometry.*;
import cloud.oruto.platform.xdg.internal.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static cloud.oruto.platform.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Desktop shell toplevel.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandWindowSurface extends WaylandSurface implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability {
    /// Wayland exposes only surface-local bounds.
    @Override public cloud.oruto.base.geometry.Rect screenBounds() {
        var size = metrics().logicalSize();
        return new cloud.oruto.base.geometry.Rect(0,0,size.width(),size.height());
    }

    /// Global coordinates are compositor-owned.
    @Override public void setScreenBounds(cloud.oruto.base.geometry.Rect bounds) {}

    /// Current material.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// Current accepted material.
    @Override public WindowBackdrop backdrop() { return material; }

    /// Compositor availability.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE || host.blurAvailable;
    }

    /// Background-effect proxy owned by the window.
    private MemorySegment effect = NULL;

    /// All materials map to the compositor's blur region.
    @Override public boolean setBackdrop(WindowBackdrop value) {
        if (!isBackdropSupported(value)) return false;
        if (material == value) return true;
        if (effect.address() == 0) effect = host.create(host.global("ext_background_effect_manager_v1"), 1,
                "ext_background_effect_surface_v1", surface);
        MemorySegment region = NULL;
        if (value != WindowBackdrop.NONE) {
            region = host.create(host.global("wl_compositor"), 1, "wl_region");
            host.request(region, 1, 0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
        }
        host.request(effect, 1, region);
        host.destroy(region, 0);
        host.request(surface, 6);
        material = value;
        return true;
    }

    /// Optional decoration negotiation.
    private MemorySegment decoration = NULL;
    /// Latest advertised maximization.
    private boolean maximized;

    /// Creates a configured toplevel ready for either WSI or shared-memory presentation.
    WaylandWindowSurface(WaylandHost host, WindowDescriptor descriptor) {
        super(host, descriptor.initialLogicalSize(), 1);
        role = host.create(shell, 1, "xdg_toplevel");
        host.listen(role, (op, args) -> {
            if (op == 1) events().onCloseRequested();
            if (op != 0) return;
            int w = number(args, 0), h = number(args, 1);
            if (w > 0 && h > 0) pending = new Size(w, h);
            var states = object(args, 2).reinterpret(24);
            long length = states.get(JAVA_LONG, 0);
            var list = states.get(ADDRESS, 16).reinterpret(length);
            boolean active = false;
            maximized = false;
            for (long offset = 0; offset < length; offset += 4) {
                int state = list.get(JAVA_INT, offset);
                if (state == 1) maximized = true;
                if (state == 4) active = true;
            }
            events().onFocusChanged(active);
        });
        setTitle(descriptor.title());
        host.request(role, 3, "cloud.oruto");
        if (!descriptor.resizable()) {
            Size size = descriptor.initialLogicalSize();
            for (int op = 7; op <= 8; op++) host.request(role, op, Math.round(size.width()), Math.round(size.height()));
        }
        var manager = host.global("zxdg_decoration_manager_v1");
        if (manager.address() != 0) decoration = host.create(manager, 1, "zxdg_toplevel_decoration_v1", role);
        if (!descriptor.decorated()) setTitlebarMode(TitlebarMode.MERGED);
        else decorationChanged(TitlebarMode.SYSTEM);
        configure();
    }

    /// Requests client-side or server-side decoration.
    @Override protected void decorationChanged(TitlebarMode mode) {
        if (decoration.address() != 0) host.request(decoration, 1, mode == TitlebarMode.SYSTEM ? 2 : 1);
    }

    /// Handles client decoration actions using the initiating button serial.
    boolean caption(int serial, float x, float y, int button) {
        if (titlebarMode() != TitlebarMode.MERGED) return false;
        var seat = host.global("wl_seat");
        var part = hit(x, y);
        if (button == 2 && part == NonClientHitRegion.DRAG_AREA) {
            host.request(role, 4, seat, serial, Math.round(x), Math.round(y));
            return true;
        }
        if (button != 1) return false;
        switch (part) {
            case DRAG_AREA -> host.request(role, 5, seat, serial);
            case MINIMIZE_BUTTON -> host.request(role, 13);
            case MAXIMIZE_BUTTON -> host.request(role, maximized ? 10 : 9);
            case CLOSE_BUTTON -> events().onCloseRequested();
            default -> { return false; }
        }
        return true;
    }

    /// Sets the UTF-8 window label.
    @Override public void setTitle(String title) { host.request(role, 2, title); }

    /// A null buffer unmaps the role until a new configure.
    @Override public void setVisible(boolean show) {
        if (!show && configured) {
            configured = false;
            host.request(surface, 1, NULL, 0, 0);
            host.request(surface, 6);
        } else if (show && !configured) configure();
        visible(show);
    }

    /// Anchors a transient to this shell surface.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new WaylandPopupSurface(this, anchor, size);
    }

    /// Releases child popups before destroying the parent.
    @Override protected void destroy() {
        for (var s : List.copyOf(host.surfaces.values()).reversed()) {
            if (s instanceof WaylandPopupSurface popup && popup.owner == this) popup.close();
        }
        host.destroy(effect, 0);
        host.destroy(decoration, 0);
        super.destroy();
    }
}
