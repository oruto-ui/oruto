package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Non-negative finite logical edge offsets ordered clockwise as top, right, bottom, left.
@NotNullByDefault
public record Insets(float top, float right, float bottom, float left) {
    /// Zero expansion on all four edges.
    public static final Insets ZERO = new Insets(0f, 0f, 0f, 0f);

    /// Validates that every edge is finite and non-negative.
    public Insets {
        if (!(top >= 0f && right >= 0f && bottom >= 0f && left >= 0f)
                || !Float.isFinite(top) || !Float.isFinite(right)
                || !Float.isFinite(bottom) || !Float.isFinite(left)) {
            throw new IllegalArgumentException(
                    "Invalid insets (top=" + top + ", right=" + right + ", bottom=" + bottom + ", left=" + left + ")");
        }
    }

    /// Creates insets with explicit top, right, bottom, and left values.
    public static Insets of(float top, float right, float bottom, float left) {
        return new Insets(top, right, bottom, left);
    }

    /// Creates uniform insets applied equally to all four edges.
    public static Insets all(float value) {
        return value == 0f ? ZERO : new Insets(value, value, value, value);
    }

    /// Creates symmetric insets using {@code horizontal} for left/right and {@code vertical} for top/bottom.
    public static Insets symmetric(float horizontal, float vertical) {
        return horizontal == 0f && vertical == 0f ? ZERO : new Insets(vertical, horizontal, vertical, horizontal);
    }

    /// Creates insets expanding only the left and right edges.
    public static Insets horizontal(float value) {
        return symmetric(value, 0f);
    }

    /// Creates insets expanding only the top and bottom edges.
    public static Insets vertical(float value) {
        return symmetric(0f, value);
    }

    /// Reports whether all four edges are zero.
    public boolean isZero() {
        return top == 0f && right == 0f && bottom == 0f && left == 0f;
    }
}
