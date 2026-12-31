package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Requested native corner geometry for a top-level window or popup surface.
@NotNullByDefault
public enum WindowCornerPreference {
    /// Defers corner geometry to the operating system default.
    DEFAULT,
    /// Disables rounded corners.
    SQUARE,
    /// Applies standard rounded window corners.
    ROUND,
    /// Applies compact rounded corners suitable for popups and flyouts.
    ROUND_SMALL
}
