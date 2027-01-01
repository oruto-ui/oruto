package org.glavo.oruto.theme.material3;

import org.jetbrains.annotations.NotNullByDefault;

/// Horizontal width tier for Material Design 3 Expressive icon buttons.
@NotNullByDefault
public enum M3IconButtonWidth {
    /// Compact narrow target (`0.8x` height: `28x32`, `32x36`, `32x40`, `48x56`, `64x96`).
    NARROW,
    /// Canonical square target (`1.0x` height: `32x32`, `36x36`, `40x40`, `56x56`, `96x96`).
    DEFAULT,
    /// Wide pill target (`1.3x` height: `40x32`, `48x36`, `52x40`, `72x56`, `128x96`).
    WIDE
}
