package org.glavo.oruto.render.cpu.internal.kernel;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Service provider interface for hot planar tile blending, blur pyramid, and sRGB8 packing kernels.
///
/// Implementations must be stateless, thread-safe, zero-reflection, and match the scalar reference
/// within {@code <= 1 LSB} in 8-bit encoded output ({@code <= 1e-4f} in linear float).
@NotNullByDefault
public interface TileKernelProvider {
    /// Short provider identifier (for example {@code "scalar"} or {@code "vector-simd"}).
    String name();

    /// Selection priority; higher values win when multiple providers are discovered.
    int priority();

    /// Composites a constant premultiplied color {@code (r, g, b, alpha)} over four contiguous
    /// {@code 1024}-float R/G/B/A planes representing a {@code 32x32} tile.
    void tintPlanarTile(float[] dstPlanar4096, float r, float g, float b, float alpha);

    /// Composites a constant premultiplied color {@code (r, g, b, a)} modulated by per-pixel
    /// {@code coverage1024} over four contiguous {@code 1024}-float R/G/B/A planes.
    void overPlanarAlpha(float[] dstPlanar4096, float[] coverage1024, float r, float g, float b, float a);

    /// Downsamples interleaved premultiplied RGBA floats by {@code 2x} using a clamped box filter.
    /// Destination size must be at least {@code ((srcW + 1) / 2) * ((srcH + 1) / 2) * 4} floats.
    void downsample2xRGBA(float[] src, int srcW, int srcH, float[] dst);

    /// Applies one horizontal symmetric separable convolution row over interleaved RGBA floats
    /// with clamped horizontal edges. {@code weights} has length at least {@code 2 * radius + 1}.
    void separableBlurRowRGBA(float[] src, int width, int rowOffset, int radius, float[] weights,
                              float[] dst, int dstOffset);

    /// Accumulates a contiguous weighted row {@code dst[dstOffset + i] += src[srcOffset + i] * weight}.
    void separableBlurRowAccumRGBA(float[] src, int srcOffset, int floatCount, float weight,
                                   float[] dst, int dstOffset);

    /// Packs a {@code 32x32} linear premultiplied planar RGBA tile ({@code 4096} floats) into
    /// premultiplied sRGB8 RGBA or BGRA bytes inside {@code dstPixels}.
    void packLinearTileToSRGB8(float[] planar4096, MemorySegment dstPixels, int dstOffset,
                               int strideBytes, boolean bgra);
}
