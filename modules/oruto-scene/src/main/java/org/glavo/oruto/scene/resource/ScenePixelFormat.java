package org.glavo.oruto.scene.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed pixel layouts shared by scene image resources and software render targets.
@NotNullByDefault
public enum ScenePixelFormat {
    /// Red, green, blue, and alpha as 8-bit unsigned normalized channels.
    RGBA8_UNORM(4, true),
    /// Blue, green, red, and alpha as 8-bit unsigned normalized channels.
    BGRA8_UNORM(4, true),
    /// Opaque little-endian red, green, and blue in 5, 6, and 5 bits.
    RGB565(2, false),
    /// Opaque big-endian byte-swapped red, green, and blue in 5, 6, and 5 bits.
    RGB565_SWAPPED(2, false),
    /// Opaque Rec. 709 luminance.
    L8_UNORM(1, false),
    /// Four little-endian IEEE 754 binary16 channels (RGBA).
    RGBA16_FLOAT(8, true);

    /// Storage required by a single pixel.
    private final int bytes;
    /// Whether this layout includes an alpha channel.
    private final boolean alpha;

    /// Defines the pixel byte size and alpha presence.
    ScenePixelFormat(int bytes, boolean alpha) {
        this.bytes = bytes;
        this.alpha = alpha;
    }

    /// Whether pixels store an alpha channel.
    public boolean hasAlpha() {
        return alpha;
    }

    /// Size of a packed pixel in bytes.
    public int bytesPerPixel() {
        return bytes;
    }
}
