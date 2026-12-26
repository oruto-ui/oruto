package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;

/// Native cursor identifiers for both display protocols.
@NotNullByDefault
public final class XdgCursorMapper {
    /// Static mappings only.
    private XdgCursorMapper() {}

    /// Protocol wp_cursor_shape_device_v1.shape, or zero to hide via wl_pointer.set_cursor.
    public static int wayland(CursorShape shape) {
        return switch (shape) {
            case DEFAULT -> 1;
            case POINTER -> 4;
            case PROGRESS -> 5;
            case WAIT -> 6;
            case CROSSHAIR -> 8;
            case TEXT -> 9;
            case MOVE -> 13;
            case NOT_ALLOWED -> 15;
            case GRAB -> 16;
            case GRABBING -> 17;
            case RESIZE_EW -> 26;
            case RESIZE_NS -> 27;
            case RESIZE_NESW -> 28;
            case RESIZE_NWSE -> 29;
            case NONE -> 0;
        };
    }

    /// X cursor font glyph, with mask at the following index. Minus one requests a blank cursor.
    public static int x11(CursorShape shape) {
        return switch (shape) {
            case DEFAULT -> 68;
            case POINTER -> 60;
            case TEXT -> 152;
            case CROSSHAIR -> 34;
            case MOVE, GRABBING -> 52;
            case NOT_ALLOWED -> 0;
            case WAIT, PROGRESS -> 150;
            case GRAB -> 58;
            case RESIZE_EW -> 108;
            case RESIZE_NS -> 116;
            case RESIZE_NESW -> 136;
            case RESIZE_NWSE -> 134;
            case NONE -> -1;
        };
    }
}
