package org.glavo.oruto.platform.xdg.internal;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.spi.host.WindowRole;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Window manager wire formats.
@NotNullByDefault
public final class XDGWindowPolicy {
    /// No instances.
    private XDGWindowPolicy() {}

    /// Decodes xdg_toplevel.configure, with fullscreen taking precedence.
    public static WindowState state(MemorySegment states) {
        WindowState result = WindowState.NORMAL;
        for (long offset = 0; offset + 4 <= states.byteSize(); offset += 4) {
            int state = states.get(ValueLayout.JAVA_INT, offset);
            if (state == 2) return WindowState.FULLSCREEN;
            if (state == 1) result = WindowState.MAXIMIZED;
        }
        return result;
    }

    /// ICCCM WM_SIZE_HINTS in native 32-bit words.
    public static int[] hints(WindowSizeConstraints bounds, float scale, boolean resizable,
                              int flags, int x, int y, int width, int height) {
        var min = bounds.minimum();
        var max = bounds.maximum();
        if (!resizable || min.width() > 0 || min.height() > 0) flags |= 16;
        if (!resizable || max.width() > 0 || max.height() > 0) flags |= 32;
        return new int[] {flags, x, y, width, height,
                resizable ? Math.round(min.width() * scale) : width,
                resizable ? Math.round(min.height() * scale) : height,
                resizable ? maximum(max.width(), scale) : width,
                resizable ? maximum(max.height(), scale) : height,
                0, 0, 0, 0, 0, 0, 0, 0, 0};
    }

    /// Wayland optional modal dialog protocol global name.
    public static final String XDG_DIALOG_GLOBAL = "xdg_wm_dialog_v1";

    /// Returns the EWMH {@code _NET_WM_WINDOW_TYPE} atom name corresponding to {@code role}.
    public static String x11WindowTypeAtom(WindowRole role) {
        return switch (role) {
            case NORMAL -> "_NET_WM_WINDOW_TYPE_NORMAL";
            case DIALOG -> "_NET_WM_WINDOW_TYPE_DIALOG";
            case UTILITY -> "_NET_WM_WINDOW_TYPE_UTILITY";
        };
    }

    /// Reports whether Wayland native modal hints can be emitted (otherwise client-side gating applies).
    public static boolean supportsWaylandModalDialog(boolean dialogGlobalPresent, boolean modal) {
        return dialogGlobalPresent && modal;
    }

    /// X11 has no separate flags per axis.
    private static int maximum(float logical, float scale) {
        return logical == 0 ? Integer.MAX_VALUE : Math.max(1, Math.round(logical * scale));
    }
}
