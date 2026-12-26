package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Axes on which a host may flip a popup to avoid clipping.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PopupFlipRule {
    /// Preserve original placement.
    NONE,
    /// Mirror along the horizontal axis.
    FLIP_HORIZONTAL,
    /// Mirror along the vertical axis.
    FLIP_VERTICAL,
    /// Allow either or both axes.
    FLIP_BOTH
}
