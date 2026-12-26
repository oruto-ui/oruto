package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// Permitted action before the next grapheme.
@SuppressWarnings("exports")
@NotNullByDefault
public enum BreakOpportunity {
    /// No line break.
    NONE,
    /// Optional soft wrap.
    ALLOWED,
    /// End of line or text.
    MANDATORY
}
