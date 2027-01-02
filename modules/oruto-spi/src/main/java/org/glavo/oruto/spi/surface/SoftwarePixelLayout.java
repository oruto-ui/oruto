package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed sRGB scanline layouts for software presentation.
@NotNullByDefault
public enum SoftwarePixelLayout {
    /// Red, green, blue and premultiplied alpha.
    RGBA8_UNORM(32, true),
    /// Blue, green, red and premultiplied alpha.
    BGRA8_UNORM(32, true),
    /// Opaque little-endian red, green and blue with five, six and five bits.
    RGB565(16, false),
    /// Opaque big-endian byte-swapped red, green and blue with five, six and five bits.
    RGB565_SWAPPED(16, false),
    /// Opaque eight-bit Rec. 709 luminance.
    L8_UNORM(8, false),
    /// Opaque 1-bit monochrome Rec. 709 luminance packed MSB-first (8 pixels per byte).
    I1(1, false),
    /// Opaque 2-bit 4-level grayscale Rec. 709 luminance packed MSB-first (4 pixels per byte).
    I2(2, false),
    /// Opaque 4-bit 16-level grayscale Rec. 709 luminance packed MSB-first (2 pixels per byte).
    I4(4, false);

    /// Packed pixel width in bits.
    private final int bits;
    /// Whether the layout stores alpha.
    private final boolean alpha;

    /// Associates storage requirements with a layout.
    SoftwarePixelLayout(int bits, boolean alpha) {
        this.bits = bits;
        this.alpha = alpha;
    }

    /// Bits occupied by one packed pixel.
    public int bitsPerPixel() { return bits; }

    /// Whether pixels are packed multiple per byte (fewer than 8 bits per pixel).
    public boolean isSubByte() { return bits < 8; }

    /// Minimum horizontal pixel alignment required so partial updates never split a packed byte.
    public int requiredXAlignment() { return bits < 8 ? 8 / bits : 1; }

    /// Packed byte size required to store {@code pixelWidth} contiguous pixels.
    public int packedRowBytes(int pixelWidth) {
        if (pixelWidth < 0) {
            throw new IllegalArgumentException("pixelWidth must be non-negative, got " + pixelWidth);
        }
        return Math.toIntExact(Math.ceilDiv((long) pixelWidth * bits, 8L));
    }

    /// Bytes occupied by one pixel for byte-addressed layouts.
    /// Throws {@link UnsupportedOperationException} for sub-byte layouts ({@code I1}, {@code I2}, {@code I4}).
    public int bytesPerPixel() {
        if (bits < 8) {
            throw new UnsupportedOperationException(
                    "Sub-byte pixel layout " + name() + " (" + bits
                            + " bpp) has no integer bytesPerPixel(); use bitsPerPixel() or packedRowBytes(int)");
        }
        return bits / 8;
    }

    /// Whether transparency can be represented.
    public boolean hasAlpha() { return alpha; }
}
