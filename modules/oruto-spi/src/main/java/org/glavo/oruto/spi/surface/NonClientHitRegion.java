package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Native titlebar behavior at a client point.
@SuppressWarnings("exports")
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
    CLOSE_BUTTON
}
