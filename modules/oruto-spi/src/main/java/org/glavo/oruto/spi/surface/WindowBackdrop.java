package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.*;
/// Preferred compositor material behind a native window.
@NotNullByDefault
public enum WindowBackdrop {
    /// No material.
    NONE,
    /// Wallpaper tint.
    MICA,
    /// Alternate wallpaper tint.
    MICA_ALT,
    /// Translucent blur.
    ACRYLIC,
    /// Native glass with a blur fallback.
    LIQUID_GLASS
}
