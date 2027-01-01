package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical alignment of a child within a stack.
@NotNullByDefault
public enum Alignment {
    /// Top left.
    TOP_LEFT(0f, 0f),
    /// Top center.
    TOP_CENTER(0.5f, 0f),
    /// Top right.
    TOP_RIGHT(1f, 0f),
    /// Center left.
    CENTER_LEFT(0f, 0.5f),
    /// Center on both axes.
    CENTER(0.5f, 0.5f),
    /// Center right.
    CENTER_RIGHT(1f, 0.5f),
    /// Bottom left.
    BOTTOM_LEFT(0f, 1f),
    /// Bottom center.
    BOTTOM_CENTER(0.5f, 1f),
    /// Bottom right.
    BOTTOM_RIGHT(1f, 1f);

    /// Fraction of free horizontal space before the child.
    final float x;
    /// Fraction of free vertical space above the child.
    final float y;

    /// Defines the two anchor fractions.
    Alignment(float x, float y) {
        this.x = x;
        this.y = y;
    }

    /// Horizontal anchor fraction in {@code [0, 1]}.
    public float xFraction() {
        return x;
    }

    /// Vertical anchor fraction in {@code [0, 1]}.
    public float yFraction() {
        return y;
    }
}
