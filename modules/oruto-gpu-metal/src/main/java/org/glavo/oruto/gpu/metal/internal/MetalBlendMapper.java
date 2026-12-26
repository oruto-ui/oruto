package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.GpuBlendState;
import org.glavo.oruto.spi.gpu.GpuPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;

/// Premultiplied Porter-Duff and destination-dependent shader operations.
@NotNullByDefault
public final class MetalBlendMapper {
    /// Static mapping only.
    private MetalBlendMapper() {}

    /// Metal blend factors for additive RGB and alpha channels.
    @NotNullByDefault
    public record Factors(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {}

    /// Selects the shader operation before lowering the fixed-function state.
    public static int advanced(GpuPipelineKind kind, GpuBlendState mode) {
        int code = switch (mode) {
            case MULTIPLY -> 1;
            case OVERLAY -> 2;
            case DARKEN -> 3;
            case LIGHTEN -> 4;
            case CLEAR -> (kind == GpuPipelineKind.LAYER_COMPOSITE || kind == GpuPipelineKind.TRIANGLE_MESH) ? -1 : 0;
            default -> 0;
        };
        if (code > 0 && kind != GpuPipelineKind.LAYER_COMPOSITE && kind != GpuPipelineKind.TRIANGLE_MESH) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        return code;
    }

    /// Clearing an isolated layer or mesh attenuates the destination by coverage.
    public static GpuBlendState effective(GpuPipelineKind kind, GpuBlendState mode) {
        return mode == GpuBlendState.CLEAR
                && (kind == GpuPipelineKind.LAYER_COMPOSITE || kind == GpuPipelineKind.TRIANGLE_MESH)
                ? GpuBlendState.DST_OUT : mode;
    }

    /// Shader-composited colors replace the destination; LCD uses dual-source blending factors.
    public static Factors factors(GpuBlendState mode) {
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
