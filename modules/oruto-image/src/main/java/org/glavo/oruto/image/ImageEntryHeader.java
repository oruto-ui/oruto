package org.glavo.oruto.image;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// An independently addressable image entry.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageEntryHeader(int index, int width, int height, PixelFormat naturalPixelFormat,
                               AlphaMode alphaMode, int bitsPerPixel) {
    /// Checks required values.
    public ImageEntryHeader {
        Objects.requireNonNull(naturalPixelFormat);
        Objects.requireNonNull(alphaMode);
        if (index < 0 || width <= 0 || height <= 0 || bitsPerPixel <= 0) {
            throw new IllegalArgumentException("Invalid image entry");
        }
    }
}
