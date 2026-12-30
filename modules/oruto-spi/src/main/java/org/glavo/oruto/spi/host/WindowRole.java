package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Semantic role hinting native window frame chrome, taskbar presence, and stacking behavior.
@NotNullByDefault
public enum WindowRole {
    /// Standard top-level application window with taskbar or dock entry.
    NORMAL,
    /// Top-level dialog window (typically omits minimize/maximize chrome where OS convention applies).
    DIALOG,
    /// Compact tool or palette window (excluded from taskbar where supported and floating above its owner).
    UTILITY
}
