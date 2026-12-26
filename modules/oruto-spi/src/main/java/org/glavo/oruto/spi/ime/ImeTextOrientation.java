package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.NotNullByDefault;

/// Inline and block progression.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ImeTextOrientation {
    /// Lines progress down the page.
    HORIZONTAL,
    /// Columns progress from left to right.
    VERTICAL_LR,
    /// Columns progress from right to left.
    VERTICAL_RL
}
