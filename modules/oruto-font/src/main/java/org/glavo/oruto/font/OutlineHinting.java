package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Device grid fitting for TrueType and compact PostScript outlines.
@NotNullByDefault
public enum OutlineHinting {
    /// Scale the design outline without running instructions.
    NONE,
    /// Emit smooth-fitted CFF points on the 26.6 grid or fit TrueType outlines in ClearType compatibility mode.
    SMOOTH,
    /// Fit both TrueType axes or round CFF stem widths to whole pixels.
    STRONG,
    /// Use native smooth device coordinates for CFF and script-specific automatic fitting for TrueType.
    AUTO_LIGHT
}
