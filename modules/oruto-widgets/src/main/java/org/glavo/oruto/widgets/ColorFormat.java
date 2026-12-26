package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Text serialization and parsing formats supported by {@link ColorPicker}.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ColorFormat {
    /// Hexadecimal sRGB notation (`#RRGGBB` or `#RRGGBBAA`).
    HEX,
    /// Byte-scaled sRGB notation (`rgb(r, g, b)` or `rgba(r, g, b, a)`).
    RGB,
    /// Polar perceptual OKLCH notation (`oklch(l c h)` or `oklch(l c h / a)`).
    OKLCH
}
