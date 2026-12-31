package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Pointer click count that activates collection items such as rows, nodes, or grid cells.
@NotNullByDefault
public enum ItemActivationPolicy {
    /// Single click selects; double click activates (Windows, macOS, GNOME).
    DOUBLE_CLICK,
    /// Single click activates directly (KDE, Android).
    SINGLE_CLICK
}
