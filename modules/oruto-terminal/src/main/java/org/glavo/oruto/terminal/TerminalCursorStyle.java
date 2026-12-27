package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;

/// Cursor appearance in DECSCUSR parameter order.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TerminalCursorStyle {
    /// Blinking block.
    BLINKING_BLOCK,
    /// Steady block.
    STEADY_BLOCK,
    /// Blinking underline.
    BLINKING_UNDERLINE,
    /// Steady underline.
    STEADY_UNDERLINE,
    /// Blinking bar.
    BLINKING_BAR,
    /// Steady bar.
    STEADY_BAR
}
