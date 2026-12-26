package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Alignment of a content stop within its viewport.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ScrollSnapAlign {
    /// Free scrolling.
    NONE,
    /// Align leading edges.
    START,
    /// Align centers.
    CENTER,
    /// Align trailing edges.
    END
}
