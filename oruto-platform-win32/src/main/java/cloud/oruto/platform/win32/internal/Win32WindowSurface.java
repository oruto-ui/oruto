package cloud.oruto.platform.win32.internal;

import cloud.oruto.base.geometry.*;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.jetbrains.annotations.NotNullByDefault;

import static cloud.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Top-level client surface with explicitly owned popup lifetimes.
@NotNullByDefault
final class Win32WindowSurface extends Win32Surface implements WindowSurface, WindowPlacementCapability {
    /// Outer frame relative to the owning monitor.
    @Override public Rect screenBounds() {
        try (var a = Arena.ofConfined()) {
            var r = a.allocate(16,4);
            GetWindowRect.check(hwnd,r);
            long id = MonitorFromWindow.pointer(hwnd,2).address();
            for (var d : loop.displays.displays()) if (d.displayId() == id)
                return d.logical(Win32Displays.rect(r,0));
            throw new IllegalStateException("Monitor disconnected");
        }
    }

    /// Moves without changing activation or stacking order.
    @Override public void setScreenBounds(Rect bounds) {
        var r = loop.displays.target(bounds).physical(bounds);
        SetWindowPos.check(hwnd,NULL,r.x(),r.y(),r.width(),r.height(),0x14);
    }

    /// Owned windows are closed before the parent HWND.
    final HashSet<Win32PopupSurface> popups = new HashSet<>();

    /// Creates an initially hidden client area.
    Win32WindowSurface(Win32EventLoop loop, WindowDescriptor descriptor) {
        super(loop, create(loop, descriptor));
    }

    /// Converts the requested logical client size into the decorated outer size.
    private static MemorySegment create(Win32EventLoop loop, WindowDescriptor descriptor) {
        int style = descriptor.decorated() ? 0x00CA0000 : 0x80000000;
        if (descriptor.resizable()) style |= 0x00050000;
        try (var temp = Arena.ofConfined()) {
            var rect = temp.allocate(16, 4);
            int dpi = GetDpiForSystem.number();
            float scale = dpi / 96f;
            rect.set(JAVA_INT, 8, Math.round(descriptor.initialLogicalSize().width() * scale));
            rect.set(JAVA_INT, 12, Math.round(descriptor.initialLogicalSize().height() * scale));
            AdjustWindowRectExForDpi.check(rect, style, 0, 0, dpi);
            int initial = descriptor.decorated() ? Integer.MIN_VALUE : 0;
            return loop.createHandle(0, style, descriptor.title(), initial, initial,
                    rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0),
                    rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4), NULL);
        }
    }

    /// Sets the native caption.
    @Override
    public void setTitle(String title) {
        requireLive();
        try (var temp = Arena.ofConfined()) {
            SetWindowTextW.check(hwnd, temp.allocateFrom(title, StandardCharsets.UTF_16LE));
        }
    }

    /// Showing the owner also reveals pending popups without activating them.
    @Override
    public void setVisible(boolean visible) {
        requireLive();
        ShowWindow.number(hwnd, visible ? 5 : 0);
        transition(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) {
            ShowWindow.number(popup.hwnd, visible ? 4 : 0);
        }
    }

    /// Opens a tool window at the requested logical anchor.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        requireLive();
        return new Win32PopupSurface(this, anchor, logicalSize);
    }

    /// Closes owned HWNDs while their owner is still valid.
    @Override
    void detachOwned() {
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) popup.close();
    }
}
