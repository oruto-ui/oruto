package org.glavo.oruto.render.cpu.simd;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;
import org.glavo.oruto.render.cpu.internal.kernel.TileKernelProvider;
import org.jetbrains.annotations.NotNullByDefault;

/// Java Vector API implementation of {@link TileKernelProvider} using {@code jdk.incubator.vector}.
/// Uses {@link FloatVector#SPECIES_PREFERRED} for contiguous planar loops and {@link FloatVector#SPECIES_128}
/// for interleaved 4-float RGBA pixels, with zero heap allocation per call.
@NotNullByDefault
public final class VectorSIMDTileKernelProvider implements TileKernelProvider {
    /// Preferred SIMD species tuned by the JVM to AVX-512, AVX2, SSE, or ARM NEON.
    private static final VectorSpecies<Float> SPECIES = FloatVector.SPECIES_PREFERRED;
    /// Four-lane SIMD species matching one interleaved RGBA pixel.
    private static final VectorSpecies<Float> SPECIES_128 = FloatVector.SPECIES_128;
    /// Number of float lanes in {@link #SPECIES}.
    private static final int LANES = SPECIES.length();
    /// Unaligned little-endian 32-bit pixel layout for packed RGBA8/BGRA8 writes.
    private static final ValueLayout.OfInt PIXEL_LE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Broadcast unit vector used in compositing and clamping.
    private static final FloatVector ONE = FloatVector.broadcast(SPECIES, 1f);
    /// Broadcast zero vector used in clamping.
    private static final FloatVector ZERO = FloatVector.zero(SPECIES);
    /// Broadcast 255 multiplier for 8-bit sRGB quantization.
    private static final FloatVector SCALE_255 = FloatVector.broadcast(SPECIES, 255f);
    /// Broadcast 0.5 bias for round-to-nearest integer conversion.
    private static final FloatVector HALF = FloatVector.broadcast(SPECIES, 0.5f);
    /// IEC 61966-2-1 linear-to-sRGB toe threshold.
    private static final FloatVector SRGB_TOE = FloatVector.broadcast(SPECIES, 0.0031308f);
    /// IEC 61966-2-1 linear segment slope.
    private static final FloatVector SRGB_SLOPE = FloatVector.broadcast(SPECIES, 12.92f);
    /// IEC 61966-2-1 power segment scale.
    private static final FloatVector SRGB_SCALE = FloatVector.broadcast(SPECIES, 1.055f);
    /// IEC 61966-2-1 power segment offset.
    private static final FloatVector SRGB_BIAS = FloatVector.broadcast(SPECIES, -0.055f);
    /// Inverse sRGB gamma exponent ({@code 1 / 2.4}).
    private static final FloatVector INV_GAMMA = FloatVector.broadcast(SPECIES, 1f / 2.4f);
    /// Broadcast {@code 0.25f} multiplier for 2x2 box downsampling.
    private static final FloatVector QUARTER_128 = FloatVector.broadcast(SPECIES_128, 0.25f);
    /// Broadcast {@code 0.5f} multiplier for odd-width edge downsampling.
    private static final FloatVector HALF_128 = FloatVector.broadcast(SPECIES_128, 0.5f);
    /// Broadcast zero vector for 4-lane RGBA accumulation.
    private static final FloatVector ZERO_128 = FloatVector.zero(SPECIES_128);
    /// Loop bound matching {@code 1024}-float planar tile size.
    private static final int TILE_LOOP_BOUND = SPECIES.loopBound(1024);

    /// Creates a Vector API SIMD kernel provider instance.
    public VectorSIMDTileKernelProvider() {}

    @Override
    public String name() {
        return "vector-simd";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public void tintPlanarTile(float[] dstPlanar4096, float r, float g, float b, float alpha) {
        float remaining = 1f - alpha;
        var vr = FloatVector.broadcast(SPECIES, r);
        var vg = FloatVector.broadcast(SPECIES, g);
        var vb = FloatVector.broadcast(SPECIES, b);
        var vrem = FloatVector.broadcast(SPECIES, remaining);
        int p = 0;
        for (; p < TILE_LOOP_BOUND; p += LANES) {
            FloatVector.fromArray(SPECIES, dstPlanar4096, p).fma(vrem, vr).intoArray(dstPlanar4096, p);
            FloatVector.fromArray(SPECIES, dstPlanar4096, p + 1024).fma(vrem, vg).intoArray(dstPlanar4096, p + 1024);
            FloatVector.fromArray(SPECIES, dstPlanar4096, p + 2048).fma(vrem, vb).intoArray(dstPlanar4096, p + 2048);
            var da = FloatVector.fromArray(SPECIES, dstPlanar4096, p + 3072);
            ONE.sub(ONE.sub(da).mul(vrem)).intoArray(dstPlanar4096, p + 3072);
        }
        for (; p < 1024; p++) {
            dstPlanar4096[p] = r + dstPlanar4096[p] * remaining;
            dstPlanar4096[p + 1024] = g + dstPlanar4096[p + 1024] * remaining;
            dstPlanar4096[p + 2048] = b + dstPlanar4096[p + 2048] * remaining;
            dstPlanar4096[p + 3072] = 1f - (1f - dstPlanar4096[p + 3072]) * remaining;
        }
    }

    @Override
    public void overPlanarAlpha(float[] dstPlanar4096, float[] coverage1024, float r, float g, float b, float a) {
        var vr = FloatVector.broadcast(SPECIES, r);
        var vg = FloatVector.broadcast(SPECIES, g);
        var vb = FloatVector.broadcast(SPECIES, b);
        var va = FloatVector.broadcast(SPECIES, a);
        int p = 0;
        for (; p < TILE_LOOP_BOUND; p += LANES) {
            var cov = FloatVector.fromArray(SPECIES, coverage1024, p);
            var rem = ONE.sub(va.mul(cov));
            var dr = FloatVector.fromArray(SPECIES, dstPlanar4096, p);
            var dg = FloatVector.fromArray(SPECIES, dstPlanar4096, p + 1024);
            var db = FloatVector.fromArray(SPECIES, dstPlanar4096, p + 2048);
            var da = FloatVector.fromArray(SPECIES, dstPlanar4096, p + 3072);
            vr.fma(cov, dr.mul(rem)).intoArray(dstPlanar4096, p);
            vg.fma(cov, dg.mul(rem)).intoArray(dstPlanar4096, p + 1024);
            vb.fma(cov, db.mul(rem)).intoArray(dstPlanar4096, p + 2048);
            ONE.sub(ONE.sub(da).mul(rem)).intoArray(dstPlanar4096, p + 3072);
        }
        for (; p < 1024; p++) {
            float cov = coverage1024[p];
            if (cov == 0f) continue;
            float rem = 1f - a * cov;
            dstPlanar4096[p] = r * cov + dstPlanar4096[p] * rem;
            dstPlanar4096[p + 1024] = g * cov + dstPlanar4096[p + 1024] * rem;
            dstPlanar4096[p + 2048] = b * cov + dstPlanar4096[p + 2048] * rem;
            dstPlanar4096[p + 3072] = 1f - (1f - dstPlanar4096[p + 3072]) * rem;
        }
    }

    @Override
    public void downsample2xRGBA(float[] src, int srcW, int srcH, float[] dst) {
        int dstW = (srcW + 1) >>> 1;
        int dstH = (srcH + 1) >>> 1;
        int srcStride = srcW * 4;
        int fullPairs = srcW >>> 1;
        boolean oddW = (srcW & 1) != 0;
        for (int dy = 0; dy < dstH; dy++) {
            int sy0 = dy << 1;
            int sy1 = Math.min(sy0 + 1, srcH - 1);
            int row0 = sy0 * srcStride;
            int row1 = sy1 * srcStride;
            int outRow = dy * dstW * 4;
            for (int dx = 0; dx < fullPairs; dx++) {
                int sx = dx << 3;
                var v00 = FloatVector.fromArray(SPECIES_128, src, row0 + sx);
                var v01 = FloatVector.fromArray(SPECIES_128, src, row0 + sx + 4);
                var v10 = FloatVector.fromArray(SPECIES_128, src, row1 + sx);
                var v11 = FloatVector.fromArray(SPECIES_128, src, row1 + sx + 4);
                v00.add(v01).add(v10.add(v11)).mul(QUARTER_128).intoArray(dst, outRow + (dx << 2));
            }
            if (oddW) {
                int sx = (srcW - 1) << 2;
                var v0 = FloatVector.fromArray(SPECIES_128, src, row0 + sx);
                var v1 = FloatVector.fromArray(SPECIES_128, src, row1 + sx);
                v0.add(v1).mul(HALF_128).intoArray(dst, outRow + (fullPairs << 2));
            }
        }
    }

    @Override
    public void separableBlurRowRGBA(float[] src, int width, int rowOffset, int radius, float[] weights,
                                     float[] dst, int dstOffset) {
        int maxX = width - 1;
        for (int x = 0; x < width; x++) {
            var acc = ZERO_128;
            int lo = x - radius;
            int hi = x + radius;
            if (lo >= 0 && hi <= maxX) {
                for (int k = -radius; k <= radius; k++) {
                    var w = FloatVector.broadcast(SPECIES_128, weights[k + radius]);
                    var sample = FloatVector.fromArray(SPECIES_128, src, rowOffset + ((x + k) << 2));
                    acc = sample.fma(w, acc);
                }
            } else {
                for (int k = -radius; k <= radius; k++) {
                    var w = FloatVector.broadcast(SPECIES_128, weights[k + radius]);
                    int sx = Math.clamp(x + k, 0, maxX);
                    var sample = FloatVector.fromArray(SPECIES_128, src, rowOffset + (sx << 2));
                    acc = sample.fma(w, acc);
                }
            }
            acc.intoArray(dst, dstOffset + (x << 2));
        }
    }

    @Override
    public void separableBlurRowAccumRGBA(float[] src, int srcOffset, int floatCount, float weight,
                                          float[] dst, int dstOffset) {
        var vw = FloatVector.broadcast(SPECIES, weight);
        int limit = SPECIES.loopBound(floatCount);
        int i = 0;
        for (; i < limit; i += LANES) {
            var s = FloatVector.fromArray(SPECIES, src, srcOffset + i);
            var d = FloatVector.fromArray(SPECIES, dst, dstOffset + i);
            s.fma(vw, d).intoArray(dst, dstOffset + i);
        }
        for (; i < floatCount; i++) {
            dst[dstOffset + i] += src[srcOffset + i] * weight;
        }
    }

    @Override
    public void packLinearTileToSRGB8(float[] planar4096, MemorySegment dstPixels, int dstOffset,
                                      int strideBytes, boolean bgra) {
        int first = bgra ? 2048 : 0;
        int last = bgra ? 0 : 2048;
        int laneLimit = SPECIES.loopBound(32);
        for (int y = 0; y < 32; y++) {
            int rowBase = y << 5;
            long outRow = dstOffset + (long) y * strideBytes;
            int x = 0;
            for (; x < laneLimit; x += LANES) {
                int p = rowBase + x;
                var alpha = FloatVector.fromArray(SPECIES, planar4096, p + 3072).max(ZERO).min(ONE);
                var c0 = encodePremulVector(FloatVector.fromArray(SPECIES, planar4096, p + first), alpha);
                var c1 = encodePremulVector(FloatVector.fromArray(SPECIES, planar4096, p + 1024), alpha);
                var c2 = encodePremulVector(FloatVector.fromArray(SPECIES, planar4096, p + last), alpha);
                var c3 = alpha.mul(SCALE_255).add(HALF).min(SCALE_255).max(ZERO);
                for (int lane = 0; lane < LANES; lane++) {
                    int b0 = Math.clamp((int) c0.lane(lane), 0, 255);
                    int b1 = Math.clamp((int) c1.lane(lane), 0, 255);
                    int b2 = Math.clamp((int) c2.lane(lane), 0, 255);
                    int b3 = Math.clamp((int) c3.lane(lane), 0, 255);
                    dstPixels.set(PIXEL_LE, outRow + ((long) (x + lane) << 2),
                            b0 | (b1 << 8) | (b2 << 16) | (b3 << 24));
                }
            }
            for (; x < 32; x++) {
                int p = rowBase + x;
                float alpha = Math.clamp(planar4096[p + 3072], 0f, 1f);
                int b0 = encodePremulScalar(planar4096[p + first], alpha);
                int b1 = encodePremulScalar(planar4096[p + 1024], alpha);
                int b2 = encodePremulScalar(planar4096[p + last], alpha);
                int b3 = Math.round(alpha * 255f);
                dstPixels.set(PIXEL_LE, outRow + ((long) x << 2),
                        b0 | (b1 << 8) | (b2 << 16) | (b3 << 24));
            }
        }
    }

    /// Vectorized IEC 61966-2-1 linear-to-sRGB8 encoding for premultiplied channels including additive excess.
    private static FloatVector encodePremulVector(FloatVector premul, FloatVector alpha) {
        VectorMask<Float> zeroA = alpha.compare(VectorOperators.LE, ZERO);
        VectorMask<Float> unitA = alpha.compare(VectorOperators.GE, ONE);
        VectorMask<Float> excess = premul.compare(VectorOperators.GT, alpha).andNot(unitA).andNot(zeroA);

        // Standard path: premul <= alpha with 0 < alpha < 1.
        var safeAlpha = alpha.blend(ONE, zeroA);
        var straight = premul.div(safeAlpha).max(ZERO).min(ONE);
        var direct = premul.max(ZERO).min(ONE);
        var value = straight.blend(direct, unitA.or(zeroA));
        var encoded = linearToSRGBVector(value);
        var normal = encoded.mul(alpha).blend(encoded, unitA).blend(linearToSRGBVector(direct), zeroA);

        // Additive excess path: alpha + linearToSRGB(premul - alpha).
        var excessVal = premul.sub(alpha).max(ZERO);
        var excessOut = alpha.add(linearToSRGBVector(excessVal)).min(ONE);
        var result = normal.blend(excessOut, excess).max(ZERO).min(ONE);
        return result.mul(SCALE_255).add(HALF);
    }

    /// Vectorized IEC 61966-2-1 linear-to-sRGB transfer for non-negative linear inputs.
    private static FloatVector linearToSRGBVector(FloatVector linear) {
        var clamped = linear.max(ZERO);
        var low = clamped.mul(SRGB_SLOPE);
        var high = clamped.lanewise(VectorOperators.POW, INV_GAMMA).fma(SRGB_SCALE, SRGB_BIAS);
        return high.blend(low, clamped.compare(VectorOperators.LE, SRGB_TOE));
    }

    /// Scalar fallback for tail pixels inside {@link #packLinearTileToSRGB8}.
    private static int encodePremulScalar(float premul, float alpha) {
        float out;
        if (alpha == 1f || alpha == 0f) {
            out = linearToSRGBScalar(Math.clamp(premul, 0f, 1f));
        } else if (premul <= alpha) {
            out = linearToSRGBScalar(Math.clamp(premul / alpha, 0f, 1f)) * alpha;
        } else {
            out = Math.min(1f, alpha + linearToSRGBScalar(Math.max(0f, premul - alpha)));
        }
        return Math.clamp(Math.round(out * 255f), 0, 255);
    }

    /// Scalar IEC 61966-2-1 linear-to-sRGB transfer for non-negative linear inputs.
    private static float linearToSRGBScalar(float linear) {
        if (linear <= 0f) return 0f;
        if (linear <= 0.0031308f) return linear * 12.92f;
        return 1.055f * (float) Math.pow(linear, 1.0 / 2.4) - 0.055f;
    }
}
