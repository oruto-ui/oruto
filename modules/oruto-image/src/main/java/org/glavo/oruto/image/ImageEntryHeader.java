package org.glavo.oruto.image;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// An independently addressable image entry.
@NotNullByDefault
public record ImageEntryHeader(int index, int width, int height, PixelFormat naturalPixelFormat,
                               AlphaMode alphaMode, int bitsPerPixel, int hotspotX, int hotspotY) {
    /// Checks required values and hotspot coordinates.
    public ImageEntryHeader {
        Objects.requireNonNull(naturalPixelFormat);
        Objects.requireNonNull(alphaMode);
        if (index < 0 || width <= 0 || height <= 0 || bitsPerPixel <= 0) {
            throw new IllegalArgumentException("Invalid image entry");
        }
        boolean absentHotspot = hotspotX == -1 && hotspotY == -1;
        boolean validHotspot = hotspotX >= 0 && hotspotY >= 0;
        if (!absentHotspot && !validHotspot) {
            throw new IllegalArgumentException("Hotspot coordinates must both be -1 or both be non-negative");
        }
    }

    /// Creates an entry header without cursor hotspot coordinates.
    public ImageEntryHeader(int index, int width, int height, PixelFormat naturalPixelFormat,
                            AlphaMode alphaMode, int bitsPerPixel) {
        this(index, width, height, naturalPixelFormat, alphaMode, bitsPerPixel, -1, -1);
    }

    /// Returns whether this entry defines cursor hotspot coordinates.
    public boolean hasHotspot() {
        return hotspotX >= 0 && hotspotY >= 0;
    }
}
