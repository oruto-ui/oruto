package org.glavo.oruto.print;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls how an Oruto scene viewport is mapped onto a page's printable area.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PageFitMode {
    /// Maps logical pixels at {@code 0.75 pt/px} (96 DPI), anchored top-left inside margins.
    ACTUAL_SIZE,
    /// Scales uniformly so the entire viewport fits centered inside margins.
    FIT_CONTAIN,
    /// Scales uniformly to match printable width, anchored at the top margin.
    FIT_WIDTH
}
