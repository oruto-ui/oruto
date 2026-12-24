package cloud.oruto.platform.macos;

import cloud.oruto.spi.nativeview.*;
import java.lang.foreign.*;
import static cloud.oruto.platform.macos.internal.MacosStructs.box;
import org.jetbrains.annotations.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.base.geometry.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static cloud.oruto.platform.macos.internal.MacosObjc.*;

/// AppKit top-level window.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosWindowSurface extends MacosSurface implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability, NativeViewHostCapability {
    /// Outer window frame in desktop points.
    @Override public Rect screenBounds() {
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            return host.displays.mapper().flip(MacosDisplays.rect(window,"frame",a));
        }
    }

    /// Positions without activation.
    @Override public void setScreenBounds(Rect bounds) {
        var r = host.displays.mapper().flip(bounds);
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            msg("vRb",window,"setFrame:display:",cloud.oruto.platform.macos.internal.MacosStructs.box(
                    a,r.x(),r.y(),r.width(),r.height()),(byte)1);
        }
    }

    /// Effective material.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// AppKit visual effect fallback is available on all supported systems.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE || cls("NSVisualEffectView").address() != 0;
    }

    /// Current material.
    @Override public WindowBackdrop backdrop() { return material; }

    /// The window retains the wrapper while the surface keeps ownership of its original view.
    @Override public boolean setBackdrop(WindowBackdrop value) {
        if (!isBackdropSupported(value)) return false;
        if (material == value) return true;
        try (var scope = pool(); var arena = java.lang.foreign.Arena.ofConfined()) {
            var frame = msg("R", view, "bounds", arena);
            boolean clear = value == WindowBackdrop.NONE;
            if (material != WindowBackdrop.NONE) send(view, "removeFromSuperview");
            if (clear) send(window, "setContentView:", view);
            else {
                var glass = value == WindowBackdrop.LIQUID_GLASS ? cls("NSGlassEffectView") : NULL;
                var type = glass.address() == 0 ? cls("NSVisualEffectView") : glass;
                var wrapper = (java.lang.foreign.MemorySegment)msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:", frame);
                var effect = (java.lang.foreign.MemorySegment)msg("pR", ptr(type, "alloc"), "initWithFrame:", frame);
                if (glass.address() == 0) {
                    msg("vl", effect, "setBlendingMode:", 0L);
                    msg("vl", effect, "setMaterial:", cloud.oruto.platform.macos.internal.MacosBackdropMapper.material(value));
                }
                msg("vl", effect, "setAutoresizingMask:", 18L);
                msg("vl", view, "setAutoresizingMask:", 18L);
                send(wrapper, "addSubview:", effect);
                send(window, "setContentView:", wrapper);
                send(wrapper, "addSubview:", view);
                send(effect, "release");
                send(wrapper, "release");
            }
            set(window, "setOpaque:", clear);
            set(layer, "setOpaque:", clear);
            send(window, "setBackgroundColor:", ptr(cls("NSColor"), clear ? "windowBackgroundColor" : "clearColor"));
            msg("bp", window, "makeFirstResponder:", view);
            material = value;
            return true;
        }
    }

    /// Creates a hidden, centered window.
    MacosWindowSurface(MacosPlatformHost host, WindowDescriptor d) {
        super(host,d.initialLogicalSize(),d.decorated() ? (d.resizable()?15L:7L) : 0L,false);
        setTitle(d.title());
        send(window,"center");
    }
    /// Changes the native window title.
    @Override public void setTitle(String title) {
        try (var scope = pool()) { send(window,"setTitle:",str(title)); }
    }
    /// Shows or hides the window without destroying its contents.
    @Override public void setVisible(boolean visible) {
        if (visible) {
            send(window,"makeKeyAndOrderFront:",NULL);
            set(host.loop.app,"activateIgnoringOtherApps:",true);
            if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                transition(SurfaceLifecycleState.ACTIVE);
                requestWakeup();
            }
        } else {
            send(window,"orderOut:",NULL);
            if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                transition(SurfaceLifecycleState.OCCLUDED);
            }
        }
    }
    /// Adds a nonactivating child panel.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new MacosPopupSurface(this,anchor,size);
    }
    /// Detaches children before closing their owner.
    @Override public void close() {
        for (var slot : java.util.List.copyOf(slots)) slot.close();
        for (var child : List.copyOf(host.surfaces))
            if (child instanceof MacosPopupSurface panel && panel.owner==this) panel.close();
        super.close();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override public NativeViewContainerKind containerKind() { return NativeViewContainerKind.MACOS_NSVIEW; }
    /// Borrowed parent identifier.
    @Override public long parentNativeHandle() { return view.address(); }
    /// Creates a hidden child.
    @Override public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        var slot = new MacosNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class MacosNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.MACOS_NSVIEW; }
        /// Outer clip and unscaled inner content.
        private final MemorySegment clip, child;
        /// The Oruto content view is flipped, the two children are not.
        MacosNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            try (var a = Arena.ofConfined()) {
                var zero = box(a, 0, 0, 0, 0);
                clip = (MemorySegment) msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:", zero);
                child = (MemorySegment) msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:", zero);
                set(clip, "setHidden:", true);
                for (var v : List.of(clip, child)) {
                    set(v, "setWantsLayer:", true);
                    set(ptr(v, "layer"), "setMasksToBounds:", true);
                }
                send(clip, "addSubview:", child);
                send(view, "addSubview:", clip);
            }
        }
        /// Borrowed NSView.
        @Override public long nativeHandle() { return child.address(); }
        /// Expresses the inner origin in the clip's bottom-left coordinates.
        @Override protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            float s = p.scaleFactor();
            boolean hide = !p.visible() || p.occludedByModal() || c.isEmpty();
            if (!hide) try (var a = Arena.ofConfined()) {
                msg("vR", clip, "setFrame:", box(a, c.x()/s, c.y()/s, c.width()/s, c.height()/s));
                msg("vR", child, "setFrame:", box(a, (b.x()-c.x())/s, (c.bottom()-b.bottom())/s,
                        b.width()/s, b.height()/s));
            }
            set(clip, "setHidden:", hide);
        }
        /// Requests first responder status.
        @Override protected void focus() { msg("bp", window, "makeFirstResponder:", child); }
        /// Releases both owned views.
        @Override protected void destroySlot() {
            send(clip, "removeFromSuperview");
            send(child, "release");
            send(clip, "release");
        }
    }
}
