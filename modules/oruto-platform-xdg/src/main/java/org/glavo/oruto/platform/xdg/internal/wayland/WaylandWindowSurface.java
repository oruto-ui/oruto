package org.glavo.oruto.platform.xdg.internal.wayland;

import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Desktop shell toplevel.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandWindowSurface extends WaylandSurface implements WindowSurface, WindowBackdropCapability,
        WindowPlacementCapability, NativeViewHostCapability, WindowModalityCapability {
    /// Authoritative input gating lives in WindowManager per xdg-dialog-v1 protocol semantics.
    @Override public void setNativeInputBlocked(boolean blocked) {}

    /// Requests compositor attention for this blocking modal window.
    @Override public void requestAttention() {
        attention(AttentionUrgency.INFORMATIONAL);
    }
    /// Wayland exposes only surface-local bounds.
    @Override public org.glavo.oruto.base.geometry.Rect screenBounds() {
        var size = metrics().logicalSize();
        return new org.glavo.oruto.base.geometry.Rect(0,0,size.width(),size.height());
    }

    /// Global coordinates are compositor-owned.
    @Override public void setScreenBounds(org.glavo.oruto.base.geometry.Rect bounds) {}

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
    /// Optional xdg-dialog-v1 hint proxy for modal windows.
    private MemorySegment dialogHint = NULL;
    /// Latest advertised maximization.
    private boolean maximized;

    /// Creates a configured toplevel ready for either WSI or shared-memory presentation.
    /// `xdg_toplevel` forbids client-chosen global coordinates, so `descriptor.initialPlacement()` is a no-op.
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
            active = false;
            for (long offset = 0; offset < length; offset += 4) {
                int state = list.get(JAVA_INT, offset);
                if (state == 4) active = true;
            }
            if (!active) lock.setPointerLocked(false);
            refreshInhibitor();
            var value = XDGWindowPolicy.state(list);
            maximized = value == WindowState.MAXIMIZED;
            policy.update(value);
            events().onFocusChanged(active);
        });
        setTitle(descriptor.title());
        host.request(role, 3, "org.glavo.oruto");
        resizable = descriptor.resizable();
        if (!resizable) {
            Size size = descriptor.initialLogicalSize();
            for (int op = 7; op <= 8; op++) host.request(role, op, Math.round(size.width()), Math.round(size.height()));
        }
        var manager = host.global("zxdg_decoration_manager_v1");
        if (manager.address() != 0) decoration = host.create(manager, 1, "zxdg_toplevel_decoration_v1", role);
        if (descriptor.ownerSurface() instanceof WaylandWindowSurface owner) {
            host.request(role, 1, owner.role); // xdg_toplevel.set_parent
        }
        var dialogManager = host.global(XDGWindowPolicy.XDG_DIALOG_GLOBAL);
        if (XDGWindowPolicy.supportsWaylandModalDialog(dialogManager.address() != 0,
                descriptor.modality() != WindowModality.NONE)) {
            dialogHint = host.create(dialogManager, 1, "xdg_dialog_v1", role);
            host.request(dialogHint, 1); // xdg_dialog_v1.set_modal
        }
        planeComposition = new WaylandPlaneComposition(host, surface);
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
        if (!show) {
            active = false;
            lock.setPointerLocked(false);
            refreshInhibitor();
        }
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

    /// Optional auxiliary subsurface plane compositor (`wl_subcompositor` + `wp_viewporter` + `zwp_linux_dmabuf_v1`).
    private final WaylandPlaneComposition planeComposition;

    /// Releases child popups before destroying the parent.
    @Override protected void destroy() {
        planeComposition.close();
        for (var slot : java.util.List.copyOf(slots)) slot.close();
        for (var s : List.copyOf(host.surfaces.values()).reversed()) {
            if (s instanceof WaylandPopupSurface popup && popup.owner == this) popup.close();
        }
        lock.setPointerLocked(false);
        host.destroy(inhibitor, 0);
        attention(null);
        host.destroy(dialogHint, 0);
        dialogHint = NULL;
        host.destroy(effect, 0);
        host.destroy(decoration, 0);
        super.destroy();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.WAYLAND_SUBSURFACE; }
    /// Borrowed parent identifier.
    @Override public long parentNativeHandle() { return surface.address(); }
    /// Creates a hidden child.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        if (host.global("wl_subcompositor").address() == 0)
            throw new UnsupportedOperationException("No Wayland subcompositor");
        var slot = new WaylandNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class WaylandNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.WAYLAND_SURFACE; }
        /// Owned wl_surface and its subsurface role.
        private final MemorySegment child, role;
        /// Creates an independent surface for the external producer.
        WaylandNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            child = host.create(host.global("wl_compositor"), 0, "wl_surface");
            role = host.create(host.global("wl_subcompositor"), 1, "wl_subsurface", child, surface);
            host.request(role, 5);
        }
        /// Borrowed wl_surface.
        @Override public long nativeHandle() { return child.address(); }
        /// Shared Wayland display.
        @Override public long nativeDisplayHandle() { return WaylandWindowSurface.this.nativeDisplayHandle(); }
        /// Hides clipped content by detaching its buffer.
        @Override protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            if (!p.visible() || p.occludedByModal() || !b.intersects(p.physicalClip())) {
                host.request(child, 1, NULL, 0, 0);
                host.request(child, 6);
            } else host.request(role, 1, Math.round(b.x()/p.scaleFactor()), Math.round(b.y()/p.scaleFactor()));
            host.request(surface, 6);
        }
        /// The compositor assigns focus from seat events.
        @Override protected void focus() {}
        /// Retires the role before its surface.
        @Override protected void destroySlot() { host.destroy(role, 0); host.destroy(child, 0); }
    }

    /// Optional top-level operations.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WindowStateCapability.class) return type.cast(policy);
        if (type == PointerLockCapability.class) return type.cast(lock);
        if (type == WindowModalityCapability.class) return type.cast(this);
        if (type == PlaneCompositionCapability.class) return type.cast(planeComposition);
        return super.queryCapability(type);
    }

    /// Fixed-size windows retain their original constraints.
    private final boolean resizable;
    /// Activation from the latest configure.
    private boolean active;
    /// Optional idle inhibitor.
    private MemorySegment inhibitor = NULL;
    /// Confirmed toplevel state.
    private final WindowStateTracker policy = new WindowStateTracker(this::requestState, this::bounds, this::attention);
    /// Seat-owned pointer lock.
    final PointerLockTracker lock = new PointerLockTracker(enabled -> host.seat.lock(this, enabled));

    /// Applies host leases only to active windows.
    void refreshInhibitor() {
        if (active && host.inhibitIdle) {
            if (inhibitor.address() == 0) inhibitor = host.create(host.global("zwp_idle_inhibit_manager_v1"),
                    1, "zwp_idle_inhibitor_v1", surface);
        } else if (inhibitor.address() != 0) {
            host.destroy(inhibitor, 0);
            inhibitor = NULL;
        }
    }

    /// Minimization has no configure acknowledgment in xdg-shell.
    private void requestState(WindowState state) {
        switch (state) {
            case MINIMIZED -> host.request(role, 13);
            case FULLSCREEN -> host.request(role, 11, NULL);
            case NORMAL, MAXIMIZED -> {
                host.request(role, 12);
                host.request(role, state == WindowState.NORMAL ? 10 : 9);
            }
        }
    }

    /// Commits both constraints together in surface coordinates.
    private void bounds(WindowSizeConstraints value) {
        if (!resizable) return;
        var min = value.minimum();
        var max = value.maximum();
        host.request(role, 7, Math.round(max.width()), Math.round(max.height()));
        host.request(role, 8, Math.round(min.width()), Math.round(min.height()));
        host.request(surface, 6);
    }

    /// Outstanding activation request, cancellable until the token arrives.
    private MemorySegment activation = NULL;

    /// A token without an input serial lets the compositor decide how to attract attention.
    private void attention(@Nullable AttentionUrgency urgency) {
        host.destroy(activation, 4);
        activation = NULL;
        var manager = host.global("xdg_activation_v1");
        if (urgency == null || active || manager.address() == 0) return;
        activation = host.create(manager, 1, "xdg_activation_token_v1");
        host.listen(activation, (_, args) -> {
            if (!active) host.request(manager, 2, string(args, 0), surface);
            attention(null);
        });
        host.request(activation, 1, "org.glavo.oruto");
        host.request(activation, 3);
    }
}
