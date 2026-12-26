package org.glavo.oruto.gpu.metal.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;

/// Single-plane IOSurface pixel layout.
@NotNullByDefault
public record MetalIoSurfaceSpec(int pixelFormatFourCC, long metalExportPixelFormat, int bytesPerElement, int bytesPerRow) {
    /// Computes a checked, sixteen-byte-aligned stride.
    public static MetalIoSurfaceSpec of(int width, GpuTextureFormat format) {
        if (width <= 0) throw new IllegalArgumentException("Invalid width");
        int bpp = format == GpuTextureFormat.RGBA16_FLOAT ? 8 : 4;
        int row = Math.toIntExact((width * (long) bpp + 15) & ~15L);
        return switch (format) {
            case BGRA8_UNORM -> new MetalIoSurfaceSpec(0x42475241, 80, bpp, row);
            case RGBA8_UNORM -> new MetalIoSurfaceSpec(0x52474241, 70, bpp, row);
            case RGBA16_FLOAT -> new MetalIoSurfaceSpec(0x52476841, 115, bpp, row);
            default -> throw new UnsupportedOperationException(format.name());
        };
    }
}
