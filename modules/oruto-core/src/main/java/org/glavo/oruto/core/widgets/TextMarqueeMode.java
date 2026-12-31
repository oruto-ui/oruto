package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects how single-line overflowing {@link TextWidget} content scrolls via the compositor.
@NotNullByDefault
public enum TextMarqueeMode {
    /// No marquee scrolling; applies standard {@link org.glavo.oruto.text.TextOverflow}.
    NONE,
    /// Scrolls to reveal the overflowing tail, pauses, and glides smoothly back to the start.
    PING_PONG,
    /// Scrolls continuously in one direction with a trailing gap and loops seamlessly.
    CIRCULAR
}
