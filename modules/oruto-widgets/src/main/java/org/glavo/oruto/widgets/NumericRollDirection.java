package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Vertical rolling direction used by {@link NumericTextWidget} when digits change.
@NotNullByDefault
public enum NumericRollDirection {
    /// Infers upward roll when the numeric value increases and downward roll when it decreases.
    AUTO,
    /// Incoming digits always roll in from bottom to top.
    UP,
    /// Incoming digits always roll in from top to bottom.
    DOWN
}
