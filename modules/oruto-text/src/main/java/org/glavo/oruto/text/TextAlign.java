package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Alignment within the available inline extent.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TextAlign {
    /// Logical leading edge.
    START,
    /// Center of the measure.
    CENTER,
    /// Logical trailing edge.
    END,
    /// Physical left or top.
    LEFT,
    /// Physical right or bottom.
    RIGHT,
    /// Distributes free space over eligible gaps on wrapped lines.
    JUSTIFY
}
