package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable physical-pixel blit shifting a source rectangle to a destination rectangle inside the same surface.
@NotNullByDefault
public record SoftwareCopyRect(int srcX, int srcY, int width, int height, int dstX, int dstY) {
    /// Validates that coordinates and dimensions are non-negative.
    public SoftwareCopyRect {
        if (srcX < 0 || srcY < 0 || dstX < 0 || dstY < 0) {
            throw new IllegalArgumentException("CopyRect coordinates must be non-negative");
        }
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("CopyRect dimensions must be non-negative");
        }
    }

    /// Returns whether this copy rectangle covers zero pixels.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }

    /// Returns the source bounds in physical pixels.
    public IntRect sourceRect() {
        return isEmpty() ? IntRect.EMPTY : new IntRect(srcX, srcY, width, height);
    }

    /// Returns the destination bounds in physical pixels.
    public IntRect destinationRect() {
        return isEmpty() ? IntRect.EMPTY : new IntRect(dstX, dstY, width, height);
    }

    /// Returns the number of pixels covered by this blit without integer overflow.
    public long area() {
        return (long) width * height;
    }

    /// Returns whether both source and destination rectangles fit within a surface of the given size.
    public boolean within(int surfaceWidth, int surfaceHeight) {
        return surfaceWidth >= 0 && surfaceHeight >= 0
                && (long) srcX + width <= surfaceWidth
                && (long) srcY + height <= surfaceHeight
                && (long) dstX + width <= surfaceWidth
                && (long) dstY + height <= surfaceHeight;
    }
}
