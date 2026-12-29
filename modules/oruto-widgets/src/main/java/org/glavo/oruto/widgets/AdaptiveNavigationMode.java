package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Navigation presentation for the available width.
@NotNullByDefault
public enum AdaptiveNavigationMode {
    /// A header command opens a modal drawer.
    DRAWER,
    /// Narrow permanent icon and label strip.
    RAIL,
    /// Permanent leading navigation panel.
    SIDEBAR,
    /// Horizontal destinations below the content.
    BOTTOM_BAR,
    /// Horizontal destinations alongside an optional header.
    TOP_BAR
}
