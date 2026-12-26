package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation environment offered by a provider.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PlatformHostKind {
    /// Native window system.
    NATIVE,
    /// Browser-based presentation.
    WEB,
    /// Terminal cell-grid presentation.
    TERMINAL,
    /// Offscreen rendering without user interaction.
    HEADLESS
}
