package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Nonnegative dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record Size(float width, float height) {
    /// Zero dimensions.
    public static final Size ZERO = new Size(0, 0);

    /// Rejects invalid dimensions.
    public Size {
        if (!(width >= 0 && height >= 0) || !Float.isFinite(width) || !Float.isFinite(height)) {
            throw new IllegalArgumentException("Invalid size");
        }
    }

    /// Returns whether either dimension vanishes.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }
}
