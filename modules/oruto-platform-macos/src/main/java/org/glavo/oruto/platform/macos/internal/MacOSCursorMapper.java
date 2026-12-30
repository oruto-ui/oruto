package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.CursorShape;

/// Portable shapes mapped to public NSCursor selectors.
@NotNullByDefault
public final class MacOSCursorMapper {
    /// Static mapping only.
    private MacOSCursorMapper() {}
    /// HIDE is balanced by unhide when the pointer exits the view.
    public static String selector(CursorShape shape) {
        return switch (shape) {
            case NONE -> "HIDE";
            case POINTER -> "pointingHandCursor";
            case TEXT -> "IBeamCursor";
            case CROSSHAIR -> "crosshairCursor";
            case GRAB -> "openHandCursor";
            case MOVE, GRABBING -> "closedHandCursor";
            case NOT_ALLOWED -> "operationNotAllowedCursor";
            case RESIZE_EW -> "resizeLeftRightCursor";
            case RESIZE_NS -> "resizeUpDownCursor";
            case RESIZE_NESW, RESIZE_NWSE -> "crosshairCursor";
            case DEFAULT, WAIT, PROGRESS -> "arrowCursor";
        };
    }
}
