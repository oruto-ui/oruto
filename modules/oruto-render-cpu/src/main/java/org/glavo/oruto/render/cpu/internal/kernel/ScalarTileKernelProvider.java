package org.glavo.oruto.render.cpu.internal.kernel;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Portable scalar reference implementation of {@link TileKernelProvider}.
@NotNullByDefault
public final class ScalarTileKernelProvider implements TileKernelProvider {
    /// Shared singleton instance.
    public static final ScalarTileKernelProvider INSTANCE = new ScalarTileKernelProvider();

    /// Creates a scalar provider instance.
    public ScalarTileKernelProvider() {}

    @Override
    public String name() {
        return "scalar";
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public void tintPlanarTile(float[] dstPlanar4096, float r, float g, float b, float alpha) {
        float remaining = 1f - alpha;
        for (int p = 0; p < 1024; p++) {
            dstPlanar4096[p] = r + dstPlanar4096[p] * remaining;
            dstPlanar4096[p + 1024] = g + dstPlanar4096[p + 1024] * remaining;
            dstPlanar4096[p + 2048] = b + dstPlanar4096[p + 2048] * remaining;
            dstPlanar4096[p + 3072] = 1f - (1f - dstPlanar4096[p + 3072]) * remaining;
        }
    }

    @Override
    public void overPlanarAlpha(float[] dstPlanar4096, float[] coverage1024, float r, float g, float b, float a) {
        for (int p = 0; p < 1024; p++) {
            float cov = coverage1024[p];
            if (cov == 0f) continue;
            float remaining = 1f - a * cov;
            dstPlanar4096[p] = r * cov + dstPlanar4096[p] * remaining;
            dstPlanar4096[p + 1024] = g * cov + dstPlanar4096[p + 1024] * remaining;
            dstPlanar4096[p + 2048] = b * cov + dstPlanar4096[p + 2048] * remaining;
            dstPlanar4096[p + 3072] = 1f - (1f - dstPlanar4096[p + 3072]) * remaining;
        }
    }

    @Override
    public void downsample2xRGBA(float[] src, int srcW, int srcH, float[] dst) {
        int dstW = (srcW + 1) >>> 1;
        int dstH = (srcH + 1) >>> 1;
        int srcStride = srcW * 4;
        for (int dy = 0; dy < dstH; dy++) {
            int sy0 = dy << 1;
            int sy1 = Math.min(sy0 + 1, srcH - 1);
            int row0 = sy0 * srcStride;
            int row1 = sy1 * srcStride;
            int outRow = dy * dstW * 4;
            int fullPairs = srcW >>> 1;
            for (int dx = 0; dx < fullPairs; dx++) {
                int sx0 = dx << 3;
                int p00 = row0 + sx0;
                int p01 = p00 + 4;
                int p10 = row1 + sx0;
                int p11 = p10 + 4;
                int o = outRow + (dx << 2);
                dst[o] = (src[p00] + src[p01] + src[p10] + src[p11]) * 0.25f;
                dst[o + 1] = (src[p00 + 1] + src[p01 + 1] + src[p10 + 1] + src[p11 + 1]) * 0.25f;
                dst[o + 2] = (src[p00 + 2] + src[p01 + 2] + src[p10 + 2] + src[p11 + 2]) * 0.25f;
                dst[o + 3] = (src[p00 + 3] + src[p01 + 3] + src[p10 + 3] + src[p11 + 3]) * 0.25f;
            }
            if ((srcW & 1) != 0) {
                int sx = (srcW - 1) << 2;
                int p0 = row0 + sx;
                int p1 = row1 + sx;
                int o = outRow + (fullPairs << 2);
                dst[o] = (src[p0] + src[p1]) * 0.5f;
                dst[o + 1] = (src[p0 + 1] + src[p1 + 1]) * 0.5f;
                dst[o + 2] = (src[p0 + 2] + src[p1 + 2]) * 0.5f;
                dst[o + 3] = (src[p0 + 3] + src[p1 + 3]) * 0.5f;
            }
        }
    }

    @Override
    public void separableBlurRowRGBA(float[] src, int width, int rowOffset, int radius, float[] weights,
                                     float[] dst, int dstOffset) {
        int maxX = width - 1;
        for (int x = 0; x < width; x++) {
            float r = 0f, g = 0f, b = 0f, a = 0f;
            int lo = x - radius;
            int hi = x + radius;
            if (lo >= 0 && hi <= maxX) {
                for (int k = -radius; k <= radius; k++) {
                    float w = weights[k + radius];
                    int p = rowOffset + ((x + k) << 2);
                    r += src[p] * w;
                    g += src[p + 1] * w;
                    b += src[p + 2] * w;
                    a += src[p + 3] * w;
                }
            } else {
                for (int k = -radius; k <= radius; k++) {
                    float w = weights[k + radius];
                    int sx = Math.clamp(x + k, 0, maxX);
                    int p = rowOffset + (sx << 2);
                    r += src[p] * w;
                    g += src[p + 1] * w;
                    b += src[p + 2] * w;
                    a += src[p + 3] * w;
                }
            }
            int o = dstOffset + (x << 2);
            dst[o] = r;
            dst[o + 1] = g;
            dst[o + 2] = b;
            dst[o + 3] = a;
        }
    }

    @Override
    public void separableBlurRowAccumRGBA(float[] src, int srcOffset, int floatCount, float weight,
                                          float[] dst, int dstOffset) {
        for (int i = 0; i < floatCount; i++) {
            dst[dstOffset + i] += src[srcOffset + i] * weight;
        }
    }

    @Override
    public void packLinearTileToSRGB8(float[] planar4096, MemorySegment dstPixels, int dstOffset,
                                      int strideBytes, boolean bgra) {
        int first = bgra ? 2048 : 0;
        int last = bgra ? 0 : 2048;
        for (int y = 0; y < 32; y++) {
            int rowBase = y << 5;
            long outOffset = dstOffset + (long) y * strideBytes;
            for (int x = 0; x < 32; x++) {
                int p = rowBase + x;
                float alpha = Math.clamp(planar4096[p + 3072], 0f, 1f);
                byte c0 = encodePremul(planar4096[p + first], alpha);
                byte c1 = encodePremul(planar4096[p + 1024], alpha);
                byte c2 = encodePremul(planar4096[p + last], alpha);
                byte c3 = (byte) Math.round(alpha * 255f);
                long o = outOffset + ((long) x << 2);
                dstPixels.set(ValueLayout.JAVA_BYTE, o, c0);
                dstPixels.set(ValueLayout.JAVA_BYTE, o + 1, c1);
                dstPixels.set(ValueLayout.JAVA_BYTE, o + 2, c2);
                dstPixels.set(ValueLayout.JAVA_BYTE, o + 3, c3);
            }
        }
    }

    /// Encodes one premultiplied linear channel to sRGB8, preserving additive excess.
    private static byte encodePremul(float premul, float alpha) {
        if (alpha == 1f || alpha == 0f) return (byte) Color.linearToSRGB8(premul);
        if (premul <= alpha) return (byte) Color.linearToPremultipliedSRGB8(premul / alpha, alpha);
        return (byte) Math.round(Math.min(1f, alpha + Color.linearToSRGB(premul - alpha)) * 255f);
    }
}
