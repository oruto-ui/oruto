package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Circular corner radii in clockwise order.
@SuppressWarnings("exports")
@NotNullByDefault
public record CornerRadii(float topLeft, float topRight, float bottomRight, float bottomLeft) {
    /// Square corners.
    public static final CornerRadii ZERO = all(0);

    /// Requires finite nonnegative radii.
    public CornerRadii {
        if (!(topLeft >= 0 && topRight >= 0 && bottomRight >= 0 && bottomLeft >= 0)
                || !Float.isFinite(Math.max(Math.max(topLeft, topRight), Math.max(bottomLeft, bottomRight)))) {
            throw new IllegalArgumentException("Invalid radius");
        }
    }

    /// Uses the same radius for all corners.
    public static CornerRadii all(float r) {
        return new CornerRadii(r, r, r, r);
    }

    /// Reports four square corners.
    public boolean isZero() {
        return topLeft == 0 && topRight == 0 && bottomLeft == 0 && bottomRight == 0;
    }
}
