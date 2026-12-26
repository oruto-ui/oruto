package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Inline and block axes for paragraph layout.
@SuppressWarnings("exports")
@NotNullByDefault
public enum WritingMode {
    /// Horizontal lines stacked downwards.
    HORIZONTAL_TB,
    /// Vertical columns progressing to the right.
    VERTICAL_LR,
    /// Vertical columns progressing to the left.
    VERTICAL_RL;

    /// Whether the inline axis is vertical.
    public boolean isVertical() {
        return this != HORIZONTAL_TB;
    }
}
