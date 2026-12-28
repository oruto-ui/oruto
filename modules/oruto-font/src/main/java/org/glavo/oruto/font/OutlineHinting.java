package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Device grid fitting for TrueType outlines. Other formats retain their design geometry.
@NotNullByDefault
public enum OutlineHinting {
    /// Scale the design outline without running instructions.
    NONE,
    /// Preserve subpixel spacing while fitting vertical stems in ClearType compatibility mode.
    SMOOTH,
    /// Fit both axes for a full pixel grid.
    STRONG
}
