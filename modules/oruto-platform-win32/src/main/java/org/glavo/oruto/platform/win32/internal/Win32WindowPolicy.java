package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowRole;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.Win32ABI.*;

/// Window-manager operations and native idle requirements.
@NotNullByDefault
public final class Win32WindowPolicy {
    /// Owning window.
    private final Win32WindowSurface window;
    /// Pending and confirmed presentation state.
    final WindowStateTracker states = new WindowStateTracker(this::request, this::resize, this::attention);
    /// Saved normal placement during fullscreen.
    private @Nullable MemorySegment placement;
    /// Original frame styles.
    private int style, extended;
    /// Suppresses intermediate WM_SIZE from style restoration.
    private boolean changing;

    /// Associates one policy with one HWND.
    Win32WindowPolicy(Win32WindowSurface window) { this.window = window; }

    /// Computes Win32 standard window style bits for the descriptor's decoration, resizability, and role.
    public static int windowStyle(WindowDescriptor descriptor) {
        int style;
        if (!descriptor.decorated()) {
            style = 0x80000000; // WS_POPUP
        } else if (descriptor.role() == WindowRole.DIALOG) {
            style = 0x00C80000; // WS_CAPTION | WS_SYSMENU (omits WS_MINIMIZEBOX / WS_MAXIMIZEBOX)
            if (descriptor.resizable()) style |= 0x00040000; // WS_THICKFRAME
        } else {
            style = 0x00CA0000; // WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX
            if (descriptor.resizable()) style |= 0x00050000; // WS_THICKFRAME | WS_MAXIMIZEBOX
        }
        return style | 0x02000000; // WS_CLIPCHILDREN keeps parent painting from overdrawing native child slots.
    }

    /// Computes Win32 extended window style bits for the descriptor's role.
    public static int extendedWindowStyle(WindowDescriptor descriptor) {
        return descriptor.role() == WindowRole.UTILITY ? 0x00000080 : 0; // WS_EX_TOOLWINDOW
    }

    /// ES_CONTINUOUS persists until replaced on the same thread.
    public static int executionFlags(boolean display, boolean system) {
        return 0x80000000 | (display ? 3 : system ? 1 : 0);
    }

    /// Applies inhibition on the message thread.
    public static void inhibit(boolean display, boolean system) {
        SetThreadExecutionState.number(executionFlags(display, system));
    }

    /// Reads actual OS state after programmatic or external transitions.
    void refresh() {
        if (changing) return;
        states.update(IsIconic.number(window.hwnd) != 0 ? WindowState.MINIMIZED
                : placement != null ? WindowState.FULLSCREEN
                : IsZoomed.number(window.hwnd) != 0 ? WindowState.MAXIMIZED : WindowState.NORMAL);
    }

    /// Saves and restores placement independently of maximize and minimize transitions.
    private void request(WindowState target) {
        window.requireLive();
        var hwnd = window.hwnd;
        changing = true;
        try (var a = Arena.ofConfined()) {
            if (target == WindowState.FULLSCREEN) {
                if (placement == null) {
                    var saved = Arena.ofAuto().allocate(44, 4);
                    saved.set(JAVA_INT, 0, 44);
                    GetWindowPlacement.check(hwnd, saved);
                    style = (int) GetWindowLongW.number(hwnd, -16);
                    extended = (int) GetWindowLongW.number(hwnd, -20);
                    placement = saved;
                }
                var info = a.allocate(40, 4);
                info.set(JAVA_INT, 0, 40);
                GetMonitorInfoW.check(MonitorFromWindow.pointer(hwnd, 2), info);
                var rect = Win32Displays.rect(info, 4);
                if (IsIconic.number(hwnd) != 0 || IsZoomed.number(hwnd) != 0) ShowWindow.number(hwnd, 9);
                SetWindowLongW.number(hwnd, -16, style & ~0x21C40000);
                SetWindowLongW.number(hwnd, -20, extended & ~0x20301);
                SetWindowPos.check(hwnd, NULL, rect.x(), rect.y(), rect.width(), rect.height(), 0x234);
            } else {
                if (placement != null) {
                    SetWindowLongW.number(hwnd, -16, style);
                    SetWindowLongW.number(hwnd, -20, extended);
                    var saved = placement;
                    placement = null;
                    SetWindowPlacement.check(hwnd, saved);
                    SetWindowPos.check(hwnd, NULL, 0, 0, 0, 0, 0x237);
                }
                ShowWindow.number(hwnd, target == WindowState.MAXIMIZED ? 3 : target == WindowState.MINIMIZED ? 6 : 9);
            }
        } finally {
            changing = false;
            refresh();
        }
    }

    /// Converts a logical client extent into an outer-frame extent.
    public static int outer(float size, int dpi, int border) {
        return size > 0 ? Math.max(1, Math.round(size * (dpi / 96f))) + border : 0;
    }

    /// Physical frame overhead at the destination DPI.
    private MemorySegment borders(Arena a, int dpi) {
        var r = a.allocate(16, 4);
        int normal = (int) GetWindowLongW.number(window.hwnd, -16);
        int ex = (int) GetWindowLongW.number(window.hwnd, -20);
        if (!AdjustWindowRectExForDpi.available() || AdjustWindowRectExForDpi.number(r, normal, 0, ex, dpi) == 0) {
            AdjustWindowRectEx.number(r, normal, 0, ex);
        }
        return r;
    }

    /// Writes only constrained tracking axes, preserving default system limits.
    void tracking(long address) {
        var limits = states.sizeConstraints();
        if (placement != null || limits.equals(WindowSizeConstraints.UNCONSTRAINED)) return;
        try (var a = Arena.ofConfined()) {
            var out = MemorySegment.ofAddress(address).reinterpret(CURRENT.minMaxInfo.byteSize());
            int dpi = Win32DPI.window(window.hwnd);
            var r = borders(a, dpi);
            int dx = r.get(JAVA_INT, 8) - r.get(JAVA_INT, 0);
            int dy = r.get(JAVA_INT, 12) - r.get(JAVA_INT, 4);
            for (int i = 0; i < 2; i++) {
                Size value = i == 0 ? limits.minimum() : limits.maximum();
                long pos = offset(CURRENT.minMaxInfo, i == 0 ? "ptMinTrackSize" : "ptMaxTrackSize");
                if (value.width() > 0) out.set(JAVA_INT, pos, outer(value.width(), dpi, dx));
                if (value.height() > 0) out.set(JAVA_INT, pos + 4, outer(value.height(), dpi, dy));
            }
        }
    }

    /// Immediately clamps a restored window.
    private void resize(WindowSizeConstraints limits) {
        window.requireLive();
        if (states.windowState() != WindowState.NORMAL) return;
        var size = window.metrics().logicalSize();
        var next = limits.constrain(size);
        if (next.equals(size)) return;
        try (var a = Arena.ofConfined()) {
            int dpi = Win32DPI.window(window.hwnd);
            var r = borders(a, dpi);
            SetWindowPos.check(window.hwnd, NULL, 0, 0,
                    outer(next.width(), dpi, r.get(JAVA_INT, 8) - r.get(JAVA_INT, 0)),
                    outer(next.height(), dpi, r.get(JAVA_INT, 12) - r.get(JAVA_INT, 4)), 0x16);
        }
    }

    /// Flashes the caption and taskbar without stealing focus.
    void attention(@Nullable AttentionUrgency urgency) {
        window.requireLive();
        try (var a = Arena.ofConfined()) {
            var layout = CURRENT.flashInfo;
            var info = a.allocate(layout);
            info.set(JAVA_INT, 0, (int) layout.byteSize());
            info.set(ADDRESS, offset(layout, "hwnd"), window.hwnd);
            info.set(JAVA_INT, offset(layout, "dwFlags"), urgency == null ? 0 : urgency == AttentionUrgency.CRITICAL ? 15 : 3);
            info.set(JAVA_INT, offset(layout, "uCount"), urgency == AttentionUrgency.INFORMATIONAL ? 1 : 0);
            FlashWindowEx.number(info);
        }
    }
}
