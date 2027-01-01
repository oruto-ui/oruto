package org.glavo.oruto.platform.win32.internal;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Non-client geometry and transparent input regions for one HWND.
@NotNullByDefault
public final class WindowFrame implements TitlebarCapability, OverlayCapability, WindowBackdropCapability, WindowFrameStyleCapability {
    /// Window owning the native frame.
    private final Win32Surface window;
    /// Most recently accepted compositor policy.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// Queries attribute support without changing the window.
    @Override public boolean isBackdropSupported(WindowBackdrop value) {
        window.requireLive();
        if (value == WindowBackdrop.NONE) return true;
        if (!DwmGetWindowAttribute.available() || !DwmSetWindowAttribute.available()) return false;
        try (var arena = Arena.ofConfined()) {
            return DwmGetWindowAttribute.number(window.hwnd, 38, arena.allocate(JAVA_INT), 4) == 0;
        }
    }

    /// Current DWM material.
    @Override public WindowBackdrop backdrop() { return material; }

    /// Updates client margins only after DWM has accepted the requested material.
    @Override public boolean setBackdrop(WindowBackdrop value) {
        window.requireLive();
        if (material == value) return true;
        if (!DwmSetWindowAttribute.available()) return false;
        int type = switch (value) {
            case NONE -> 1;
            case MICA -> 2;
            case ACRYLIC, LIQUID_GLASS -> 3;
            case MICA_ALT -> 4;
        };
        try (var arena = Arena.ofConfined()) {
            if (DwmSetWindowAttribute.number(window.hwnd, 38, arena.allocateFrom(JAVA_INT, type), 4) != 0)
                return false;
            material = value;
            refreshAppearance();
            margins();
            return true;
        }
    }

    /// Follows the current system color scheme even when no backdrop material is active.
    void refreshAppearance() {
        if (!DwmSetWindowAttribute.available()) return;
        try (var arena = Arena.ofConfined()) {
            boolean dark = window.loop.appearance().currentAppearance().colorScheme() == org.glavo.oruto.spi.host.ColorScheme.DARK;
            DwmSetWindowAttribute.number(window.hwnd, 20, arena.allocateFrom(JAVA_INT, dark ? 1 : 0), 4);
        }
    }

    /// Maps a portable {@link WindowCornerPreference} to its Windows `DWM_WINDOW_CORNER_PREFERENCE` code.
    public static int dwmCornerValue(WindowCornerPreference preference) {
        Objects.requireNonNull(preference, "preference");
        return switch (preference) {
            case DEFAULT -> 0;
            case SQUARE -> 1;
            case ROUND -> 2;
            case ROUND_SMALL -> 3;
        };
    }

    /// Requests a Windows 11 DWM rounded-corner policy (`DWMWA_WINDOW_CORNER_PREFERENCE = 33`).
    @Override
    public boolean setCornerPreference(WindowCornerPreference preference) {
        window.requireLive();
        Objects.requireNonNull(preference, "preference");
        if (!DwmSetWindowAttribute.available()) return false;
        try (var arena = Arena.ofConfined()) {
            return DwmSetWindowAttribute.number(window.hwnd, 33,
                    arena.allocateFrom(JAVA_INT, dwmCornerValue(preference)), 4) == 0;
        }
    }

    /// Requests a Windows 11 DWM frame border color (`DWMWA_BORDER_COLOR = 34`).
    @Override
    public boolean setBorderColor(@Nullable Color color) {
        window.requireLive();
        if (!DwmSetWindowAttribute.available()) return false;
        try (var arena = Arena.ofConfined()) {
            return DwmSetWindowAttribute.number(window.hwnd, 34,
                    arena.allocateFrom(JAVA_INT, toDWMColorRef(color)), 4) == 0;
        }
    }

    /// Encodes a border color as a DWM COLORREF (`0xFFFFFFFF` default, `0xFFFFFFFE` none, or `0x00BBGGRR`).
    public static int toDWMColorRef(@Nullable Color color) {
        if (color == null) return 0xFFFFFFFF;
        if (color.alpha() <= 0f) return 0xFFFFFFFE;
        var srgb = color.toSRGB();
        int r = Math.clamp(Math.round(srgb.c0() * 255f), 0, 255);
        int g = Math.clamp(Math.round(srgb.c1() * 255f), 0, 255);
        int b = Math.clamp(Math.round(srgb.c2() * 255f), 0, 255);
        return r | (g << 8) | (b << 16);
    }

    /// Controls whether the system draws the caption.
    private TitlebarMode mode = TitlebarMode.SYSTEM;
    /// Optional logical caption layout.
    private @Nullable BiFunction<Float, Float, NonClientHitRegion> handler;
    /// Explicit regions take priority over whole-window transparency.
    private @Nullable @Unmodifiable List<Rect> regions;
    /// Default policy outside regional mode.
    private boolean transparent;

    /// Retains the window for DPI and lifetime checks.
    WindowFrame(Win32Surface window) {
        this.window = window;
    }

    /// Recalculates non-client geometry without moving or activating the window.
    @Override
    public void setTitlebarMode(TitlebarMode mode) {
        window.requireLive();
        if (this.mode == mode) return;
        this.mode = Objects.requireNonNull(mode);
        margins();
        SetWindowPos.check(window.hwnd, NULL, 0, 0, 0, 0, 0x37);
    }

    /// Restores the merged caption inset when disabling a material.
    private void margins() {
        if (!DwmExtendFrameIntoClientArea.available()) return;
        try (var arena = Arena.ofConfined()) {
            var margins = arena.allocate(16, 4);
            if (material != WindowBackdrop.NONE) margins.fill((byte)-1);
            else if (mode == TitlebarMode.MERGED) margins.set(JAVA_INT, 8, 1);
            DwmExtendFrameIntoClientArea.number(window.hwnd, margins);
        }
    }

    /// Current caption policy.
    @Override
    public TitlebarMode titlebarMode() {
        return mode;
    }

    /// Supplies client-defined caption regions.
    @Override
    public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
        window.requireLive();
        this.handler = handler;
    }

    /// Converts physical caption button sizes into client coordinates.
    @Override
    public Rect captionControlsInset() {
        window.requireLive();
        int dpi = Win32DPI.window(window.hwnd);
        float width = window.metrics().logicalSize().width();
        float controls = Math.min(width, 3 * Win32DPI.metric(30, dpi) * 96f / dpi);
        return new Rect(width - controls, 0, controls, Win32DPI.metric(31, dpi) * 96f / dpi);
    }

    /// Selects HWND_TOPMOST or HWND_NOTOPMOST without stealing focus.
    @Override
    public void setAlwaysOnTop(boolean enabled) {
        window.requireLive();
        SetWindowPos.check(window.hwnd, MemorySegment.ofAddress(enabled ? -1 : -2), 0, 0, 0, 0, 0x13);
    }

    /// Updates the whole-window input policy.
    @Override
    public void setClickThrough(boolean enabled) {
        window.requireLive();
        transparent = enabled;
        updateStyle();
    }

    /// Takes an independent snapshot of the interactive rectangles.
    @Override
    public void setInputRegions(@Nullable @Unmodifiable List<Rect> interactiveLogicalRects) {
        window.requireLive();
        regions = interactiveLogicalRects == null ? null : List.copyOf(interactiveLogicalRects);
        updateStyle();
    }

    /// WS_EX_TRANSPARENT is only suitable for uniform transparency.
    private void updateStyle() {
        int style = GetWindowLongW.number(window.hwnd, -20);
        int next = (regions == null ? transparent : regions.isEmpty()) ? style | 32 : style & ~32;
        if (next != style) SetWindowLongW.number(window.hwnd, -20, next);
    }

    /// Computes the maximized client RECT in physical screen coordinates, reserving 1px clearance
    /// along an auto-hide taskbar edge so the shell can reveal the taskbar on hover.
    public static IntRect maximizedClientRect(
            IntRect monitorRect,
            IntRect workRect,
            boolean autoHideTaskbar,
            int taskbarEdge
    ) {
        int left = workRect.x();
        int top = workRect.y();
        int right = workRect.x() + workRect.width();
        int bottom = workRect.y() + workRect.height();
        if (autoHideTaskbar && workRect.equals(monitorRect)) {
            switch (taskbarEdge) {
                case 0 -> left += 1;   // ABE_LEFT
                case 1 -> top += 1;    // ABE_TOP
                case 2 -> right -= 1;  // ABE_RIGHT
                default -> bottom -= 1; // ABE_BOTTOM or unknown secondary-monitor edge
            }
        }
        if (right <= left) right = left + 1;
        if (bottom <= top) bottom = top + 1;
        return new IntRect(left, top, right - left, bottom - top);
    }

    /// Queries the taskbar auto-hide flag and docked edge when `SHAppBarMessage` is available.
    private static int queryAutoHideTaskbarEdge(Arena arena, IntRect monitorRect) {
        if (!SHAppBarMessage.available()) return -1;
        var layout = Win32ABI.CURRENT.appBarData;
        var data = arena.allocate(layout);
        data.set(JAVA_INT, 0, (int) layout.byteSize());
        long state = SHAppBarMessage.result(4, data); // ABM_GETSTATE
        if ((state & 1L) == 0L) return -1; // ABS_AUTOHIDE
        data.fill((byte) 0);
        data.set(JAVA_INT, 0, (int) layout.byteSize());
        if (SHAppBarMessage.result(5, data) != 0L) { // ABM_GETTASKBARPOS
            int edge = data.get(JAVA_INT, Win32ABI.offset(layout, "uEdge"));
            var barRect = Win32Displays.rect(data, (int) Win32ABI.offset(layout, "rc"));
            if (!barRect.intersect(monitorRect).isEmpty() && edge >= 0 && edge <= 3) return edge;
        }
        // Secondary monitors in Windows 10/11 may auto-hide without reporting through ABM_GETTASKBARPOS.
        return 3;
    }

    /// Keeps the whole frame as client space except for maximized monitor overflow and auto-hide taskbars.
    @SuppressWarnings("restricted")
    long calculate(long address) {
        if (mode != TitlebarMode.MERGED) return Long.MIN_VALUE;
        if (IsZoomed.number(window.hwnd) != 0) {
            try (var arena = Arena.ofConfined()) {
                var monitor = MonitorFromWindow.handle(window.hwnd, 2);
                var info = arena.allocate(40, 4);
                info.set(JAVA_INT, 0, 40);
                GetMonitorInfoW.check(monitor, info);
                var monitorRect = Win32Displays.rect(info, 4);
                var workRect = Win32Displays.rect(info, 20);
                int edge = workRect.equals(monitorRect) ? queryAutoHideTaskbarEdge(arena, monitorRect) : -1;
                var adjusted = maximizedClientRect(monitorRect, workRect, edge >= 0, edge);
                var out = MemorySegment.ofAddress(address).reinterpret(16);
                out.set(JAVA_INT, 0, adjusted.x());
                out.set(JAVA_INT, 4, adjusted.y());
                out.set(JAVA_INT, 8, adjusted.x() + adjusted.width());
                out.set(JAVA_INT, 12, adjusted.y() + adjusted.height());
            }
        }
        return 0;
    }

    /// Packs a logical client point in WM_NCHITTEST screen coordinates.
    public long screenPoint(float x, float y) {
        window.requireLive();
        try (var arena = Arena.ofConfined()) {
            var point = arena.allocate(8, 4);
            point.set(JAVA_INT, 0, Math.round(x * window.metrics().scaleFactor()));
            point.set(JAVA_INT, 4, Math.round(y * window.metrics().scaleFactor()));
            ClientToScreen.check(window.hwnd, point);
            return (point.get(JAVA_INT, 0) & 0xFFFFL) | ((point.get(JAVA_INT, 4) & 0xFFFFL) << 16);
        }
    }

    /// Tests a signed physical screen point before native caption handling.
    long hit(long packed) {
        if (!transparent && regions == null && mode == TitlebarMode.SYSTEM) return Long.MIN_VALUE;
        try (var arena = Arena.ofConfined()) {
            var point = arena.allocate(8, 4);
            point.set(JAVA_INT, 0, (short) packed);
            point.set(JAVA_INT, 4, (short) (packed >>> 16));
            ScreenToClient.exactCheck(window.hwnd, point);
            int x = point.get(JAVA_INT, 0);
            int y = point.get(JAVA_INT, 4);
            float scale = window.metrics().scaleFactor();
            if (regions == null ? transparent : regions.stream().noneMatch(r -> r.contains(x / scale, y / scale))) {
                return -1;
            }
            if (mode == TitlebarMode.SYSTEM) return Long.MIN_VALUE;
            if ((GetWindowLongW.number(window.hwnd, -16) & 0x40000) != 0 && IsZoomed.number(window.hwnd) == 0) {
                int dpi = Win32DPI.window(window.hwnd);
                int edge = Win32DPI.metric(32, dpi) + Win32DPI.metric(92, dpi);
                var size = window.metrics().physicalSize();
                boolean left = x < edge;
                boolean right = x >= size.width() - edge;
                if (y < edge) {
                    if (left) return 13;
                    if (right) return 14;
                    if (handler != null) {
                        var region = handler.apply(x / scale, y / scale);
                        if (region == NonClientHitRegion.MINIMIZE_BUTTON
                                || region == NonClientHitRegion.MAXIMIZE_BUTTON
                                || region == NonClientHitRegion.CLOSE_BUTTON) {
                            int thin = Math.min(edge, Math.round(4 * scale));
                            if (y >= thin) {
                                return switch (region) {
                                    case MINIMIZE_BUTTON -> 8;
                                    case MAXIMIZE_BUTTON -> 9;
                                    case CLOSE_BUTTON -> 20;
                                    default -> 12;
                                };
                            }
                        }
                    }
                    return 12;
                }
                if (y >= size.height() - edge) return left ? 16 : right ? 17 : 15;
                if (left) return 10;
                if (right) return 11;
            }
            if (handler == null) return 1;
            return switch (handler.apply(x / scale, y / scale)) {
                case CLIENT -> 1;
                case DRAG_AREA -> 2;
                case RESIZE_TOP_LEFT -> 13;
                case RESIZE_TOP -> 12;
                case RESIZE_TOP_RIGHT -> 14;
                case RESIZE_RIGHT -> 11;
                case RESIZE_BOTTOM_RIGHT -> 17;
                case RESIZE_BOTTOM -> 15;
                case RESIZE_BOTTOM_LEFT -> 16;
                case RESIZE_LEFT -> 10;
                case MINIMIZE_BUTTON -> 8;
                case MAXIMIZE_BUTTON -> 9;
                case CLOSE_BUTTON -> 20;
            };
        }
    }
}
