package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Storage format of a texel.
@NotNullByDefault
public enum GpuTextureFormat {
    /// Rgba8 unorm.
    RGBA8_UNORM,
    /// Bgra8 unorm.
    BGRA8_UNORM,
    /// R8 unorm.
    R8_UNORM,
    /// Rgba16 float.
    RGBA16_FLOAT,
    /// 32-bit IEEE floating-point depth buffer.
    DEPTH32_FLOAT,
    /// Packed 10-bit RGB with 2-bit alpha unsigned normalized format.
    RGB10A2_UNORM;

    /// Uncompressed bytes per texel.
    public int bytesPerPixel() {
        return switch (this) {
            case R8_UNORM -> 1;
            case RGBA8_UNORM, BGRA8_UNORM, DEPTH32_FLOAT, RGB10A2_UNORM -> 4;
            case RGBA16_FLOAT -> 8;
        };
    }
}
