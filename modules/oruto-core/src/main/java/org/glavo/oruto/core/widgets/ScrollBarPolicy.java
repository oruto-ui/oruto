package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;

/// Visibility of viewport scrollbars.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ScrollBarPolicy {
    /// Show overflowing axes.
    AUTO,
    /// Show even a full-length thumb.
    ALWAYS,
    /// Hide and disable hit testing.
    NEVER
}
