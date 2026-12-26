package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Premultiplied linear blending operator.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuBlendState {
    /// Src over premultiplied.
    SRC_OVER_PREMULTIPLIED,
    /// Src.
    SRC,
    /// Clear.
    CLEAR,
    /// Dst over.
    DST_OVER,
    /// Src in.
    SRC_IN,
    /// Dst in.
    DST_IN,
    /// Src out.
    SRC_OUT,
    /// Dst out.
    DST_OUT,
    /// Src atop.
    SRC_ATOP,
    /// Plus.
    PLUS,
    /// Multiply.
    MULTIPLY,
    /// Screen.
    SCREEN,
    /// Overlay.
    OVERLAY,
    /// Darken.
    DARKEN,
    /// Lighten.
    LIGHTEN,
    /// Dual source lcd.
    DUAL_SOURCE_LCD
}
