package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation state of a top-level window.
@NotNullByDefault
public enum WindowState {
    /// Restored bounds.
    NORMAL,
    /// Iconified window.
    MINIMIZED,
    /// Work area.
    MAXIMIZED,
    /// Full display.
    FULLSCREEN
}
