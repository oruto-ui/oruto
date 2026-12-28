package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Device grid fitting for TrueType and compact PostScript outlines.
@NotNullByDefault
public enum OutlineHinting {
    /// Scale the design outline without running instructions.
    NONE,
    /// Preserve subpixel spacing while fitting vertical stems in ClearType compatibility mode.
    SMOOTH,
    /// Fit both TrueType axes or apply vertical CFF stem alignment.
    STRONG,
    /// Align vertical features from script-specific reference outlines without executing font programs.
    AUTO_LIGHT
}
