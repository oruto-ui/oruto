package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical subpixel arrangement reported by the display or platform compositor.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DisplaySubpixelOrder {
    /// Unreported or unreliable panel geometry (treated as grayscale).
    UNKNOWN,
    /// Monochrome, grayscale-preferred, or subpixel AA disabled by OS policy.
    NONE,
    /// Standard horizontal red-green-blue stripe (left to right).
    RGB_HORIZONTAL,
    /// Reversed horizontal blue-green-red stripe (left to right).
    BGR_HORIZONTAL,
    /// Rotated vertical red-green-blue stripe (top to bottom).
    RGB_VERTICAL,
    /// Rotated vertical blue-green-red stripe (top to bottom).
    BGR_VERTICAL,
    /// Non-standard matrix such as OLED PenTile, QD-OLED triangular, or WOLED RWBG.
    NON_STANDARD
}
