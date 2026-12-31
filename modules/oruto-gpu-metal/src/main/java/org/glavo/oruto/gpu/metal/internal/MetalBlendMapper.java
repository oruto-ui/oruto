package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;

/// Premultiplied Porter-Duff and destination-dependent shader operations.
@NotNullByDefault
public final class MetalBlendMapper {
    /// Static mapping only.
    private MetalBlendMapper() {}

    /// Metal blend factors for additive RGB and alpha channels.
    @NotNullByDefault
    public record Factors(int srcRGB, int dstRGB, int srcAlpha, int dstAlpha) {}

    /// Selects the shader operation before lowering the fixed-function state.
    public static int advanced(GPUPipelineKind kind, GPUBlendState mode) {
        return org.glavo.oruto.spi.gpu.GPUCommandValidation.resolveAdvancedBlend(kind, mode);
    }

    /// Clearing an isolated layer or mesh attenuates the destination by coverage.
    public static GPUBlendState effective(GPUPipelineKind kind, GPUBlendState mode) {
        return org.glavo.oruto.spi.gpu.GPUCommandValidation.effectiveBlend(kind, mode);
    }

    /// Shader-composited colors replace the destination; LCD uses dual-source blending factors.
    public static Factors factors(GPUBlendState mode) {
        int zero = 0, one = 1, invColor = 3, sa = 4, invSa = 5, da = 8, invDa = 9;
        int src = one, dst = invSa;
        switch (mode) {
            case SRC, MULTIPLY, OVERLAY, DARKEN, LIGHTEN -> dst = zero;
            case CLEAR -> { src = zero; dst = zero; }
            case DST_OVER -> { src = invDa; dst = one; }
            case SRC_IN -> { src = da; dst = zero; }
            case DST_IN -> { src = zero; dst = sa; }
            case SRC_OUT -> { src = invDa; dst = zero; }
            case DST_OUT -> src = zero;
            case SRC_ATOP -> src = da;
            case PLUS -> dst = one;
            case SCREEN -> dst = invColor;
            case DUAL_SOURCE_LCD -> dst = 16;
            case SRC_OVER_PREMULTIPLIED -> { }
        }
        return new Factors(src, dst, src, dst == invColor ? invSa : dst == 16 ? 18 : dst);
    }
}
