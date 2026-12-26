package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Main axis of a linear container.
@SuppressWarnings("exports")
@NotNullByDefault
public enum FlexDirection {
    /// Physical horizontal.
    ROW,
    /// Physical vertical.
    COLUMN,
    /// Reading direction, including horizontal RTL.
    INLINE,
    /// Line progression, including right-to-left vertical columns.
    BLOCK
}
