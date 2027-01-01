package org.glavo.oruto.platform.macos;

import org.glavo.oruto.platform.macos.internal.MacOSWindowPolicy;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.platform.macos.internal.MacOSBackdropMapper;
import org.glavo.oruto.platform.macos.internal.MacOSVersion;
import java.lang.foreign.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.box;
import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.glavo.oruto.base.geometry.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;

/// AppKit top-level window.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSWindowSurface extends MacOSSurface implements WindowSurface, WindowBackdropCapability,
        WindowPlacementCapability, NativeViewHostCapability, WindowModalityCapability {
    /// NSWindowStyleMaskUtilityWindow.
    private static final long UTILITY_WINDOW = 1L << 4;
    /// Optional owning parent window for child-window attachment.
    private @Nullable MacOSWindowSurface ownerWindow;
    /// Local record of WindowManager's authoritative blocked state.
    private boolean modalBlocked;

    /// Tracks WindowManager's authoritative blocked state (AppKit relies on core's gate plus child-window ordering).
    @Override public void setNativeInputBlocked(boolean blocked) {
        modalBlocked = blocked;
    }

    /// Brings this blocking modal window forward and triggers an alert attention cue.
    @Override public void requestAttention() {
        try (var scope = pool()) {
            send(window, "makeKeyAndOrderFront:", NULL);
            attention(AttentionUrgency.INFORMATIONAL);
        }
    }
    /// NSWindowStyleMaskTitled.
    private static final long TITLED = 1L;
    /// NSWindowStyleMaskClosable.
    private static final long CLOSABLE = 1L << 1;
    /// NSWindowStyleMaskMiniaturizable.
    private static final long MINIATURIZABLE = 1L << 2;
    /// NSWindowStyleMaskResizable.
    private static final long RESIZABLE = 1L << 3;

    /// Outer window frame in desktop points.
    @Override public Rect screenBounds() {
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            return host.displays.mapper().flip(MacOSDisplays.rect(window,"frame",a));
        }
    }

    /// Positions without activation.
    @Override public void setScreenBounds(Rect bounds) {
        var r = host.displays.mapper().flip(bounds);
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            msg("vRb",window,"setFrame:display:",org.glavo.oruto.platform.macos.internal.MacOSStructs.box(
                    a,r.x(),r.y(),r.width(),r.height()),(byte)1);
        }
    }

    /// Effective material.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// AppKit visual effect fallback is available on all supported systems.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE || MacOSBackdropMapper.isBackdropSupported(value, MacOSVersion.current())
                && cls("NSVisualEffectView").address() != 0;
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
                    msg("vl", effect, "setMaterial:", MacOSBackdropMapper.material(value, MacOSVersion.current()));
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

    /// Creates a hidden window positioned according to the descriptor's initial placement policy.
    MacOSWindowSurface(MacOSPlatformHost host, WindowDescriptor d) {
        super(host, d.initialLogicalSize(), styleMask(d), d.role() == WindowRole.UTILITY);
        msg("vl", window, "setCollectionBehavior:", number(window, "collectionBehavior") | (1L << 7));
        if (d.role() == WindowRole.UTILITY) {
            set(window, "setFloatingPanel:", true);
            set(window, "setHidesOnDeactivate:", true);
        }
        if (d.ownerSurface() instanceof MacOSWindowSurface owner) {
            ownerWindow = owner;
            msg("vpl", owner.window, "addChildWindow:ordered:", window, 1L); // NSWindowAbove
        }
        setTitle(d.title());
        applyInitialPlacement(d.initialPlacement());
    }

    /// Computes AppKit style mask bits for the descriptor's decoration, resizability, and role.
    private static long styleMask(WindowDescriptor d) {
        if (!d.decorated()) return 0L;
        long mask = TITLED | CLOSABLE | (d.resizable() ? RESIZABLE : 0L);
        if (d.role() == WindowRole.NORMAL) mask |= MINIATURIZABLE;
        if (d.role() == WindowRole.UTILITY) mask |= UTILITY_WINDOW;
        return mask;
    }

    /// Positions the window within the chosen screen's visible work area using Cocoa coordinates.
    private void applyInitialPlacement(WindowInitialPlacement placement) {
        if (placement instanceof WindowInitialPlacement.Standard s
                && s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT) {
            return;
        }
        try (var scope = pool(); var arena = Arena.ofConfined()) {
            var screens = ptr(cls("NSScreen"), "screens");
            long count = number(screens, "count");
            var primary = count > 0
                    ? (MemorySegment) msg("pl", screens, "objectAtIndex:", 0L)
                    : ptr(cls("NSScreen"), "mainScreen");
            if (primary.address() == 0) {
                send(window, "center");
                return;
            }
            var winFrame = MacOSDisplays.rect(window, "frame", arena);
            switch (placement) {
                case WindowInitialPlacement.Standard s -> {
                    var target = primary;
                    if (s.kind() == WindowInitialPlacement.Kind.CENTER_CURSOR_DISPLAY && count > 1) {
                        var mouse = (MemorySegment) msg("P", cls("NSEvent"), "mouseLocation", arena);
                        double mx = org.glavo.oruto.platform.macos.internal.MacOSStructs.at(mouse, 0);
                        double my = org.glavo.oruto.platform.macos.internal.MacOSStructs.at(mouse, 1);
                        for (long i = 0; i < count; i++) {
                            var candidate = (MemorySegment) msg("pl", screens, "objectAtIndex:", i);
                            var frame = MacOSDisplays.rect(candidate, "frame", arena);
                            if (mx >= frame.x() && mx < frame.x() + frame.width()
                                    && my >= frame.y() && my < frame.y() + frame.height()) {
                                target = candidate;
                                break;
                            }
                        }
                    }
                    var visible = MacOSDisplays.rect(target, "visibleFrame", arena);
                    float x = visible.x() + Math.max(0f, (visible.width() - winFrame.width()) / 2f);
                    float centeredY = visible.y() + (visible.height() - winFrame.height()) / 2f;
                    float maxY = visible.y() + visible.height() - winFrame.height();
                    // Keep the top titlebar inside visibleFrame even if the window is taller than the screen.
                    float y = Math.min(maxY, Math.max(visible.y(), centeredY));
                    msg("vRb", window, "setFrame:display:",
                            box(arena, x, y, winFrame.width(), winFrame.height()), (byte) 0);
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    var primaryFrame = MacOSDisplays.rect(primary, "frame", arena);
                    float x = explicit.logicalOrigin().x();
                    float y = primaryFrame.height() - explicit.logicalOrigin().y() - winFrame.height();
                    msg("vRb", window, "setFrame:display:",
                            box(arena, x, y, winFrame.width(), winFrame.height()), (byte) 0);
                }
            }
        }
    }
    /// The Dock displays one icon shared by the application.
    @Override public void setWindowIcon(TrayIconImage image) {
        MacOSTray.applyImage(host.loop.app, "setApplicationIconImage:", image, image.width(), image.height());
    }

    /// Changes the native window title.
    @Override public void setTitle(String title) {
        try (var scope = pool()) { send(window,"setTitle:",str(title)); }
    }

    /// Handles client-drawn caption commands without intercepting the widget's pointer events.
    @Override public void activateCaptionButton(NonClientHitRegion button) {
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        switch (button) {
            case MINIMIZE_BUTTON -> {
                if ((number(window, "styleMask") & MINIATURIZABLE) != 0) send(window, "miniaturize:", NULL);
            }
            case MAXIMIZE_BUTTON -> {
                if ((number(window, "styleMask") & RESIZABLE) != 0) send(window, "zoom:", NULL);
            }
            case CLOSE_BUTTON -> host.loop.post(listener::onCloseRequested);
            case CLIENT, DRAG_AREA -> {}
        }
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
        return new MacOSPopupSurface(this,anchor,size);
    }
    /// Detaches children before closing their owner.
    @Override public void close() {
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) return;
        lock(false);
        attention(null);
        if (ownerWindow != null) {
            send(ownerWindow.window, "removeChildWindow:", window);
            ownerWindow = null;
        }
        for (var slot : java.util.List.copyOf(slots)) slot.close();
        for (var child : List.copyOf(host.surfaces))
            if (child instanceof MacOSPopupSurface panel && panel.owner==this) panel.close();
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
        var slot = new MacOSNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class MacOSNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.MACOS_NSVIEW; }
        /// Outer clip and unscaled inner content.
        private final MemorySegment clip, child;
        /// The Oruto content view is flipped, the two children are not.
        MacOSNativeViewSlot(NativeViewSlotConfig config) {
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

    /// Native state observations.
    private final WindowStateTracker states = new WindowStateTracker(this::request, this::limits, this::attention);
    /// Relative mouse ownership.
    private final PointerLockTracker pointer = new PointerLockTracker(this::lock);
    /// Mode to apply after AppKit's asynchronous fullscreen exit.
    private @Nullable WindowState pending;
    /// Active Dock notification.
    private long notification = -1;

    /// Adds top-level controls to the base surface.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WindowStateCapability.class) return type.cast(states);
        if (type == PointerLockCapability.class) return type.cast(pointer);
        if (type == WindowModalityCapability.class) return type.cast(this);
        return super.queryCapability(type);
    }

    /// Reports a confirmed relative mode, including during initial creation.
    boolean locked() { return pointer != null && pointer.isPointerLocked(); }

    /// Balances application cursor visibility with CoreGraphics association.
    boolean lock(boolean enabled) {
        if (locked() == enabled) return true;
        if (enabled && (!flag(window, "isKeyWindow") || !available("CGAssociateMouseAndMouseCursorPosition"))) return false;
        if ((int) call("CGAssociateMouseAndMouseCursorPosition", enabled ? 0 : 1) != 0 && enabled) return false;
        pointer.update(enabled);
        applyCursor(enabled);
        return true;
    }

    /// Reads the actual mode after AppKit transitions.
    void transitionEvent(String name) {
        if (states == null) return;
        if (name.equals("windowWillStartLiveResize:") || name.equals("windowDidEndLiveResize:")) return;
        if (name.equals("windowDidResignKey:")) lock(false);
        if (name.equals("windowDidBecomeKey:")) attention(null);
        if (name.equals("windowDidExitFullScreen:") && pending != null) {
            var next = pending;
            pending = null;
            request(next);
        }
        refreshState();
    }

    /// Samples native state without requesting another transition.
    private void refreshState() {
        states.update(flag(window, "isMiniaturized") ? WindowState.MINIMIZED
                : (number(window, "styleMask") & (1L << 14)) != 0 ? WindowState.FULLSCREEN
                : flag(window, "isZoomed") ? WindowState.MAXIMIZED : WindowState.NORMAL);
    }

    /// Avoids toggling an already active state.
    private void request(WindowState next) {
        boolean full = (number(window, "styleMask") & (1L << 14)) != 0;
        if (next != WindowState.MINIMIZED && flag(window, "isMiniaturized")) send(window, "deminiaturize:", NULL);
        if (full != (next == WindowState.FULLSCREEN)) {
            pending = full ? next : null;
            send(window, "toggleFullScreen:", NULL);
            return;
        }
        if (next == WindowState.MINIMIZED) send(window, "miniaturize:", NULL);
        else if (!full && flag(window, "isZoomed") != (next == WindowState.MAXIMIZED)) send(window, "zoom:", NULL);
        refreshState();
    }

    /// Content sizes use logical points.
    private void limits(WindowSizeConstraints bounds) {
        var min = bounds.minimum();
        var max = bounds.maximum();
        try (var a = Arena.ofConfined()) {
            msg("vP", window, "setContentMinSize:", a.allocateFrom(ValueLayout.JAVA_DOUBLE, (double) min.width(), (double) min.height()));
            msg("vP", window, "setContentMaxSize:", a.allocateFrom(ValueLayout.JAVA_DOUBLE,
                    MacOSWindowPolicy.maximum(max.width()), MacOSWindowPolicy.maximum(max.height())));
        }
    }

    /// Replaces an existing Dock request.
    private void attention(@Nullable AttentionUrgency urgency) {
        var app = ptr(cls("NSApplication"), "sharedApplication");
        if (notification >= 0) msg("vl", app, "cancelUserAttentionRequest:", notification);
        notification = urgency == null ? -1 : (long) msg("ll", app, "requestUserAttention:", MacOSWindowPolicy.attention(urgency));
    }
}
