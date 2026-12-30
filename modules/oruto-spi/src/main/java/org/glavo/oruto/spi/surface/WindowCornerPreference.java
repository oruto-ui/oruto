package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Requested native corner geometry for a top-level window or popup surface.
@NotNullByDefault
public enum WindowCornerPreference {
    /// Defers corner geometry to the operating system default.
    DEFAULT(0),
    /// Disables rounded corners.
    SQUARE(1),
    /// Applies standard rounded window corners.
    ROUND(2),
    /// Applies compact rounded corners suitable for popups and flyouts.
    ROUND_SMALL(3);

    /// Matching `DWM_WINDOW_CORNER_PREFERENCE` integer code.
    private final int dwmValue;

    /// Associates this preference with its Windows DWM attribute constant.
    WindowCornerPreference(int dwmValue) {
        this.dwmValue = dwmValue;
    }

    /// Returns the numeric `DWM_WINDOW_CORNER_PREFERENCE` value (`0..3`).
    public int dwmValue() {
        return dwmValue;
    }
}
