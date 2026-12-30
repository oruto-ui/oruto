package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed sRGB scanline layouts for software presentation.
@NotNullByDefault
public enum SoftwarePixelLayout {
    /// Red, green, blue and premultiplied alpha.
    RGBA8_UNORM(4, true),
    /// Blue, green, red and premultiplied alpha.
    BGRA8_UNORM(4, true),
    /// Opaque little-endian red, green and blue with five, six and five bits.
    RGB565(2, false),
    /// Opaque big-endian byte-swapped red, green and blue with five, six and five bits.
    RGB565_SWAPPED(2, false),
    /// Opaque eight-bit Rec. 709 luminance.
    L8_UNORM(1, false);

    /// Packed pixel size.
    private final int bytes;
    /// Whether the layout stores alpha.
    private final boolean alpha;

    /// Associates storage requirements with a layout.
    SoftwarePixelLayout(int bytes, boolean alpha) {
        this.bytes = bytes;
        this.alpha = alpha;
    }

    /// Bytes occupied by one pixel.
    public int bytesPerPixel() { return bytes; }

    /// Whether transparency can be represented.
    public boolean hasAlpha() { return alpha; }
}
