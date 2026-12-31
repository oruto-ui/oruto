package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.render.cpu.internal.sdf.SDF;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.ROUNDED;

/// Analytical rounded-rect, border, and erf shadow evaluation plus fast span filling for tile workers.
@NotNullByDefault
final class TileSDFRasterizer {
    /// Scanline integration state for the active shadow.
    private final SDF.Shadow shadow = new SDF.Shadow();
    /// Local displacement of the active shadow.
    private float shadowX, shadowY;
    /// Whether the active shadow is confined to the box interior.
    private boolean inner;
    /// Ramp offsets shared by successive rows of a horizontal translucent gradient.
    private int[] gradientOffsets = new int[32];

    /// Prepares the analytical shadow evaluator for command {@code i}.
    void prepareShadow(Commands t, int i, float x, float y, float spread, boolean inset) {
        shadowX = x;
        shadowY = y;
        inner = inset;
        shadow.prepare(t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i],
                inset ? -spread : spread, t.effects[t.payload[i] + 2] * 0.5, t.scale[i]);
    }

    /// Returns exact box intersection area or signed-distance coverage.
    static float box(Commands t, int i, double u, double v) {
        double w = t.w[i], h = t.h[i];
        if (!t.has(i, ROUNDED) && t.border[i] == 0) {
            double dx = Math.abs(t.xx(i)), dy = Math.abs(t.yy(i));
            double fx = Math.min(w, u + dx * 0.5) - Math.max(0, u - dx * 0.5);
            double fy = Math.min(h, v + dy * 0.5) - Math.max(0, v - dy * 0.5);
            return fx <= 0 || fy <= 0 ? 0 : SDF.cover(fx * fy / (dx * dy));
        }
        double distance = SDF.distance(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i]);
        if (t.border[i] == 0) {
            return SDF.coverage(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i],
                    Math.abs(t.xx(i)), Math.abs(t.yy(i)), distance);
        }
        distance = Math.abs(distance) - t.border[i] * 0.5;
        return Math.min(t.border[i] * t.scale[i], SDF.cover(0.5 - distance * t.scale[i]));
    }

    /// Subtracts the original box for outer shadows and confines inner shadows to it.
    float shadowCoverage(double u, double v, float original) {
        if (inner ? original == 0 : original == 1) return 0;
        float blurred = shadow.coverage(u - shadowX, v - shadowY);
        return inner ? (1 - blurred) * original : blurred * (1 - original);
    }

    /// Overwrites a fully covered rectangle in an unmasked plane.
    static void solid(float[] dst, int x0, int y0, int width, float[] rgba, int q, int l, int a, int r, int b) {
        float red = rgba[q], green = rgba[q + 1], blue = rgba[q + 2], alpha = rgba[q + 3];
        for (int y = a; y < b; y++) {
            int start = ((y - y0) * width + l - x0) * 4;
            int end = start + (r - l) * 4;
            for (int p = start; p < end; p += 4) {
                dst[p] = red;
                dst[p + 1] = green;
                dst[p + 2] = blue;
                dst[p + 3] = alpha;
            }
        }
    }

    /// Composites a translucent constant over a fully covered rectangle.
    static void overlay(float[] dst, int x0, int y0, int width, float[] rgba, int q, int l, int a, int r, int b) {
        float red = rgba[q], green = rgba[q + 1], blue = rgba[q + 2], remaining = 1 - rgba[q + 3];
        int start = ((a - y0) * width + l - x0) * 4, stride = width * 4;
        int length = (r - l) * 4;
        if (length == stride) {
            length *= b - a;
            b = a + 1;
        }
        for (int y = a; y < b; y++, start += stride) {
            int end = start + length;
            for (int p = start; p < end; p += 4) {
                dst[p] = red + dst[p] * remaining;
                dst[p + 1] = green + dst[p + 1] * remaining;
                dst[p + 2] = blue + dst[p + 2] * remaining;
                dst[p + 3] = 1 - (1 - dst[p + 3]) * remaining;
            }
        }
    }

    /// Paints fully covered spans without evaluating the distance field per pixel.
    void fill(Commands t, float[] dst, TileCompositor owner, int x0, int y0, int width,
              int i, int l, int a, int r, int b, float @Nullable [] mask) {
        var brush = t.paint[i];
        float[] rgba = brush.samples;
        if (rgba.length == 4) {
            if (mask == null) {
                if (rgba[3] == 1) solid(dst, x0, y0, width, rgba, 0, l, a, r, b);
                else overlay(dst, x0, y0, width, rgba, 0, l, a, r, b);
                return;
            }
            for (int y = a; y < b; y++) {
                int p = (y - y0) * width + l - x0;
                int end = p + r - l;
                for (; p < end; p++) Blender.over(dst, p * 4, rgba, 0, mask[p]);
            }
            return;
        }
        if (mask == null && brush.constantAcrossRow()) {
            for (int y = a; y < b; y++) {
                int q = brush.index(0, t.yy(i) * (y + 0.5) + t.ty[i]);
                if (brush.opaque()) solid(dst, x0, y0, width, rgba, q, l, y, r, y + 1);
                else overlay(dst, x0, y0, width, rgba, q, l, y, r, y + 1);
            }
            return;
        }
        if (mask == null && brush.opaque()) {
            int rows = brush.identicalRows() ? a + 1 : b;
            for (int y = a; y < rows; y++) {
                int p = ((y - y0) * width + l - x0) * 4;
                double ly = t.yy(i) * (y + 0.5) + t.ty[i];
                if (brush.copyLinearRow(dst, p, l, r, t.xx(i), t.tx[i], ly)) continue;
                for (int x = l; x < r; x++, p += 4) {
                    int q = brush.index(t.xx(i) * (x + 0.5) + t.tx[i], ly);
                    dst[p] = rgba[q];
                    dst[p + 1] = rgba[q + 1];
                    dst[p + 2] = rgba[q + 2];
                    dst[p + 3] = 1;
                }
            }
            if (rows < b) {
                int start = ((a - y0) * width + l - x0) * 4;
                for (int y = rows; y < b; y++) {
                    System.arraycopy(dst, start, dst, start + (y - a) * width * 4, (r - l) * 4);
                }
            }
            return;
        }
        if (mask == null && brush.identicalRows() && b - a > 1) {
            int count = r - l;
            if (gradientOffsets.length < count) gradientOffsets = new int[count];
            for (int x = 0; x < count; x++) {
                gradientOffsets[x] = brush.index(t.xx(i) * (l + x + 0.5) + t.tx[i], 0);
            }
            for (int y = a; y < b; y++) {
                int p = ((y - y0) * width + l - x0) * 4;
                for (int x = 0; x < count; x++, p += 4) Blender.over(dst, p, rgba, gradientOffsets[x], 1);
            }
            return;
        }
        int length = (r - l) * 4;
        boolean step = brush.canStep(r - l);
        float[] scratch = step ? owner.ensureScratch(length) : dst;
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            double ly = t.yy(i) * (y + 0.5) + t.ty[i];
            if (step && brush.copyLinearRow(scratch, 0, l, r, t.xx(i), t.tx[i], ly)) {
                for (int q = 0; q < length; q += 4, p++) {
                    Blender.over(dst, p * 4, scratch, q, mask == null ? 1 : mask[p]);
                }
            } else {
                for (int x = l; x < r; x++, p++) {
                    double lx = t.xx(i) * (x + 0.5) + t.tx[i];
                    Blender.over(dst, p * 4, rgba, brush.index(lx, ly), mask == null ? 1 : mask[p]);
                }
            }
        }
    }

    /// Splits a partially covered box into analytic edges and a fully interior span per row.
    void boxRows(Commands t, float[] dst, TileCompositor owner, int x0, int y0, int width,
                 int i, int l, int a, int r, int b, float @Nullable [] mask) {
        double sx = t.xx(i), sy = t.yy(i);
        double w = t.w[i], h = t.h[i];
        double pad = t.border[i] == 0 ? 0 : t.border[i] * 0.5 + 0.5 / t.scale[i];
        double dx = t.x[i] - t.tx[i];
        for (int y = a; y < b; y++) {
            double ly = sy * (y + 0.5) + t.ty[i], v = ly - t.y[i];
            double top = v - 0.5 * Math.abs(sy) - pad;
            double bottom = h - v - 0.5 * Math.abs(sy) - pad;
            if (top >= 0 && bottom >= 0) {
                double x1 = pad + Math.max(SDF.inset(t.tl[i] - pad, top), SDF.inset(t.bl[i] - pad, bottom));
                double x2 = w - pad - Math.max(SDF.inset(t.tr[i] - pad, top), SDF.inset(t.br[i] - pad, bottom));
                if (x2 > x1) {
                    double u = (x1 + dx) / sx, z = (x2 + dx) / sx;
                    int start = Math.max(l, (int) Math.ceil(Math.min(u, z)));
                    int end = Math.min(r, (int) Math.floor(Math.max(u, z)));
                    if (start < end) {
                        if (t.border[i] == 0) fill(t, dst, owner, x0, y0, width, i, start, y, end, y + 1, mask);
                        if (l < start) boxEdge(t, dst, x0, y0, width, i, l, start, y, ly, mask);
                        if (end < r) boxEdge(t, dst, x0, y0, width, i, end, r, y, ly, mask);
                        continue;
                    }
                }
            }
            boxEdge(t, dst, x0, y0, width, i, l, r, y, ly, mask);
        }
    }

    /// Evaluates only the columns that can intersect an analytic boundary.
    private static void boxEdge(Commands t, float[] dst, int x0, int y0, int width,
                                int i, int l, int r, int y, double ly, float @Nullable [] mask) {
        var paint = t.paint[i];
        int p = (y - y0) * width + l - x0;
        for (int x = l; x < r; x++, p++) {
            double lx = t.xx(i) * (x + 0.5) + t.tx[i];
            float cov = box(t, i, lx - t.x[i], ly - t.y[i]);
            if (mask != null) cov *= mask[p];
            if (cov > 0) Blender.over(dst, p * 4, paint.samples, paint.index(lx, ly), cov);
        }
    }
}
