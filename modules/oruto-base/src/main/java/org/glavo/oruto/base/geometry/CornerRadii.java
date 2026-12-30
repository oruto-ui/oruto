package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Circular corner radii in clockwise order.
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
        return topLeft == 0 && topRight == 0 && bottomRight == 0 && bottomLeft == 0;
    }

    /// Returns concentric inner corner radii reduced by {@code inset}, clamped at zero.
    public CornerRadii inset(float inset) {
        if (!Float.isFinite(inset)) throw new IllegalArgumentException("Invalid inset: " + inset);
        if (inset <= 0f || isZero()) return this;
        return new CornerRadii(
                Math.max(0f, topLeft - inset),
                Math.max(0f, topRight - inset),
                Math.max(0f, bottomRight - inset),
                Math.max(0f, bottomLeft - inset));
    }

    /// Returns concentric inner corner radii reduced by {@code min(horizontalInset, verticalInset)}, clamped at zero.
    /// Using the smaller edge inset prevents inner curves from flattening prematurely on asymmetric padding.
    public CornerRadii inset(float horizontalInset, float verticalInset) {
        if (!Float.isFinite(horizontalInset) || !Float.isFinite(verticalInset)) {
            throw new IllegalArgumentException("Invalid insets: " + horizontalInset + ", " + verticalInset);
        }
        return inset(Math.min(horizontalInset, verticalInset));
    }
}
