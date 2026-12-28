package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Primary gamut advertised by a display output.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DisplayColorSpace {
    /// Standard sRGB gamut.
    SRGB,
    /// Wide Display P3 gamut.
    DISPLAY_P3,
    /// Wide ITU-R BT.2020 gamut.
    REC_2020,
    /// Extended linear sRGB gamut supporting HDR headroom above 1.0.
    EXTENDED_LINEAR_SRGB
}
