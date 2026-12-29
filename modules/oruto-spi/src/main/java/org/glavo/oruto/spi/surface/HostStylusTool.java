package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Active end of a stylus.
@NotNullByDefault
public enum HostStylusTool {
    /// Non-pen input.
    NONE,
    /// Drawing tip.
    TIP,
    /// Eraser end.
    ERASER
}
