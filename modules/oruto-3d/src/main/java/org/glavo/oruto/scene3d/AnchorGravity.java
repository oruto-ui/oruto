package org.glavo.oruto.scene3d;

import org.jetbrains.annotations.NotNullByDefault;

/// Anchor point within a projected 2D overlay widget aligned to its 3D anchor coordinate.
@NotNullByDefault
public enum AnchorGravity {
    /// Aligns the widget's top-left corner to the projected anchor.
    TOP_LEFT(0f, 0f),
    /// Aligns the widget's top edge center to the projected anchor.
    TOP_CENTER(0.5f, 0f),
    /// Aligns the widget's top-right corner to the projected anchor.
    TOP_RIGHT(1f, 0f),
    /// Aligns the widget's left edge center to the projected anchor.
    CENTER_LEFT(0f, 0.5f),
    /// Centers the widget directly on the projected anchor.
    CENTER(0.5f, 0.5f),
    /// Aligns the widget's right edge center to the projected anchor.
    CENTER_RIGHT(1f, 0.5f),
    /// Aligns the widget's bottom-left corner to the projected anchor.
    BOTTOM_LEFT(0f, 1f),
    /// Aligns the widget's bottom edge center to the projected anchor.
    BOTTOM_CENTER(0.5f, 1f),
    /// Aligns the widget's bottom-right corner to the projected anchor.
    BOTTOM_RIGHT(1f, 1f);

    /// Normalized horizontal alignment fraction in {@code [0, 1]}.
    private final float alignX;
    /// Normalized vertical alignment fraction in {@code [0, 1]}.
    private final float alignY;

    /// Creates a gravity constant with explicit normalized alignment fractions.
    AnchorGravity(float alignX, float alignY) {
        this.alignX = alignX;
        this.alignY = alignY;
    }

    /// Returns the horizontal anchor alignment fraction ({@code 0f}, {@code 0.5f}, or {@code 1f}).
    public float alignX() {
        return alignX;
    }

    /// Returns the vertical anchor alignment fraction ({@code 0f}, {@code 0.5f}, or {@code 1f}).
    public float alignY() {
        return alignY;
    }
}
