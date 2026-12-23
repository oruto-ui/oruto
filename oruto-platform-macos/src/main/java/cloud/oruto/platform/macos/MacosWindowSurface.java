package cloud.oruto.platform.macos;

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
final class MacosWindowSurface extends MacosSurface implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability {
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
                send(wrapper, "addSubview:", view);
                send(window, "setContentView:", wrapper);
                send(effect, "release");
                send(wrapper, "release");
            }
            set(window, "setOpaque:", clear);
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
            resume();
        } else send(window,"orderOut:",NULL);
    }
    /// Adds a nonactivating child panel.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new MacosPopupSurface(this,anchor,size);
    }
    /// Detaches children before closing their owner.
    @Override public void close() {
        for (var child : List.copyOf(host.surfaces))
            if (child instanceof MacosPopupSurface panel && panel.owner==this) panel.close();
        super.close();
    }
}
