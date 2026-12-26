package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Stored-to-display EXIF transformation.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ImageOrientation {
    /// Display as stored.
    NORMAL,
    /// Mirror left to right.
    FLIP_HORIZONTAL,
    /// Rotate by a half turn.
    ROTATE_180,
    /// Mirror top to bottom.
    FLIP_VERTICAL,
    /// Reflect across the main diagonal.
    TRANSPOSE,
    /// Rotate clockwise by a quarter turn.
    ROTATE_90_CW,
    /// Reflect across the opposite diagonal.
    TRANSVERSE,
    /// Rotate counterclockwise by a quarter turn.
    ROTATE_270_CW;

    /// Returns the EXIF orientation code.
    public int exifValue() {
        return ordinal() + 1;
    }

    /// Reports whether display axes are exchanged.
    public boolean swapsDimensions() {
        return exifValue() >= 5;
    }

    /// Resolves an EXIF code in 1..8.
    public static ImageOrientation fromExif(int value) {
        if (value < 1 || value > 8) {
            throw new IllegalArgumentException("Invalid EXIF orientation");
        }
        return values()[value - 1];
    }
}
