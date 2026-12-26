package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Paragraph or resolved inline direction.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TextDirection {
    /// Left to right.
    LTR,
    /// Right to left.
    RTL,
    /// First strong direction, defaulting to LTR.
    AUTO
}
