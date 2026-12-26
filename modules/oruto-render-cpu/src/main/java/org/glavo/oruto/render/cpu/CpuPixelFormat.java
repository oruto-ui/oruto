package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Packed CPU output layouts.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CpuPixelFormat {
    /// Red first.
    RGBA8_UNORM(4),
    /// Blue first.
    BGRA8_UNORM(4),
    /// Opaque little-endian red, green and blue in 5, 6 and 5 bits.
    RGB565(2),
    /// Opaque Rec. 709 luminance.
    L8_UNORM(1);

    /// Storage required by a single pixel.
    private final int bytes;

    /// Defines the pixel stride.
    CpuPixelFormat(int bytes) { this.bytes = bytes; }

    /// Whether pixels store an alpha channel.
    public boolean hasAlpha() { return bytes == 4; }

    /// Size of a packed pixel.
    public int bytesPerPixel() {
        return bytes;
    }
}
