package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Configures how mouse-wheel scrolling triggers zooming inside {@link InteractiveViewer}.
@NotNullByDefault
public enum WheelZoomMode {
    /// Zooms only when the platform control/command modifier is held during wheel scrolling (default).
    CTRL_WHEEL,
    /// Zooms on any wheel scroll event inside the viewport.
    ALWAYS,
    /// Disables mouse-wheel zooming completely.
    DISABLED
}
