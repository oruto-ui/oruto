package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects which face button confirms and which cancels.
@NotNullByDefault
public enum ConfirmButtonPolicy {
    /// Chooses {@link #EAST_CONFIRM} for {@link ControllerGlyphStyle#NINTENDO} and {@link #SOUTH_CONFIRM} otherwise.
    AUTO_BY_GLYPH,
    /// Lower face button confirms and right cancels.
    SOUTH_CONFIRM,
    /// Right face button confirms and lower cancels.
    EAST_CONFIRM;

    /// Resolves {@link #AUTO_BY_GLYPH} against the active controller glyph style.
    public ConfirmButtonPolicy resolve(ControllerGlyphStyle style) {
        if (this != AUTO_BY_GLYPH) return this;
        return style == ControllerGlyphStyle.NINTENDO ? EAST_CONFIRM : SOUTH_CONFIRM;
    }
}
