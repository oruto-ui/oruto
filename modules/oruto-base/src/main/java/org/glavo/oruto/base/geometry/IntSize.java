package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Nonnegative dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record IntSize(int width, int height) {
    /// Zero dimensions.
    public static final IntSize ZERO = new IntSize(0, 0);

    /// Rejects invalid dimensions.
    public IntSize {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Invalid size");
        }
    }

    /// Returns whether either dimension vanishes.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }

    /// Returns the exact area.
    public long pixelCount() {
        return (long) width * height;
    }
}
