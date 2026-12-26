package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Channel order and component representation.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PixelFormat {
    /// Four unsigned normalized bytes in RGBA order.
    RGBA8_UNORM(4),
    /// Four unsigned normalized bytes in BGRA order.
    BGRA8_UNORM(4),
    /// Four unsigned normalized 16-bit channels in `ByteOrder.nativeOrder()` for
    /// GPU uploads and `ValueLayout.JAVA_SHORT_UNALIGNED`. PNG converts to and from big-endian samples.
    RGBA16_UNORM(8),
    /// Four binary16 channels in `ByteOrder.nativeOrder()` for GPU uploads and
    /// `ValueLayout.JAVA_SHORT_UNALIGNED`. PNG uses big-endian integer samples and cannot store binary16.
    RGBA16_FLOAT(8),
    /// One unsigned normalized red byte.
    R8_UNORM(1);

    /// Storage per pixel.
    private final int bytes;

    /// Defines the packed size.
    PixelFormat(int bytes) {
        this.bytes = bytes;
    }

    /// Returns storage per pixel.
    public int bytesPerPixel() {
        return bytes;
    }

    /// Returns the unpadded row size.
    public long minStrideBytes(int width) {
        if (width < 0) {
            throw new IllegalArgumentException("Negative width");
        }
        return (long) width * bytes;
    }
}
