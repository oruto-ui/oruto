package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.scene.BlendMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Porter-Duff and separable blend functions on linear premultiplied channels.
@NotNullByDefault
final class Blender {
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
        float r = paint[0], g = paint[1], b = paint[2], remaining = 1 - paint[3];
        for (int p = 0; p < 1024; p++) {
            dst[p] = r + dst[p] * remaining;
            dst[p + 1024] = g + dst[p + 1024] * remaining;
            dst[p + 2048] = b + dst[p + 2048] * remaining;
            dst[p + 3072] = 1 - (1 - dst[p + 3072]) * remaining;
        }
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
