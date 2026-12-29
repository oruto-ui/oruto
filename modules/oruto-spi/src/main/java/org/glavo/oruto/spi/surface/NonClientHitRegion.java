package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Native titlebar behavior at a client point.
@NotNullByDefault
public enum NonClientHitRegion {
    /// Application content.
    CLIENT,
    /// Window move handle.
    DRAG_AREA,
    /// Minimizes the window.
    MINIMIZE_BUTTON,
    /// Maximizes or restores the window and supports native snap layouts.
    MAXIMIZE_BUTTON,
    /// Requests window closure.
    CLOSE_BUTTON,
    /// Resizes from the top left corner.
    RESIZE_TOP_LEFT,
    /// Resizes from the top edge.
    RESIZE_TOP,
    /// Resizes from the top right corner.
    RESIZE_TOP_RIGHT,
    /// Resizes from the right edge.
    RESIZE_RIGHT,
    /// Resizes from the bottom right corner.
    RESIZE_BOTTOM_RIGHT,
    /// Resizes from the bottom edge.
    RESIZE_BOTTOM,
    /// Resizes from the bottom left corner.
    RESIZE_BOTTOM_LEFT,
    /// Resizes from the left edge.
    RESIZE_LEFT
}
