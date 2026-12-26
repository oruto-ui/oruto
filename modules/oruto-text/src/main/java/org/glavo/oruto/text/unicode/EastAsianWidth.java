package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// UAX #11 East Asian width.
@SuppressWarnings("exports")
@NotNullByDefault
public enum EastAsianWidth {
    /// Ambiguous.
    A,
    /// Fullwidth.
    F,
    /// Halfwidth.
    H,
    /// Neutral.
    N,
    /// Narrow.
    NA,
    /// Wide.
    W
}
