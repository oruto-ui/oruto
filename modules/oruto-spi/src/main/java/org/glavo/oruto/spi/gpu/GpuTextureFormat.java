package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Storage format of a texel.
@SuppressWarnings("exports")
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
    DEPTH32_FLOAT;

    /// Uncompressed bytes per texel.
    public int bytesPerPixel() {
        return switch (this) {
            case R8_UNORM -> 1;
            case RGBA8_UNORM, BGRA8_UNORM, DEPTH32_FLOAT -> 4;
            case RGBA16_FLOAT -> 8;
        };
    }
}
