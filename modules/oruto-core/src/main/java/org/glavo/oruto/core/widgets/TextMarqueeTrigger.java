package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Selects which interaction state activates a single-line {@link TextWidget} marquee.
@NotNullByDefault
public enum TextMarqueeTrigger {
    /// Activates when the text or its nearest interactive ancestor is focused, focus-within, or hovered.
    ON_FOCUS_OR_HOVER,
    /// Activates only when the text or its nearest interactive ancestor holds focus or focus-within.
    ON_FOCUS,
    /// Runs continuously whenever visible (automatically pauses when the window is occluded or hibernated).
    ALWAYS
}
