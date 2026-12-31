package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Caret stop convention used by forward word-jump commands.
@NotNullByDefault
public enum WordBoundaryStyle {
    /// Skips trailing whitespace to land at the start of the next word (Windows).
    NEXT_WORD_START,
    /// Skips leading whitespace to land at the end of the current or next word (macOS/Linux).
    WORD_END
}
