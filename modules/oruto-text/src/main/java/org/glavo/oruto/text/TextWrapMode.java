package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Line-breaking strategy for soft-wrapped paragraphs.
@NotNullByDefault
public enum TextWrapMode {
    /// Fast first-fit greedy wrapping (default).
    GREEDY,
    /// Minimizes line-width variance while preserving the greedy line count (up to 6 lines).
    BALANCE,
    /// Bounded Knuth-Plass-style dynamic programming minimizing raggedness and discouraging orphan final words.
    PRETTY
}
