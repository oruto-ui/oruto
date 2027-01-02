package org.glavo.oruto.render.cpu.internal.tile;

import java.util.Arrays;
import org.glavo.oruto.render.cpu.internal.kernel.TileKernels;
import org.glavo.oruto.scene.BlendMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Porter-Duff and separable blend functions on linear premultiplied channels.
@NotNullByDefault
final class Blender {
    /// Maximum blur radius in device pixels that stays on the exact full-resolution path.
    static final float FULL_RES_BLUR_MAX_RADIUS = 8f;
    /// Maximum supported downsampled pyramid depth ({@code 1 << 4 = 16x} linear reduction).
    private static final int MAX_PYRAMID_LEVELS = 4;
    /// Maximum compact Gaussian kernel radius on the coarse pyramid level.
    private static final int MAX_COARSE_KERNEL_RADIUS = 16;
    /// Variance coefficient matching {@link org.glavo.oruto.scene.OpticalGlassSpec} tent blur schedules.
    private static final double GLASS_VARIANCE_FACTOR = 0.1557;
    /// Precomputed natural log of 2 for pyramid depth selection.
    private static final double INV_LN2 = 1.0 / Math.log(2.0);

    /// Reusable per-worker scratch storage for multi-level downsampled blur passes.
    @NotNullByDefault
    static final class BlurWorkspace {
        /// First coarse pyramid ping-pong buffer.
        float[] levelA = new float[0];
        /// Second coarse pyramid ping-pong buffer.
        float[] levelB = new float[0];
        /// Optional crop buffer used when an input rectangle edge is not phase-aligned.
        float[] aligned = new float[0];
        /// Reusable normalized 1D Gaussian tap weights.
        final float[] weights = new float[MAX_COARSE_KERNEL_RADIUS * 2 + 1];
        /// Last radius used to populate {@link #weights}.
        private float cachedRadius = Float.NaN;
        /// Last blur family flag used to populate {@link #weights}.
        private boolean cachedGlass;
        /// Last computed kernel radius.
        private int cachedKernelRadius;

        /// Ensures {@code levelA} holds at least {@code length} floats.
        float[] ensureA(int length) {
            if (levelA.length < length) levelA = new float[length];
            return levelA;
        }

        /// Ensures {@code levelB} holds at least {@code length} floats.
        float[] ensureB(int length) {
            if (levelB.length < length) levelB = new float[length];
            return levelB;
        }

        /// Ensures {@code aligned} holds at least {@code length} floats.
        float[] ensureAligned(int length) {
            if (aligned.length < length) aligned = new float[length];
            return aligned;
        }

        /// Computes and caches normalized 1D Gaussian weights matching the remaining coarse variance.
        int prepareWeights(float radius, int scale, boolean glassTent) {
            if (radius == cachedRadius && glassTent == cachedGlass) return cachedKernelRadius;
            double sigma = coarseSigma(radius, scale, glassTent);
            int k = sigma < 0.25 ? 0 : Math.clamp((int) Math.ceil(2.5 * sigma), 1, MAX_COARSE_KERNEL_RADIUS);
            if (k > 0) {
                double inv2Sigma2 = 1.0 / (2.0 * sigma * sigma);
                double sum = 0.0;
                for (int i = -k; i <= k; i++) {
                    double w = Math.exp(-(i * i) * inv2Sigma2);
                    weights[i + k] = (float) w;
                    sum += w;
                }
                float invSum = (float) (1.0 / sum);
                for (int i = 0; i <= 2 * k; i++) {
                    weights[i] *= invSum;
                }
            }
            cachedRadius = radius;
            cachedGlass = glassTent;
            cachedKernelRadius = k;
            return k;
        }
    }

    /// Selects the pyramid depth for a blur radius in device pixels ({@code 0} keeps full resolution).
    static int pyramidLevels(float radius) {
        if (!(radius > FULL_RES_BLUR_MAX_RADIUS)) return 0;
        int levels = (int) Math.floor(Math.log(radius * 0.25) * INV_LN2);
        return Math.clamp(levels, 1, MAX_PYRAMID_LEVELS);
    }

    /// Returns the coarse-level Gaussian standard deviation after subtracting downsample/upsample variance.
    private static double coarseSigma(float radius, int scale, boolean glassTent) {
        double targetVar = glassTent
                ? GLASS_VARIANCE_FACTOR * radius * radius
                : (double) radius * radius + radius;
        double downUpVar = 2.0 * ((double) scale * scale - 1.0) / 12.0;
        double remVar = Math.max(0.0, (targetVar - downUpVar) / ((double) scale * scale));
        return Math.sqrt(remVar);
    }

    /// Returns the compact separable kernel radius on the coarse pyramid level.
    static int coarseKernelRadius(float radius, boolean glassTent) {
        int levels = pyramidLevels(radius);
        if (levels == 0) return (int) Math.ceil(radius);
        double sigma = coarseSigma(radius, 1 << levels, glassTent);
        return sigma < 0.25 ? 0 : Math.clamp((int) Math.ceil(2.5 * sigma), 1, MAX_COARSE_KERNEL_RADIUS);
    }

    /// Returns the conservative device-pixel halo required for bit-exact seam-free tiled pyramid blur.
    static int requiredBlurHalo(float radius, boolean glassTent) {
        int base = (int) Math.ceil(glassTent ? radius : 3.0 * radius);
        int levels = pyramidLevels(radius);
        if (levels == 0) return base;
        int scale = 1 << levels;
        int k = coarseKernelRadius(radius, glassTent);
        // Reserve the coarse filter radius plus two coarse cells for global phase alignment and bilinear upsampling.
        int needed = (k + 2) * scale;
        return Math.max(base, needed);
    }

    /// No instances.
    private Blender() {
    }

    /// Fast source-over draw with scalar mask coverage.
    static void over(float[] dst, int p, float[] src, int q, float coverage) {
        float remaining = 1 - src[q+3]*coverage;
        dst[p] = src[q]*coverage + dst[p]*remaining;
        dst[p+1] = src[q+1]*coverage + dst[p+1]*remaining;
        dst[p+2] = src[q+2]*coverage + dst[p+2]*remaining;
        dst[p+3] = 1 - (1-dst[p+3])*remaining;
    }

    /// Composites a constant tint over the four contiguous planes of a 32 by 32 tile.
    static void tint(float[] dst, float[] paint) {
        TileKernels.active().tintPlanarTile(dst, paint[0], paint[1], paint[2], paint[3]);
    }

    /// Composites a constant premultiplied color with per-pixel coverage over a 32 by 32 planar tile.
    static void overPlanarAlpha(float[] dst, float[] coverage, float[] paint) {
        TileKernels.active().overPlanarAlpha(dst, coverage, paint[0], paint[1], paint[2], paint[3]);
    }

    /// Applies the layer result through the outer clip exactly once.
    static void layer(float[] dst, float[] src, int p, float opacity, BlendMode mode, float mask) {
        layer(dst, p, src, p, opacity, mode, mask);
    }

    /// Composites a source pixel whose storage is independent of the destination.
    static void layer(float[] dst, int p, float[] src, int q, float opacity, BlendMode mode, float mask) {
        if (mask == 0) return;
        if (mode == BlendMode.SRC_OVER) {
            over(dst, p, src, q, opacity*mask);
            return;
        }
        float a = src[q+3]*opacity, b = dst[p+3];
        for (int i = p; i <= p+3; i++) {
            float s = src[q + i - p]*opacity, d = dst[i];
            float value = switch (mode) {
                case CLEAR -> d*(1-opacity);
                case SRC -> s;
                case DST_OVER -> d + s*(1-b);
                case SRC_IN -> s*b;
                case DST_IN -> d*a;
                case SRC_OUT -> s*(1-b);
                case DST_OUT -> d*(1-a);
                case SRC_ATOP -> s*b + d*(1-a);
                case PLUS -> Math.min(1, s+d);
                default -> {
                    if (i == p+3) yield a+b-a*b;
                    float overlap = switch (mode) {
                        case MULTIPLY -> s*d;
                        case SCREEN -> s*b+d*a-s*d;
                        case OVERLAY -> 2*d <= b ? 2*s*d : a*b - 2*(a-s)*(b-d);
                        case DARKEN -> Math.min(s*b, d*a);
                        case LIGHTEN -> Math.max(s*b, d*a);
                        default -> throw new AssertionError(mode);
                    };
                    yield s*(1-b) + d*(1-a) + overlap;
                }
            };
            dst[i] = d + mask*(value-d);
        }
    }

    /// Multi-level global phase-aligned downsampled Gaussian blur with zero steady-state allocations.
    /// Guarantees bit-exact agreement across adjacent {@code 32x32} tiles when the caller supplies
    /// at least {@link #requiredBlurHalo(float, boolean)} padding around the central output rectangle.
    static void blurDownsampled(BlurWorkspace ws, float[] src, float[] dst,
                                int x0, int y0, int width, int height,
                                int imgWidth, int imgHeight, float radius, boolean glassTent) {
        int levels = pyramidLevels(radius);
        int scale = 1 << levels;
        var kernels = TileKernels.active();

        float[] cur = src;
        int curX0 = x0, curY0 = y0;
        int curW = width, curH = height;
        int curImgW = imgWidth, curImgH = imgHeight;
        boolean useA = true;

        // Global phase-aligned 2x box pyramid downsample.
        for (int level = 0; level < levels; level++) {
            int nextImgW = (curImgW + 1) >>> 1;
            int nextImgH = (curImgH + 1) >>> 1;
            int curX1 = curX0 + curW;
            int curY1 = curY0 + curH;
            int nextX0 = curX0 == 0 ? 0 : (curX0 + 1) >>> 1;
            int nextY0 = curY0 == 0 ? 0 : (curY0 + 1) >>> 1;
            int nextX1 = curX1 == curImgW ? nextImgW : curX1 >>> 1;
            int nextY1 = curY1 == curImgH ? nextImgH : curY1 >>> 1;
            // Fallback for standalone tiny/unpadded buffers smaller than two aligned pixels.
            if (nextX1 <= nextX0) {
                nextX0 = Math.min(curX0 >>> 1, nextImgW - 1);
                nextX1 = Math.min(nextX0 + 1, nextImgW);
            }
            if (nextY1 <= nextY0) {
                nextY0 = Math.min(curY0 >>> 1, nextImgH - 1);
                nextY1 = Math.min(nextY0 + 1, nextImgH);
            }
            int nextW = nextX1 - nextX0;
            int nextH = nextY1 - nextY0;
            int srcAlignedX0 = Math.clamp((nextX0 << 1) - curX0, 0, curW - 1);
            int srcAlignedY0 = Math.clamp((nextY0 << 1) - curY0, 0, curH - 1);
            int srcAlignedW = Math.clamp(Math.min(curImgW, nextX1 << 1) - (curX0 + srcAlignedX0), 1, curW - srcAlignedX0);
            int srcAlignedH = Math.clamp(Math.min(curImgH, nextY1 << 1) - (curY0 + srcAlignedY0), 1, curH - srcAlignedY0);

            float[] downInput;
            if (srcAlignedX0 == 0 && srcAlignedY0 == 0 && srcAlignedW == curW && srcAlignedH == curH) {
                downInput = cur;
            } else {
                int needed = srcAlignedW * srcAlignedH * 4;
                downInput = ws.ensureAligned(needed);
                int srcStride = curW * 4;
                int dstStride = srcAlignedW * 4;
                for (int row = 0; row < srcAlignedH; row++) {
                    System.arraycopy(cur, (srcAlignedY0 + row) * srcStride + srcAlignedX0 * 4,
                            downInput, row * dstStride, dstStride);
                }
            }
            int nextLen = nextW * nextH * 4;
            float[] nextBuf = useA ? ws.ensureA(nextLen) : ws.ensureB(nextLen);
            kernels.downsample2xRGBA(downInput, srcAlignedW, srcAlignedH, nextBuf);
            cur = nextBuf;
            curX0 = nextX0;
            curY0 = nextY0;
            curW = nextW;
            curH = nextH;
            curImgW = nextImgW;
            curImgH = nextImgH;
            useA = !useA;
        }

        // Compact normalized separable Gaussian pass on the coarse grid.
        int k = ws.prepareWeights(radius, scale, glassTent);
        int coarseLen = curW * curH * 4;
        if (k > 0) {
            float[] weights = ws.weights;
            float[] horiz = useA ? ws.ensureA(coarseLen) : ws.ensureB(coarseLen);
            useA = !useA;
            int stride = curW * 4;
            for (int y = 0; y < curH; y++) {
                int rowOff = y * stride;
                kernels.separableBlurRowRGBA(cur, curW, rowOff, k, weights, horiz, rowOff);
            }
            float[] vert = useA ? ws.ensureA(coarseLen) : ws.ensureB(coarseLen);
            Arrays.fill(vert, 0, coarseLen, 0f);
            int maxY = curH - 1;
            for (int y = 0; y < curH; y++) {
                int dstOff = y * stride;
                for (int d = -k; d <= k; d++) {
                    float w = weights[d + k];
                    int sy = Math.clamp(y + d, 0, maxY);
                    kernels.separableBlurRowAccumRGBA(horiz, sy * stride, stride, w, vert, dstOff);
                }
            }
            cur = vert;
        }

        // Bilinear upsample back to full-resolution device coordinates using global cell centers.
        float invScale = 1f / scale;
        int curStride = curW * 4;
        int dstStride = width * 4;
        float maxCellX = curImgW - 1f;
        float maxCellY = curImgH - 1f;
        int localMaxX = curW - 1;
        int localMaxY = curH - 1;
        for (int ly = 0; ly < height; ly++) {
            float v = Math.clamp((y0 + ly + 0.5f) * invScale - 0.5f, 0f, maxCellY) - curY0;
            v = Math.clamp(v, 0f, localMaxY);
            int iy0 = (int) v;
            int iy1 = iy0 == localMaxY ? iy0 : iy0 + 1;
            float fy = v - iy0;
            float oneMinusFy = 1f - fy;
            int row0 = iy0 * curStride;
            int row1 = iy1 * curStride;
            int outRow = ly * dstStride;
            for (int lx = 0; lx < width; lx++) {
                float u = Math.clamp((x0 + lx + 0.5f) * invScale - 0.5f, 0f, maxCellX) - curX0;
                u = Math.clamp(u, 0f, localMaxX);
                int ix0 = (int) u;
                int ix1 = ix0 == localMaxX ? ix0 : ix0 + 1;
                float fx = u - ix0;
                float oneMinusFx = 1f - fx;
                float w00 = oneMinusFx * oneMinusFy;
                float w10 = fx * oneMinusFy;
                float w01 = oneMinusFx * fy;
                float w11 = fx * fy;
                int p00 = row0 + (ix0 << 2);
                int p10 = row0 + (ix1 << 2);
                int p01 = row1 + (ix0 << 2);
                int p11 = row1 + (ix1 << 2);
                int o = outRow + (lx << 2);
                dst[o] = cur[p00] * w00 + cur[p10] * w10 + cur[p01] * w01 + cur[p11] * w11;
                dst[o + 1] = cur[p00 + 1] * w00 + cur[p10 + 1] * w10 + cur[p01 + 1] * w01 + cur[p11 + 1] * w11;
                dst[o + 2] = cur[p00 + 2] * w00 + cur[p10 + 2] * w10 + cur[p01 + 2] * w01 + cur[p11 + 2] * w11;
                dst[o + 3] = cur[p00 + 3] * w00 + cur[p10 + 3] * w10 + cur[p01 + 3] * w01 + cur[p11 + 3] * w11;
            }
        }
    }

    /// Separable three-box Gaussian approximation with clamped image edges.
    static void blur(float[] data, float[] scratch, double[] sums, int width, int height, int radius) {
        int stride = 4 * width;
        double scale = 1 / (2.0 * radius + 1);
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < height; y++) {
                horizontal(data, scratch, y * stride, width, radius, scale);
            }
            vertical(scratch, data, sums, stride, height, radius, scale);
        }
    }

    /// Slides all four channels together across a contiguous scanline.
    private static void horizontal(float[] src, float[] dst, int start, int width, int radius, double scale) {
        double first = radius + 1.0;
        double r = src[start] * first, g = src[start + 1] * first;
        double b = src[start + 2] * first, a = src[start + 3] * first;
        int last = start + (width - 1) * 4;
        int add = start + Math.min(radius, width - 1) * 4;
        for (int p = start + 4; p <= add; p += 4) {
            r += src[p];
            g += src[p + 1];
            b += src[p + 2];
            a += src[p + 3];
        }
        if (radius >= width) {
            double copies = radius - width + 1.0;
            r += src[last] * copies;
            g += src[last + 1] * copies;
            b += src[last + 2] * copies;
            a += src[last + 3] * copies;
        }
        int remove = start;
        for (int x = 0, p = start; x < width; x++, p += 4) {
            dst[p] = (float) (r * scale);
            dst[p + 1] = (float) (g * scale);
            dst[p + 2] = (float) (b * scale);
            dst[p + 3] = (float) (a * scale);
            if (add < last) add += 4;
            r += (double) src[add] - src[remove];
            g += (double) src[add + 1] - src[remove + 1];
            b += (double) src[add + 2] - src[remove + 2];
            a += (double) src[add + 3] - src[remove + 3];
            if (x >= radius) remove += 4;
        }
    }

    /// Keeps vertical sums across a whole row so both source rows stream contiguously.
    private static void vertical(float[] src, float[] dst, double[] sums, int stride, int height,
                                 int radius, double scale) {
        int last = (height - 1) * stride;
        int add = Math.min(radius, height - 1) * stride;
        for (int x = 0; x < stride; x++) sums[x] = src[x] * (radius + 1.0);
        for (int row = stride; row <= add; row += stride) {
            for (int x = 0; x < stride; x++) sums[x] += src[row + x];
        }
        if (radius >= height) {
            double copies = radius - height + 1.0;
            for (int x = 0; x < stride; x++) sums[x] += src[last + x] * copies;
        }
        int remove = 0;
        for (int y = 0, row = 0; y < height; y++, row += stride) {
            if (add < last) add += stride;
            for (int x = 0; x < stride; x++) {
                dst[row + x] = (float) (sums[x] * scale);
                sums[x] += (double) src[add + x] - src[remove + x];
            }
            if (y >= radius) remove += stride;
        }
    }
}
