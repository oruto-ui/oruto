package org.glavo.oruto.platform.xdg.internal.xcb;

import org.jetbrains.annotations.Nullable;
import org.glavo.oruto.platform.xdg.internal.XDGWindowPolicy;
import org.glavo.oruto.spi.nativeview.*;
import java.lang.foreign.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;
import static java.nio.charset.StandardCharsets.UTF_8;

/// ICCCM top level.
@NotNullByDefault
final class XCBWindowSurface extends XCBSurface implements WindowSurface, WindowBackdropCapability,
        WindowPlacementCapability, NativeViewHostCapability, WindowModalityCapability {
    /// Authoritative input gating lives in WindowManager.
    @Override public void setNativeInputBlocked(boolean blocked) {}

    /// Marks this blocking modal window with `_NET_WM_STATE_DEMANDS_ATTENTION`.
    @Override public void requestAttention() {
        change("_NET_WM_STATE_DEMANDS_ATTENTION", 0, true);
        api.request("flush");
    }
    /// Resolves the client origin after WM reparenting.
    @Override public Rect screenBounds() {
        int xy = api.translate(id, api.root, 0, 0);
        var size = clientSize();
        return new Rect((xy >> 16) / host.scale, (short) xy / host.scale, size.width(), size.height());
    }

    /// Fixed-size clients must keep their size hints in sync with explicit resizes.
    private final boolean resizable;
    /// The window manager takes ownership of placement at the first map.
    private boolean mappedOnce;

    /// Configures all four geometry fields together.
    @Override public void setScreenBounds(Rect bounds) {
        int x = Math.round(bounds.x() * host.scale), y = Math.round(bounds.y() * host.scale);
        int width = Math.max(1, Math.round(bounds.width() * host.scale));
        int height = Math.max(1, Math.round(bounds.height() * host.scale));
        if (!mappedOnce || !resizable) setHints(1, x, y, width, height);
        try (var a = Arena.ofConfined()) {
            api.request("configure_window", id, 15, a.allocateFrom(ValueLayout.JAVA_INT, x, y, width, height));
            api.request("flush");
        }
        if (!mappedOnce) resizeClient(new Size(width / host.scale, height / host.scale));
    }

    /// Preserves the requested position when publishing fixed-size constraints.
    private void setHints(int positionFlags, int x, int y, int width, int height) {
        position = positionFlags;
        initialX = x;
        initialY = y;
        api.words(id, "WM_NORMAL_HINTS", 41, XDGWindowPolicy.hints(policy.sizeConstraints(), host.scale,
                resizable, positionFlags, x, y, width, height));
    }

    /// Current accepted material.
    @Override public WindowBackdrop backdrop() { return WindowBackdrop.NONE; }

    /// Compositor availability.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE;
    }

    /// No portable X11 blur protocol.
    @Override public boolean setBackdrop(WindowBackdrop value) { return isBackdropSupported(value); }

    /// Sets properties and applies initial placement hints before the first map.
    XCBWindowSurface(XCBHost host, WindowDescriptor descriptor) {
        super(host, descriptor.initialLogicalSize());
        resizable = descriptor.resizable();
        api.words(id, "WM_PROTOCOLS", 4, api.atom("WM_DELETE_WINDOW"));
        api.words(id, "_NET_WM_WINDOW_TYPE", 4, api.atom(XDGWindowPolicy.x11WindowTypeAtom(descriptor.role())));
        if (descriptor.ownerSurface() instanceof XCBWindowSurface owner) {
            api.words(id, "WM_TRANSIENT_FOR", 33, owner.id); // XA_WINDOW = 33
        }
        if (descriptor.modality() != WindowModality.NONE) {
            api.words(id, "_NET_WM_STATE", 4, api.atom("_NET_WM_STATE_MODAL"));
        }
        if (!descriptor.decorated()) setTitlebarMode(TitlebarMode.MERGED);
        applyInitialPlacement(descriptor);
        setTitle(descriptor.title());
    }

    /// Configures initial position and `WM_NORMAL_HINTS` while preserving non-resizable size hints.
    private void applyInitialPlacement(WindowDescriptor descriptor) {
        var size = metrics().physicalSize();
        int flags = 0;
        int x = 0;
        int y = 0;
        switch (descriptor.initialPlacement()) {
            case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {}
            case WindowInitialPlacement.Standard _ -> {
                var displays = host.topology().displays();
                if (!displays.isEmpty()) {
                    var target = displays.stream().filter(org.glavo.oruto.spi.host.DisplayInfo::primary)
                            .findFirst().orElse(displays.getFirst());
                    var work = target.logicalWorkArea();
                    float s = host.scale;
                    int workLeft = Math.round(work.x() * s);
                    int workTop = Math.round(work.y() * s);
                    int workW = Math.round(work.width() * s);
                    int workH = Math.round(work.height() * s);
                    x = workLeft + Math.max(0, (workW - size.width()) / 2);
                    y = workTop + Math.max(0, (workH - size.height()) / 2);
                    flags = 1 << 2; // PPosition
                }
            }
            case WindowInitialPlacement.Explicit explicit -> {
                x = Math.round(explicit.logicalOrigin().x() * host.scale);
                y = Math.round(explicit.logicalOrigin().y() * host.scale);
                flags = 1; // USPosition
            }
        }
        if (flags != 0) {
            try (var a = Arena.ofConfined()) {
                api.request("configure_window", id, 0x03, a.allocateFrom(ValueLayout.JAVA_INT, x, y));
            }
        }
        setHints(flags, x, y, size.width(), size.height());
    }

    /// Publishes one EWMH icon in top-down, unpremultiplied ARGB order.
    @Override public void setWindowIcon(TrayIconImage image) {
        var rgba = image.rgba8Pixels();
        var words = new int[2 + rgba.length / 4];
        words[0] = image.width();
        words[1] = image.height();
        for (int i = 0; i < rgba.length; i += 4) {
            words[2 + i / 4] = (rgba[i + 3] << 24) | ((rgba[i] & 255) << 16)
                    | ((rgba[i + 1] & 255) << 8) | (rgba[i + 2] & 255);
        }
        api.words(id, "_NET_WM_ICON", 6, words);
        api.request("flush");
    }

    /// Publishes the UTF-8 title.
    @Override public void setTitle(String title) {
        api.bytes(id, api.atom("_NET_WM_NAME"), api.atom("UTF8_STRING"), title.getBytes(UTF_8));
        api.bytes(id, api.atom("WM_NAME"), 31, title.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        api.request("flush");
    }

    /// Requests mapping or unmapping.
    @Override public void setVisible(boolean visible) {
        if (!visible) lock.setPointerLocked(false);
        if (visible && !mappedOnce) {
            try (var a = Arena.ofConfined()) {
                api.request("change_window_attributes", id, 1 << 9, a.allocateFrom(ValueLayout.JAVA_INT, 0));
            }
            mappedOnce = true;
        }
        api.request(visible ? "map_window" : "unmap_window", id);
        api.request("flush");
    }

    /// Creates an override-redirect child overlay.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new XCBPopupSurface(this, anchor, size);
    }

    /// Retires dependent popups first.
    @Override protected void destroy() {
        for (var slot : java.util.List.copyOf(slots)) slot.close();
        for (var w : java.util.List.copyOf(host.windows.values())) {
            if (w instanceof XCBPopupSurface popup && popup.owner == this) popup.close();
        }
        super.destroy();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.X11_WINDOW; }
    /// Borrowed parent identifier.
    @Override public long parentNativeHandle() { return Integer.toUnsignedLong(id); }
    /// Creates a hidden child.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        var slot = new XCBNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class XCBNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.XCB_WINDOW; }
        /// Clipping parent and child XIDs.
        private final int clip = api.id(), child = api.id();
        /// Inherits the parent visual and depth.
        XCBNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            api.request("create_window", 0, clip, id, 0, 0, 1, 1, 0, 1, 0, 0, MemorySegment.NULL);
            api.request("create_window", 0, child, clip, 0, 0, 1, 1, 0, 1, 0, 0, MemorySegment.NULL);
            api.request("flush");
        }
        /// Unsigned XID.
        @Override public long nativeHandle() { return Integer.toUnsignedLong(child); }
        /// Borrowed XCB connection.
        @Override public long nativeDisplayHandle() { return api.connection.address(); }
        /// Preserves the viewport during partial clipping.
        @Override protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            if (!p.visible() || p.occludedByModal() || c.isEmpty()) api.request("unmap_window", clip);
            else try (var a = Arena.ofConfined()) {
                api.request("configure_window", clip, 15, a.allocateFrom(ValueLayout.JAVA_INT,
                        c.x(), c.y(), c.width(), c.height()));
                api.request("configure_window", child, 15, a.allocateFrom(ValueLayout.JAVA_INT,
                        b.x()-c.x(), b.y()-c.y(), b.width(), b.height()));
                api.request("map_window", child);
                api.request("map_window", clip);
            }
            api.request("flush");
        }
        /// Requests keyboard focus.
        @Override protected void focus() { api.request("set_input_focus", 2, child, 0); api.request("flush"); }
        /// X11 recursively destroys descendants.
        @Override protected void destroySlot() { api.request("destroy_window", clip); api.request("flush"); }
    }

    /// Optional top-level operations.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WindowStateCapability.class) return type.cast(policy);
        if (type == PointerLockCapability.class) return type.cast(lock);
        if (type == WindowModalityCapability.class) return type.cast(this);
        if (type == PlaneCompositionCapability.class) {
            return type.cast(org.glavo.oruto.platform.xdg.internal.wayland.WaylandPlaneComposition.UNSUPPORTED);
        }
        return super.queryCapability(type);
    }

    /// Placement fields retained when replacing WM_NORMAL_HINTS.
    private int position, initialX, initialY;
    /// Confirmed EWMH window state.
    private final WindowStateTracker policy = new WindowStateTracker(this::requestState, _ -> {
        var size = metrics().physicalSize();
        setHints(position, initialX, initialY, size.width(), size.height());
        api.request("flush");
    }, urgency -> {
        change("_NET_WM_STATE_DEMANDS_ATTENTION", 0, urgency != null);
        api.request("flush");
    });

    /// Requests one or two state changes in a single EWMH message.
    private void change(String name, int second, boolean add) {
        api.message(api.root, id, "_NET_WM_STATE", add ? 1 : 0, api.atom(name), second, 1);
    }

    /// Restores iconic windows before requesting another state.
    private void requestState(WindowState state) {
        if (state == WindowState.MINIMIZED) api.message(api.root, id, "WM_CHANGE_STATE", 3);
        else {
            if (policy.windowState() == WindowState.MINIMIZED) api.request("map_window", id);
            change("_NET_WM_STATE_FULLSCREEN", 0, state == WindowState.FULLSCREEN);
            if (state != WindowState.FULLSCREEN) change("_NET_WM_STATE_MAXIMIZED_VERT",
                    api.atom("_NET_WM_STATE_MAXIMIZED_HORZ"), state == WindowState.MAXIMIZED);
        }
        api.request("flush");
    }

    /// Publishes the window manager's confirmed state, including external changes.
    void stateChanged() {
        var atoms = java.nio.ByteBuffer.wrap(api.property(id, api.atom("_NET_WM_STATE"), 4, false))
                .order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
        boolean hidden = false, full = false, horizontal = false, vertical = false;
        while (atoms.hasRemaining()) {
            int atom = atoms.get();
            hidden |= atom == api.atom("_NET_WM_STATE_HIDDEN");
            full |= atom == api.atom("_NET_WM_STATE_FULLSCREEN");
            horizontal |= atom == api.atom("_NET_WM_STATE_MAXIMIZED_HORZ");
            vertical |= atom == api.atom("_NET_WM_STATE_MAXIMIZED_VERT");
        }
        policy.update(hidden ? WindowState.MINIMIZED : full ? WindowState.FULLSCREEN
                : horizontal && vertical ? WindowState.MAXIMIZED : WindowState.NORMAL);
    }
}
