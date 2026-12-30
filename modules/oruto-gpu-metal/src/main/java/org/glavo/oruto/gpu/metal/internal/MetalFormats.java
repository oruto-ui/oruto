package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.jetbrains.annotations.NotNullByDefault;

/// Maps attachment colors to sRGB while leaving atlas samples linear.
@NotNullByDefault
public final class MetalFormats {
    /// Static format conversion only.
    private MetalFormats() {}

    /// Returns the MTLPixelFormat for a texture or pipeline attachment.
    public static int pixelFormat(GPUTextureFormat format, int usageMask) {
        boolean target = (usageMask & GPUTextureUsage.RENDER_TARGET.mask()) != 0;
        return switch (format) {
            case RGBA8_UNORM -> target ? 71 : 70;
            case BGRA8_UNORM -> target ? 81 : 80;
            case R8_UNORM -> 10;
            case RGBA16_FLOAT -> 115;
            case RGB10A2_UNORM -> 90; // MTLPixelFormatRGB10A2Unorm
            case DEPTH32_FLOAT -> 252; // MTLPixelFormatDepth32Float
        };
    }
}
