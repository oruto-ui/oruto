package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.ImageSampling;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reads individual texels and interpolates linear premultiplied colors.
@NotNullByDefault
final class ImageSampler {
    /// Source pixels may start at any byte offset, including on padded rows.
    private static final ValueLayout.OfInt PIXEL = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// IEEE 754 binary16 channel layout for RGBA16_FLOAT images.
    private static final ValueLayout.OfShort HALF = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// Encoded color-space mode matching {@link ColorSpace} ordinals.
    private static final byte MODE_SRGB = 0, MODE_LINEAR = 1, MODE_P3 = 2, MODE_REC2020 = 3,
            MODE_EXT_LINEAR = 4, MODE_PQ = 5, MODE_HLG = 6;
    /// Current image.
    private @Nullable SceneImageView view;
    /// Fractional source rectangle of the current image or mesh texture.
    private float sourceX, sourceY, sourceWidth, sourceHeight;
    /// Source limits.
    private int left, top, right, bottom;
    /// Pixel footprint of an optional box prefilter and its reduced grid limits.
    private double stepX, stepY;
    /// Final samples in the reduced grid, relative to the original crop origin.
    private int gridRight, gridBottom;
    /// Cached source or prefiltered sample coordinates for the current cubic draw.
    private int[] boxX = new int[0], boxY = new int[0];
    /// Four rows of up to 64 decoded or area-averaged samples.
    private float[] boxes = new float[0];
    /// Shared source column and interpolation fraction along unmasked image rows.
    private int[] columns = new int[32];
    /// Fractional sample offsets for the selected columns.
    private float[] fractions = new float[32];
    /// Layout and transfer flags.
    private boolean linear, premultiplied, opaque, nearest, cubic, prefilter, integerStep, fp16, extendedRange;
    /// Exact integer box-prefilter window sizes when {@link #integerStep} is {@code true}.
    private int intStepX, intStepY;
    /// Compact color-space conversion mode.
    private byte colorMode;
    /// Red channel bit offset.
    private int redShift;
    /// Scratch RGB triplet used for wide-gamut / HDR matrix conversion.
    private final float[] rgbScratch = new float[3];
    /// Result in premultiplied linear light.
    final float[] result = new float[4];

    /// Restricts filtering to the selected source rectangle.
    void bind(Commands t, int i) {
        int slot = t.payload[i], k = slot * 4;
        var source = Objects.requireNonNull(t.image[slot]);
        sourceX = t.crop[k];
        sourceY = t.crop[k + 1];
        sourceWidth = t.crop[k + 2];
        sourceHeight = t.crop[k + 3];
        if (view != source) {
            view = source;
            ColorSpace space = source.colorSpace();
            colorMode = switch (space) {
                case SRGB -> MODE_SRGB;
                case LINEAR_SRGB -> MODE_LINEAR;
                case DISPLAY_P3 -> MODE_P3;
                case REC2020 -> MODE_REC2020;
                case EXTENDED_LINEAR_SRGB -> MODE_EXT_LINEAR;
                case REC2100_PQ -> MODE_PQ;
                case REC2100_HLG -> MODE_HLG;
            };
            linear = space == ColorSpace.LINEAR_SRGB || space == ColorSpace.EXTENDED_LINEAR_SRGB;
            fp16 = source.pixelFormat() == ScenePixelFormat.RGBA16_FLOAT;
            extendedRange = fp16 || space.isWideGamut() || space.isHDR();
            opaque = source.alphaMode() == SceneAlphaMode.OPAQUE;
            premultiplied = source.alphaMode() == SceneAlphaMode.PREMULTIPLIED;
            redShift = source.pixelFormat() == ScenePixelFormat.RGBA8_UNORM ? 0 : 16;
        }
        nearest = t.sampling[slot] == ImageSampling.NEAREST;
        cubic = t.sampling[slot] == ImageSampling.BICUBIC;
        prefilter = false;
        integerStep = false;
        left = Math.clamp((int)Math.floor(sourceX), 0, source.width()-1);
        top = Math.clamp((int)Math.floor(sourceY), 0, source.height()-1);
        right = Math.clamp((int)Math.ceil(sourceX+sourceWidth)-1, left, source.width()-1);
        bottom = Math.clamp((int)Math.ceil(sourceY+sourceHeight)-1, top, source.height()-1);
        if (cubic || (!nearest && t.kind(i) == CommandTable.IMAGE)) {
            gridRight = right;
            gridBottom = bottom;
            int w = right - left + 1, h = bottom - top + 1;
            if (t.kind(i) == CommandTable.IMAGE) {
                double dx = Math.hypot(t.xx(i), t.xy(i)) * sourceWidth / t.w[i];
                double dy = Math.hypot(t.yx(i), t.yy(i)) * sourceHeight / t.h[i];
                if (dx >= 2) gridRight = left + Math.max(1, (int) Math.round(w / dx)) - 1;
                if (dy >= 2) gridBottom = top + Math.max(1, (int) Math.round(h / dy)) - 1;
                prefilter = !cubic && (dx >= 2 || dy >= 2);
            }
            if (cubic || prefilter) {
                stepX = (double) w / (gridRight - left + 1);
                stepY = (double) h / (gridBottom - top + 1);
                if (stepX == Math.rint(stepX) && stepY == Math.rint(stepY)
                        && (w % (int) stepX == 0) && (h % (int) stepY == 0)) {
                    integerStep = true;
                    intStepX = (int) stepX;
                    intStepY = (int) stepY;
                }
                if (boxes.length == 0) {
                    boxes = new float[256 * 4];
                    boxX = new int[256];
                    boxY = new int[256];
                }
                Arrays.fill(boxX, -1);
            }
        }
    }

    /// Releases borrowed memory between frames.
    void clear() {
        view = null;
    }

    /// Converts an encoded channel to unassociated linear light.
    private float channel(int value, int alpha) {
        if (!premultiplied || alpha == 255) return linear ? value / 255f : Color.srgb8ToLinear(value);
        return linear ? (float) Math.min(value, alpha) / alpha : Color.premultipliedSRGB8ToLinear(value, alpha);
    }

    /// Reuses horizontal footprints across fully covered rows of an axis-aligned image.
    boolean draw(Commands t, int i, int x, int y, int w, int h, float[] dst, int offset, int stride) {
        if (blit(t, i, x, y, w, h, dst, offset, stride)) return true;
        if (cubic || prefilter || !t.interior(i, x, y, x + w, y + h)) return false;
        if (columns.length < w) {
            columns = new int[w];
            fractions = new float[w];
        }
        double sx = t.xx(i), sy = t.yy(i);
        for (int j = 0; j < w; j++) {
            double u = sx * (x + j + 0.5) + t.tx[i] - t.x[i];
            double sample = sourceX + u * sourceWidth / t.w[i];
            double col = Math.clamp(nearest ? sample : sample - 0.5, left, right);
            columns[j] = (int) col;
            fractions[j] = (float) (col - (int) col);
        }
        float opacity = t.opacity[i];
        for (int row = 0; row < h; row++) {
            double v = sy * (y + row + 0.5) + t.ty[i] - t.y[i];
            double sample = sourceY + v * sourceHeight / t.h[i];
            double line = Math.clamp(nearest ? sample : sample - 0.5, top, bottom);
            int a = (int) line, b = Math.min(bottom, a + 1);
            float fy = (float) (line - a);
            int p = offset + row * stride;
            for (int j = 0; j < w; j++, p += 4) {
                Arrays.fill(result, 0);
                if (nearest) tap(columns[j], a, 1);
                else bilinear(columns[j], a, b, fractions[j], fy);
                Blender.over(dst, p, result, 0, opacity);
            }
        }
        return true;
    }

    /// Converts decoded straight channels into extended linear sRGB in {@link #rgbScratch}.
    private void toExtendedLinear(float r, float g, float b) {
        switch (colorMode) {
            case MODE_SRGB -> {
                rgbScratch[0] = Color.srgbToLinear(r);
                rgbScratch[1] = Color.srgbToLinear(g);
                rgbScratch[2] = Color.srgbToLinear(b);
            }
            case MODE_LINEAR, MODE_EXT_LINEAR -> {
                rgbScratch[0] = r;
                rgbScratch[1] = g;
                rgbScratch[2] = b;
            }
            case MODE_P3 -> Color.displayP3ToLinearSRGB(Color.srgbToLinear(r), Color.srgbToLinear(g),
                    Color.srgbToLinear(b), rgbScratch, 0);
            case MODE_REC2020 -> Color.rec2020ToLinearSRGB(Color.rec2020ToLinear(r), Color.rec2020ToLinear(g),
                    Color.rec2020ToLinear(b), rgbScratch, 0);
            case MODE_PQ -> {
                float inv = 1.0f / Color.REFERENCE_SDR_WHITE_NITS;
                Color.rec2020ToLinearSRGB(Color.pqToNits(r) * inv, Color.pqToNits(g) * inv,
                        Color.pqToNits(b) * inv, rgbScratch, 0);
            }
            case MODE_HLG -> {
                double sr = Color.hlgToLinear(r), sg = Color.hlgToLinear(g), sb = Color.hlgToLinear(b);
                double ys = 0.2627 * sr + 0.6780 * sg + 0.0593 * sb;
                double scale = ys > 0.0 ? (1000.0 / Color.REFERENCE_SDR_WHITE_NITS) * Math.pow(ys, 0.2) : 0.0;
                Color.rec2020ToLinearSRGB((float) (sr * scale), (float) (sg * scale), (float) (sb * scale),
                        rgbScratch, 0);
            }
        }
    }

    /// Reads one source texel into premultiplied extended linear sRGB, returning its alpha in [0, 1].
    private float readPremulLinear(int x, int y, float[] dst, int offset) {
        var source = Objects.requireNonNull(view);
        if (fp16) {
            long off = (long) y * source.strideBytes() + 8L * x;
            float r = Float.float16ToFloat(source.segment().get(HALF, off));
            float g = Float.float16ToFloat(source.segment().get(HALF, off + 2));
            float b = Float.float16ToFloat(source.segment().get(HALF, off + 4));
            float a = opaque ? 1f : Math.clamp(Float.float16ToFloat(source.segment().get(HALF, off + 6)), 0f, 1f);
            if (!Float.isFinite(r)) r = 0f;
            if (!Float.isFinite(g)) g = 0f;
            if (!Float.isFinite(b)) b = 0f;
            if (colorMode == MODE_LINEAR || colorMode == MODE_EXT_LINEAR) {
                float mul = premultiplied || opaque ? 1f : a;
                dst[offset] = r * mul;
                dst[offset + 1] = g * mul;
                dst[offset + 2] = b * mul;
                return a;
            }
            if (premultiplied) {
                if (a <= 0f) {
                    dst[offset] = dst[offset + 1] = dst[offset + 2] = 0f;
                    return 0f;
                }
                r /= a;
                g /= a;
                b /= a;
            }
            toExtendedLinear(r, g, b);
            dst[offset] = rgbScratch[0] * a;
            dst[offset + 1] = rgbScratch[1] * a;
            dst[offset + 2] = rgbScratch[2] * a;
            return a;
        }
        int pixel = source.segment().get(PIXEL, (long) y * source.strideBytes() + 4L * x);
        int a8 = opaque ? 255 : pixel >>> 24;
        if (a8 == 0) {
            dst[offset] = dst[offset + 1] = dst[offset + 2] = 0f;
            return 0f;
        }
        float a = a8 / 255f;
        int r8 = (pixel >>> redShift) & 255;
        int g8 = (pixel >>> 8) & 255;
        int b8 = (pixel >>> (16 - redShift)) & 255;
        if (colorMode == MODE_SRGB || colorMode == MODE_LINEAR) {
            dst[offset] = channel(r8, a8) * a;
            dst[offset + 1] = channel(g8, a8) * a;
            dst[offset + 2] = channel(b8, a8) * a;
            return a;
        }
        float rf = premultiplied && a8 < 255 ? Math.min(r8, a8) / (float) a8 : r8 / 255f;
        float gf = premultiplied && a8 < 255 ? Math.min(g8, a8) / (float) a8 : g8 / 255f;
        float bf = premultiplied && a8 < 255 ? Math.min(b8, a8) / (float) a8 : b8 / 255f;
        toExtendedLinear(rf, gf, bf);
        dst[offset] = rgbScratch[0] * a;
        dst[offset + 1] = rgbScratch[1] * a;
        dst[offset + 2] = rgbScratch[2] * a;
        return a;
    }

    /// Copies an aligned, fully opaque region directly to a premultiplied linear plane.
    private boolean blit(Commands t, int i, int x, int y, int w, int h, float[] dst, int offset, int stride) {
        if (extendedRange || !opaque || t.opacity[i] != 1 || t.xx(i) != 1 || t.yy(i) != 1 || t.xy(i) != 0 || t.yx(i) != 0
                || sourceWidth != t.w[i] || sourceHeight != t.h[i]) return false;
        double dx = t.x[i] - t.tx[i], dy = t.y[i] - t.ty[i];
        if (dx != (int) dx || dy != (int) dy || sourceX != left || sourceY != top
                || sourceWidth != right - left + 1 || sourceHeight != bottom - top + 1) return false;
        int u = x - (int) dx + left, v = y - (int) dy + top;
        if (u < left || v < top || u > right - w + 1 || v > bottom - h + 1) return false;
        var source = Objects.requireNonNull(view);
        var segment = source.segment();
        int blue = 16 - redShift;
        for (int row = 0; row < h; row++) {
            long src = (long) (v + row) * source.strideBytes() + 4L * u;
            int q = offset + row * stride;
            for (int j = 0; j < w; j++, q += 4, src += 4) {
                int pixel = segment.get(PIXEL, src);
                int r = pixel >>> redShift & 255, g = pixel >>> 8 & 255, b = pixel >>> blue & 255;
                dst[q] = linear ? r / 255f : Color.srgb8ToLinear(r);
                dst[q + 1] = linear ? g / 255f : Color.srgb8ToLinear(g);
                dst[q + 2] = linear ? b / 255f : Color.srgb8ToLinear(b);
                dst[q + 3] = 1;
            }
        }
        return true;
    }

    /// Adds one weighted texel.
    private void tap(int x, int y, float weight) {
        if (weight == 0) return;
        if (extendedRange) {
            float a = readPremulLinear(x, y, tapScratch, 0);
            result[0] += tapScratch[0] * weight;
            result[1] += tapScratch[1] * weight;
            result[2] += tapScratch[2] * weight;
            result[3] += a * weight;
            return;
        }
        int pixel = view.segment().get(PIXEL, (long) y * view.strideBytes() + 4L * x);
        int a = opaque ? 255 : pixel >>> 24;
        if (a == 0) return;
        float k = weight * (a / 255f);
        result[0] += channel((pixel >>> redShift) & 255, a)*k;
        result[1] += channel((pixel >>> 8) & 255, a)*k;
        result[2] += channel((pixel >>> (16 - redShift)) & 255, a)*k;
        result[3] += k;
    }

    /// Scratch premultiplied texel used during weighted wide-gamut / HDR sampling.
    private final float[] tapScratch = new float[3];

    /// A reduced texel averages its full source area, with a fast path for exact integer downscales.
    private void reduce(int x, int y, int offset) {
        var source = Objects.requireNonNull(view);
        if (integerStep) {
            int sx0 = left + (x - left) * intStepX;
            int sy0 = top + (y - top) * intStepY;
            int sx1 = sx0 + intStepX;
            int sy1 = sy0 + intStepY;
            double r = 0, g = 0, b = 0, alpha = 0;
            for (int j = sy0; j < sy1; j++) {
                long row = (long) j * source.strideBytes();
                for (int i = sx0; i < sx1; i++) {
                    if (extendedRange) {
                        float a = readPremulLinear(i, j, tapScratch, 0);
                        r += tapScratch[0];
                        g += tapScratch[1];
                        b += tapScratch[2];
                        alpha += a;
                        continue;
                    }
                    int pixel = source.segment().get(PIXEL, row + 4L * i);
                    int a = opaque ? 255 : pixel >>> 24;
                    if (a == 0) continue;
                    r += a * channel(pixel >>> redShift & 255, a);
                    g += a * channel(pixel >>> 8 & 255, a);
                    b += a * channel(pixel >>> (16 - redShift) & 255, a);
                    alpha += a;
                }
            }
            double area = (double) intStepX * intStepY;
            double scale = extendedRange ? 1.0 / area : 1.0 / (255.0 * area);
            boxes[offset] = (float) (r * scale);
            boxes[offset + 1] = (float) (g * scale);
            boxes[offset + 2] = (float) (b * scale);
            boxes[offset + 3] = (float) (alpha * scale);
            return;
        }
        double x0 = left + (x - left) * stepX, y0 = top + (y - top) * stepY;
        double x1 = Math.min(right + 1, left + (x - left + 1) * stepX);
        double y1 = Math.min(bottom + 1, top + (y - top + 1) * stepY);
        double r = 0, g = 0, b = 0, alpha = 0;
        for (int j = (int) y0; j < y1; j++) {
            double height = Math.min(y1, j + 1) - Math.max(y0, j);
            long row = (long) j * source.strideBytes();
            for (int i = (int) x0; i < x1; i++) {
                if (extendedRange) {
                    float a = readPremulLinear(i, j, tapScratch, 0);
                    double area = height * (Math.min(x1, i + 1) - Math.max(x0, i));
                    r += area * tapScratch[0];
                    g += area * tapScratch[1];
                    b += area * tapScratch[2];
                    alpha += area * a;
                    continue;
                }
                int pixel = source.segment().get(PIXEL, row + 4L * i);
                int a = opaque ? 255 : pixel >>> 24;
                if (a == 0) continue;
                double k = height * (Math.min(x1, i + 1) - Math.max(x0, i)) * a;
                r += k * channel(pixel >>> redShift & 255, a);
                g += k * channel(pixel >>> 8 & 255, a);
                b += k * channel(pixel >>> (16 - redShift) & 255, a);
                alpha += k;
            }
        }
        double scale = extendedRange ? 1 / ((x1 - x0) * (y1 - y0)) : 1 / (255 * (x1 - x0) * (y1 - y0));
        boxes[offset] = (float) (r * scale);
        boxes[offset + 1] = (float) (g * scale);
        boxes[offset + 2] = (float) (b * scale);
        boxes[offset + 3] = (float) (alpha * scale);
    }

    /// Reuses overlapping footprints without retaining borrowed image pixels across draws.
    private void filteredTap(int x, int y, float weight) {
        if (weight == 0) return;
        int slot = (x & 63) + (y & 3) * 64;
        int p = slot * 4;
        boolean original = stepX == 1 && stepY == 1;
        if (boxX[slot] != x || boxY[slot] != y) {
            if (original) {
                if (extendedRange) {
                    boxes[p + 3] = readPremulLinear(x, y, boxes, p);
                } else {
                    int pixel = view.segment().get(PIXEL, (long) y * view.strideBytes() + 4L * x);
                    int a = opaque ? 255 : pixel >>> 24;
                    if (a != 0) {
                        boxes[p] = channel(pixel >>> redShift & 255, a);
                        boxes[p + 1] = channel(pixel >>> 8 & 255, a);
                        boxes[p + 2] = channel(pixel >>> (16 - redShift) & 255, a);
                    }
                    boxes[p + 3] = a / 255f;
                }
            } else {
                reduce(x, y, p);
            }
            boxX[slot] = x;
            boxY[slot] = y;
        }
        if (original && !extendedRange) {
            // Keep the multiplication order used by a direct tap.
            float k = weight * boxes[p + 3];
            if (k == 0) return;
            result[0] += boxes[p] * k;
            result[1] += boxes[p + 1] * k;
            result[2] += boxes[p + 2] * k;
            result[3] += k;
        } else {
            for (int k = 0; k < 4; k++) result[k] += boxes[p + k] * weight;
        }
    }

    /// Contributes one row of a separable Catmull-Rom footprint, replicating crop edges.
    private void cubicRow(int x, int y, float weight, float a, float b, float c, float d) {
        if (weight == 0) return;
        filteredTap(Math.max(left, x - 1), y, weight * a);
        filteredTap(x, y, weight * b);
        filteredTap(Math.min(gridRight, x + 1), y, weight * c);
        filteredTap(Math.min(gridRight, x + 2), y, weight * d);
    }

    /// Reconstructs four premultiplied channels and limits negative-lobe overshoot.
    private void cubic(int x, int y, float u, float v) {
        float s = 1 - u, t = 1 - v;
        float a = -0.5f * u * s * s, b = 1 + u * u * (1.5f * u - 2.5f);
        float c = 1 + s * s * (1.5f * s - 2.5f), d = -0.5f * s * u * u;
        cubicRow(x, Math.max(top, y - 1), -0.5f * v * t * t, a, b, c, d);
        cubicRow(x, y, 1 + v * v * (1.5f * v - 2.5f), a, b, c, d);
        cubicRow(x, Math.min(gridBottom, y + 1), 1 + t * t * (1.5f * t - 2.5f), a, b, c, d);
        cubicRow(x, Math.min(gridBottom, y + 2), -0.5f * t * v * v, a, b, c, d);
        float alpha = result[3] = opaque ? 1 : Math.clamp(result[3], 0, 1);
        if (!extendedRange) {
            for (int i = 0; i < 3; i++) result[i] = Math.clamp(result[i], 0, alpha);
        }
    }

    /// Maps normalized mesh texture coordinates to the full image.
    void texture(float u, float v) {
        sample(u * sourceWidth, v * sourceHeight);
    }

    /// Maps local destination coordinates into the source crop.
    void image(double u, double v, float w, float h) {
        sample(sourceX + u * sourceWidth / w, sourceY + v * sourceHeight / h);
    }

    /// Clamps the filter footprint to the selected source rectangle.
    private void sample(double x, double y) {
        Arrays.fill(result, 0);
        if (nearest) {
            tap(Math.clamp((int)x, left, right), Math.clamp((int)y, top, bottom), 1);
            return;
        }
        if (cubic) {
            double u = Math.clamp(left + (x - left) / stepX - 0.5, left, gridRight);
            double v = Math.clamp(top + (y - top) / stepY - 0.5, top, gridBottom);
            cubic((int) u, (int) v, (float) (u - (int) u), (float) (v - (int) v));
            return;
        }
        if (prefilter) {
            double u = Math.clamp(left + (x - left) / stepX - 0.5, left, gridRight);
            double v = Math.clamp(top + (y - top) / stepY - 0.5, top, gridBottom);
            int l = (int) u, a = (int) v;
            int r = Math.min(gridRight, l + 1), b = Math.min(gridBottom, a + 1);
            float fx = (float) (u - l), fy = (float) (v - a);
            filteredTap(l, a, (1 - fx) * (1 - fy));
            filteredTap(r, a, fx * (1 - fy));
            filteredTap(l, b, (1 - fx) * fy);
            filteredTap(r, b, fx * fy);
            return;
        }
        x = Math.clamp(x-0.5, left, right);
        y = Math.clamp(y-0.5, top, bottom);
        int l = (int) x, a = (int) y;
        bilinear(l, a, Math.min(bottom, a + 1), (float) (x - l), (float) (y - a));
    }

    /// Combines the four taps in row-major order.
    private void bilinear(int l, int a, int b, float fx, float fy) {
        int r = Math.min(right, l + 1);
        tap(l, a, (1-fx)*(1-fy));
        tap(r, a, fx*(1-fy));
        tap(l, b, (1-fx)*fy);
        tap(r, b, fx*fy);
    }
}
