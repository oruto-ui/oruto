package org.glavo.oruto.scene.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed pixel layouts shared by scene image resources and software render targets.
@NotNullByDefault
public enum ScenePixelFormat {
    /// Red, green, blue, and alpha as 8-bit unsigned normalized channels.
    RGBA8_UNORM(32, true),
    /// Blue, green, red, and alpha as 8-bit unsigned normalized channels.
    BGRA8_UNORM(32, true),
    /// Opaque little-endian red, green, and blue in 5, 6, and 5 bits.
    RGB565(16, false),
    /// Opaque big-endian byte-swapped red, green, and blue in 5, 6, and 5 bits.
    RGB565_SWAPPED(16, false),
    /// Opaque Rec. 709 luminance.
    L8_UNORM(8, false),
    /// Four little-endian IEEE 754 binary16 channels (RGBA).
    RGBA16_FLOAT(64, true),
    /// Opaque 1-bit monochrome Rec. 709 luminance packed MSB-first (8 pixels per byte).
    I1(1, false),
    /// Opaque 2-bit 4-level grayscale Rec. 709 luminance packed MSB-first (4 pixels per byte).
    I2(2, false),
    /// Opaque 4-bit 16-level grayscale Rec. 709 luminance packed MSB-first (2 pixels per byte).
    I4(4, false);

    /// Storage required by a single pixel in bits.
    private final int bits;
    /// Whether this layout includes an alpha channel.
    private final boolean alpha;

    /// Defines the pixel bit width and alpha presence.
    ScenePixelFormat(int bits, boolean alpha) {
        this.bits = bits;
        this.alpha = alpha;
    }

    /// Whether pixels store an alpha channel.
    public boolean hasAlpha() {
        return alpha;
    }

    /// Size of a packed pixel in bits.
    public int bitsPerPixel() {
        return bits;
    }

    /// Whether multiple pixels share a single byte (fewer than 8 bits per pixel).
    public boolean isSubByte() {
        return bits < 8;
    }

    /// Minimum horizontal pixel alignment required so partial updates never split a packed byte.
    public int requiredXAlignment() {
        return bits < 8 ? 8 / bits : 1;
    }

    /// Packed byte size required to store {@code pixelWidth} contiguous pixels.
    public int packedRowBytes(int pixelWidth) {
        if (pixelWidth < 0) {
            throw new IllegalArgumentException("pixelWidth must be non-negative, got " + pixelWidth);
        }
        return Math.toIntExact(Math.ceilDiv((long) pixelWidth * bits, 8L));
    }

    /// Size of a packed pixel in bytes for byte-addressed formats.
    /// Throws {@link UnsupportedOperationException} for sub-byte formats ({@code I1}, {@code I2}, {@code I4}).
    public int bytesPerPixel() {
        if (bits < 8) {
            throw new UnsupportedOperationException(
                    "Sub-byte pixel format " + name() + " (" + bits
                            + " bpp) has no integer bytesPerPixel(); use bitsPerPixel() or packedRowBytes(int)");
        }
        return bits / 8;
    }
}
