package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed CPU output layouts.
@NotNullByDefault
public enum CpuPixelFormat {
    /// Red first.
    RGBA8_UNORM(4, true),
    /// Blue first.
    BGRA8_UNORM(4, true),
    /// Opaque little-endian red, green and blue in 5, 6 and 5 bits.
    RGB565(2, false),
    /// Opaque Rec. 709 luminance.
    L8_UNORM(1, false),
    /// Four little-endian IEEE 754 binary16 channels (RGBA).
    RGBA16_FLOAT(8, true);

    /// Storage required by a single pixel.
    private final int bytes;
    /// Whether this layout includes an alpha channel.
    private final boolean alpha;

    /// Defines the pixel stride and alpha presence.
    CpuPixelFormat(int bytes, boolean alpha) {
        this.bytes = bytes;
        this.alpha = alpha;
    }

    /// Whether pixels store an alpha channel.
    public boolean hasAlpha() { return alpha; }

    /// Size of a packed pixel.
    public int bytesPerPixel() {
        return bytes;
    }
}
