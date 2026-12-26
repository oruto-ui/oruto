package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.ImageView;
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
    /// Current image.
    private @Nullable ImageView view;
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
    private boolean linear, premultiplied, opaque, nearest, cubic;
    /// Red channel bit offset.
    private int redShift;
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
            linear = source.colorSpace() == ColorSpace.LINEAR_SRGB;
            opaque = source.alphaMode() == CpuAlphaMode.OPAQUE;
            premultiplied = source.alphaMode() == CpuAlphaMode.PREMULTIPLIED;
            redShift = source.pixelFormat() == CpuPixelFormat.RGBA8_UNORM ? 0 : 16;
        }
        nearest = t.sampling[slot] == ImageSampling.NEAREST;
        cubic = t.sampling[slot] == ImageSampling.BICUBIC;
        left = Math.clamp((int)Math.floor(sourceX), 0, source.width()-1);
        top = Math.clamp((int)Math.floor(sourceY), 0, source.height()-1);
        right = Math.clamp((int)Math.ceil(sourceX+sourceWidth)-1, left, source.width()-1);
        bottom = Math.clamp((int)Math.ceil(sourceY+sourceHeight)-1, top, source.height()-1);
        if (cubic) {
            gridRight = right;
            gridBottom = bottom;
            int w = right - left + 1, h = bottom - top + 1;
            if (t.kind(i) == CommandTable.IMAGE) {
                double dx = Math.hypot(t.xx(i), t.xy(i)) * sourceWidth / t.w[i];
                double dy = Math.hypot(t.yx(i), t.yy(i)) * sourceHeight / t.h[i];
                if (dx >= 2) gridRight = left + Math.max(1, (int) Math.round(w / dx)) - 1;
                if (dy >= 2) gridBottom = top + Math.max(1, (int) Math.round(h / dy)) - 1;
            }
            stepX = (double) w / (gridRight - left + 1);
            stepY = (double) h / (gridBottom - top + 1);
            if (boxes.length == 0) {
                boxes = new float[256 * 4];
                boxX = new int[256];
                boxY = new int[256];
            }
            Arrays.fill(boxX, -1);
        }
    }

    /// Releases borrowed memory between frames.
    void clear() {
        view = null;
    }

    /// Converts an encoded channel to unassociated linear light.
    private float channel(int value, int alpha) {
        if (!premultiplied || alpha == 255) return linear ? value / 255f : Color.srgb8ToLinear(value);
        return linear ? (float) Math.min(value, alpha) / alpha : Color.premultipliedSrgb8ToLinear(value, alpha);
    }

    /// Reuses horizontal footprints across fully covered rows of an axis-aligned image.
    boolean draw(Commands t, int i, int x, int y, int w, int h, float[] dst, int offset, int stride) {
        if (blit(t, i, x, y, w, h, dst, offset, stride)) return true;
        if (cubic || !t.interior(i, x, y, x + w, y + h)) return false;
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

    /// Copies an aligned, fully opaque region directly to a premultiplied linear plane.
    private boolean blit(Commands t, int i, int x, int y, int w, int h, float[] dst, int offset, int stride) {
        if (!opaque || t.opacity[i] != 1 || t.xx(i) != 1 || t.yy(i) != 1 || t.xy(i) != 0 || t.yx(i) != 0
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
        int pixel = view.segment().get(PIXEL, (long) y * view.strideBytes() + 4L * x);
        int a = opaque ? 255 : pixel >>> 24;
        if (a == 0) return;
        float k = weight * (a / 255f);
        result[0] += channel((pixel >>> redShift) & 255, a)*k;
        result[1] += channel((pixel >>> 8) & 255, a)*k;
        result[2] += channel((pixel >>> (16 - redShift)) & 255, a)*k;
        result[3] += k;
    }

    /// A reduced texel averages its full source area, including fractional boundary pixels.
    private void reduce(int x, int y, int offset) {
        double x0 = left + (x - left) * stepX, y0 = top + (y - top) * stepY;
        double x1 = Math.min(right + 1, left + (x - left + 1) * stepX);
        double y1 = Math.min(bottom + 1, top + (y - top + 1) * stepY);
        double r = 0, g = 0, b = 0, alpha = 0;
        var source = Objects.requireNonNull(view);
        for (int j = (int) y0; j < y1; j++) {
            double height = Math.min(y1, j + 1) - Math.max(y0, j);
            long row = (long) j * source.strideBytes();
            for (int i = (int) x0; i < x1; i++) {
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
        double scale = 1 / (255 * (x1 - x0) * (y1 - y0));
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
                int pixel = view.segment().get(PIXEL, (long) y * view.strideBytes() + 4L * x);
                int a = opaque ? 255 : pixel >>> 24;
                if (a != 0) {
                    boxes[p] = channel(pixel >>> redShift & 255, a);
                    boxes[p + 1] = channel(pixel >>> 8 & 255, a);
                    boxes[p + 2] = channel(pixel >>> (16 - redShift) & 255, a);
                }
                boxes[p + 3] = a / 255f;
            } else {
                reduce(x, y, p);
            }
            boxX[slot] = x;
            boxY[slot] = y;
        }
        if (original) {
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
        for (int i = 0; i < 3; i++) result[i] = Math.clamp(result[i], 0, alpha);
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
