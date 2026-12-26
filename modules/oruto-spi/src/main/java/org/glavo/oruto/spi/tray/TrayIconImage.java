package org.glavo.oruto.spi.tray;

import java.util.Arrays;
import org.jetbrains.annotations.*;
/// Immutable top-down, straight-alpha sRGB icon.
@NotNullByDefault
@SuppressWarnings("exports")
public record TrayIconImage(int width, int height, byte @Unmodifiable [] rgba8Pixels) {
    /// Requires exactly four bytes per pixel.
    public TrayIconImage {
        if (width <= 0 || height <= 0 || (long)width * height > Integer.MAX_VALUE / 4
                || rgba8Pixels.length != width * height * 4) throw new IllegalArgumentException("Invalid icon dimensions");
        rgba8Pixels = rgba8Pixels.clone();
    }

    /// Returns a detached pixel snapshot.
    @Override public byte @Unmodifiable [] rgba8Pixels() { return rgba8Pixels.clone(); }

    /// Compares dimensions and pixel contents.
    @Override public boolean equals(@Nullable Object other) {
        return this == other || other instanceof TrayIconImage img
                && width == img.width && height == img.height && Arrays.equals(rgba8Pixels, img.rgba8Pixels);
    }

    /// Hashes dimensions and pixel contents.
    @Override public int hashCode() {
        return 31 * (31 * width + height) + Arrays.hashCode(rgba8Pixels);
    }

    /// Formats dimensions without dumping raw pixels.
    @Override public String toString() {
        return "TrayIconImage[width=" + width + ", height=" + height + ", byteLength=" + rgba8Pixels.length + "]";
    }
}
