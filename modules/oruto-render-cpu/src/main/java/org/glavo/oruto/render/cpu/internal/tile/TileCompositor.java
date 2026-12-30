package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorMapping;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.render.cpu.internal.sdf.BrushEvaluator;
import org.glavo.oruto.render.cpu.internal.sdf.SDF;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Mutable raster and sampling workspaces private to one tile worker.
@NotNullByDefault
final class TileCompositor {
    /// Shared read-only frame data.
    private final Commands t;
    /// Command chains for each work rectangle.
    private final TileBins bins;
    /// Prepared frame background.
    private final BrushEvaluator background;
    /// Image sampling state.
    private final ImageSampler sampler = new ImageSampler();
    /// Tile-local layers, one linear RGBA plane per active level.
    private float[] @Nullable [] layers = new float[8][];
    /// Clip coverage stack.
    private float[] @Nullable [] masks = new float[8][];
    /// Full coverage is implicit for root planes and clips that contain the entire work area.
    private boolean[] unmasked = new boolean[8];
    /// Per-depth active rectangles.
    private int[] bounds = new int[32];

    /// Strip and blur workspaces.
    private float[] coverage = new float[1024], scratch = new float[0], scratch2 = new float[0];
    /// Vertical box-filter sums for a complete RGBA row.
    private double[] sums = new double[0];
    /// One output row.
    private byte[] row = new byte[128];
    /// L1-resident scratch buffer used to transpose a single tile before flushing rotated scanlines.
    private byte[] rotatedTile = new byte[0];
    /// Current work rectangle including the optional blur halo.
    private int x0, y0, width, height, pixels, channels;
    /// Stack depths.
    private int layer, clip;

    /// Horizontally oversampled LCD coverage.
    private float[] subpixels = new float[0];
    /// Reusable RGB triplet for zero-allocation color-managed output encoding.
    private final float[] rgbScratch = new float[3];

    /// Binds the frame structures populated before any tile is dispatched.
    TileCompositor(Commands commands, TileBins bins, BrushEvaluator background) {
        this.t = commands;
        this.bins = bins;
        this.background = background;
    }

    /// Composites a tile or its entire shared filtering rectangle.
    void render(TileOutput target, int x, int y) {
        int tile = y * bins.pitch + x;
        if (bins.backdrop.owner(tile) != tile) return;
        int w = bins.backdrop.width(tile), h = bins.backdrop.height(tile);
        if (target.rotation == SurfaceRotation.DEGREES_0 && target.format.hasAlpha()
                && bins.backdrop.margin(tile) == 0 && uniform(target, tile, x * 32, y * 32, w, h)) return;
        renderTile(x * 32, y * 32, tile, w, h);
        write(target, x * 32, y * 32, w, h);
    }

    /// Collapses a tile containing only full, constant source-over draws to one output pixel.
    private boolean uniform(TileOutput target, int tile, int x, int y, int w, int h) {
        int right = Math.min(x + w, target.width), bottom = Math.min(y + h, target.height);
        int head = bins.head[tile];
        float[] color = background.samples;
        for (int entry = head; entry >= 0; entry = bins.next[entry]) {
            int i = bins.index[entry];
            if (i < 0 || t.kind(i) != BOX || t.first[i] >= 0 || t.border[i] != 0) return false;
            float[] ink = t.paint[i].samples;
            if (ink.length != 4) return false;
            if (entry == head && bins.covered[tile]) {
                color = ink;
            } else {
                if (t.scale[i] == 0 || !t.interior(i, x, y, right, bottom)) return false;
                if (color != source) {
                    System.arraycopy(color, 0, source, 0, 4);
                    color = source;
                }
                Blender.over(color, 0, ink, 0, 1);
            }
        }
        int bpp = target.format.bytesPerPixel();
        if (bpp == 8) encodeFloat16Row(target, color, 0, 8);
        else encodeRow(target, color, 0, 4);
        int bytes = (right - x) * bpp;
        if (row.length < bytes) {
            byte[] grown = new byte[bytes];
            System.arraycopy(row, 0, grown, 0, bpp);
            row = grown;
        }
        for (int n = bpp; n < bytes; n *= 2) System.arraycopy(row, 0, row, n, Math.min(n, bytes - n));
        long offset = target.offset + (long) y * target.stride + (long) x * bpp;
        for (int j = y; j < bottom; j++, offset += target.stride) {
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE, offset, bytes);
        }
        return true;
    }

    /// Drops the last borrowed source.
    void release() {
        sampler.clear();
    }

    /// Ensures storage at the current depth.
    private void ensure() {
        if (layer >= layers.length) layers = Arrays.copyOf(layers, layer*2);
        if (clip >= masks.length) {
            masks = Arrays.copyOf(masks, clip*2);
            unmasked = Arrays.copyOf(unmasked, clip * 2);
            bounds = Arrays.copyOf(bounds, clip*8);
        }
        if (layers[layer] == null || layers[layer].length < channels) layers[layer] = new float[channels];
    }

    /// Starts an unclipped plane. A layer inherits the parent mask at composite time only.
    private void fullMask() {
        int p = clip*4;
        bounds[p] = x0;
        bounds[p+1] = y0;
        bounds[p+2] = x0+width;
        bounds[p+3] = y0+height;
        unmasked[clip] = true;
    }

    /// Renders an independent tile, including all neighboring samples needed for the central output.
    private void renderTile(int x, int y, int tile, int w, int h) {
        int halo = bins.backdrop.margin(tile);
        x0 = Math.max(0, x - halo);
        y0 = Math.max(0, y - halo);
        width = (int) Math.min(t.width, (long) x + w + halo) - x0;
        height = (int) Math.min(t.height, (long) y + h + halo) - y0;
        pixels = Math.multiplyExact(width, height);
        channels = Math.multiplyExact(pixels, 4);
        if (coverage.length < pixels) coverage = new float[pixels];
        layer = clip = 0;
        ensure();
        fullMask();
        if (!bins.covered[tile]) solid(layers[0], background.samples, 0, x0, y0, x0 + width, y0 + height);
        for (int entry = bins.head[tile]; entry >= 0; entry = bins.next[entry]) {
            int i = bins.index[entry];
            if (i < 0) {
                triangle(~i);
                continue;
            }
            switch (t.kind(i)) {
                case UNCLIP -> clip--;
                case LAYER -> {
                    clip++;
                    layer++;
                    ensure();
                    fullMask();
                    if (t.radius[i] > 0) {
                        if (scratch.length < channels) scratch = new float[channels];
                        System.arraycopy(layers[layer-1], 0, layers[layer], 0, channels);
                        if (sums.length < width * 4) sums = new double[width * 4];
                        Blender.blur(layers[layer], scratch, sums, width, height, t.radius[i]);
                    } else {
                        Arrays.fill(layers[layer], 0, channels, 0);
                    }
                }
                case END -> endLayer(t.first[i]);
                case GLASS -> glass(i, entry, x, y, w, h);
                case BOX -> {
                    int last = bins.next[entry] < 0 || pixels != 1024 || !unmasked[clip] || t.paint[i].opaque()
                            ? -1 : overlays(entry);
                    if (last < 0) draw(i);
                    else entry = last;
                }
                default -> draw(i);
            }
        }
    }

    /// Composites an isolated plane through its parent clip.
    private void endLayer(int i) {
        int cp = --clip * 4;
        float[] src = layers[layer--];
        if (bounds[cp] >= bounds[cp + 2] || bounds[cp + 1] >= bounds[cp + 3]) return;
        float[] dst = layers[layer];
        float op = t.opacity[i];
        float @Nullable [] mask = unmasked[clip] ? null : masks[clip];
        if (t.mode[i] == BlendMode.SRC_OVER) {
            if (t.radius[i] > 0) {
                // The source already includes the blurred backdrop. Interpolate it exactly once.
                if (mask == null) {
                    if (op == 0) return;
                    for (int c = 0; c < channels; c++) dst[c] += op * (src[c] - dst[c]);
                } else {
                    for (int p = 0; p < pixels; p++) {
                        float k = op * mask[p];
                        if (k == 0) continue;
                        int o = p * 4;
                        dst[o] += k * (src[o] - dst[o]);
                        dst[o + 1] += k * (src[o + 1] - dst[o + 1]);
                        dst[o + 2] += k * (src[o + 2] - dst[o + 2]);
                        dst[o + 3] += k * (src[o + 3] - dst[o + 3]);
                    }
                }
                return;
            }
            if (mask == null) {
                for (int p = 0; p < channels; p += 4) Blender.over(dst, p, src, p, op);
                return;
            }
        }
        for (int p = 0; p < pixels; p++) {
            Blender.layer(dst, src, p * 4, op, t.mode[i], mask == null ? 1 : mask[p]);
        }
    }

    /// Consecutive full-tile tints can share a conversion to four contiguous channel planes.
    /// Returns the last consumed entry, or -1 if the ordinary draw loop should continue.
    private int overlays(int first) {
        int k = clip * 4;
        if (bounds[k] != x0 || bounds[k + 1] != y0 || bounds[k + 2] != x0 + width
                || bounds[k + 3] != y0 + height) return -1;
        int end = first, count = 0;
        while (end >= 0) {
            int i = bins.index[end];
            if (i < 0 || t.kind(i) != BOX || t.first[i] >= 0 || t.border[i] != 0
                    || t.paint[i].samples.length != 4 || t.paint[i].opaque() || t.scale[i] == 0
                    || !t.interior(i, x0, y0, x0 + width, y0 + height)) break;
            count++;
            end = bins.next[end];
        }
        if (count < 4) return -1;
        if (scratch.length < channels) scratch = new float[channels];
        float[] dst = layers[layer];
        for (int p = 0; p < 1024; p++) {
            scratch[p] = dst[p * 4];
            scratch[p + 1024] = dst[p * 4 + 1];
            scratch[p + 2048] = dst[p * 4 + 2];
            scratch[p + 3072] = dst[p * 4 + 3];
        }
        int last = first;
        for (int entry = first; entry != end; entry = bins.next[entry]) {
            Blender.tint(scratch, t.paint[bins.index[entry]].samples);
            last = entry;
        }
        for (int p = 0; p < 1024; p++) {
            dst[p * 4] = scratch[p];
            dst[p * 4 + 1] = scratch[p + 1024];
            dst[p * 4 + 2] = scratch[p + 2048];
            dst[p * 4 + 3] = scratch[p + 3072];
        }
        return last;
    }

    /// Returns exact box intersection area or signed-distance coverage.
    private float box(int i, double u, double v) {
        double w = t.w[i], h = t.h[i];
        if (!t.has(i, ROUNDED) && t.border[i] == 0) {
            double dx = Math.abs(t.xx(i)), dy = Math.abs(t.yy(i));
            double fx = Math.min(w, u+dx*0.5) - Math.max(0, u-dx*0.5);
            double fy = Math.min(h, v+dy*0.5) - Math.max(0, v-dy*0.5);
            return fx <= 0 || fy <= 0 ? 0 : SDF.cover(fx*fy/(dx*dy));
        }
        double distance = SDF.distance(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i]);
        if (t.border[i] == 0) {
            return SDF.coverage(u, v, w, h, t.tl[i], t.tr[i], t.br[i], t.bl[i],
                    Math.abs(t.xx(i)), Math.abs(t.yy(i)), distance);
        }
        distance = Math.abs(distance) - t.border[i]*0.5;
        // Both edges can cross the same pixel when the border is narrower than a pixel.
        return Math.min(t.border[i] * t.scale[i], SDF.cover(0.5 - distance * t.scale[i]));
    }

    /// Scanline integration state for the active shadow.
    private final SDF.Shadow shadow = new SDF.Shadow();
    /// Local displacement of the active shadow.
    private float shadowX, shadowY;
    /// Whether the active shadow is confined to the box.
    private boolean inner;

    /// Subtracts the original box for outer shadows and confines inner shadows to it.
    private float shadow(double u, double v, float original) {
        if (inner ? original == 0 : original == 1) return 0;
        float blurred = shadow.coverage(u - shadowX, v - shadowY);
        return inner ? (1 - blurred) * original : blurred * (1 - original);
    }

    /// Ramp offsets shared by successive rows of a horizontal translucent gradient.
    private int[] gradientOffsets = new int[32];

    /// Paints fully covered spans without evaluating the distance field per pixel.
    private void fill(int i, int l, int a, int r, int b, float @Nullable [] mask) {
        var brush = t.paint[i];
        float[] dst = layers[layer];
        float[] rgba = brush.samples;
        if (rgba.length == 4) {
            if (mask == null) {
                if (rgba[3] == 1) solid(dst, rgba, 0, l, a, r, b);
                else overlay(dst, rgba, 0, l, a, r, b);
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
                if (brush.opaque()) solid(dst, rgba, q, l, y, r, y + 1);
                else overlay(dst, rgba, q, l, y, r, y + 1);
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
                for (int y = rows; y < b; y++)
                    System.arraycopy(dst, start, dst, start + (y - a) * width * 4, (r - l) * 4);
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
        if (step && scratch.length < length) scratch = new float[length];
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

    /// Composites a translucent constant over a fully covered rectangle.
    private void overlay(float[] dst, float[] rgba, int q, int l, int a, int r, int b) {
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

    /// Overwrites a fully covered rectangle in an unmasked plane.
    private void solid(float[] dst, float[] rgba, int q, int l, int a, int r, int b) {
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

    /// Splits a partially covered box into two analytic edges and a fully interior span per row.
    private void boxRows(int i, int l, int a, int r, int b, float @Nullable [] mask) {
        double sx = t.xx(i), sy = t.yy(i);
        double w = t.w[i], h = t.h[i];
        double pad = t.border[i] == 0 ? 0 : t.border[i] * 0.5 + 0.5 / t.scale[i];
        double dx = t.x[i] - t.tx[i];
        for (int y = a; y < b; y++) {
            double ly = sy * (y + 0.5) + t.ty[i], v = ly - t.y[i];
            double top = v - 0.5 * Math.abs(sy) - pad;
            double bottom = h - v - 0.5 * Math.abs(sy) - pad;
            if (top >= 0 && bottom >= 0) {
                // The furthest inset within the pixel row occurs at one of its endpoints.
                double x1 = pad + Math.max(SDF.inset(t.tl[i] - pad, top), SDF.inset(t.bl[i] - pad, bottom));
                double x2 = w - pad - Math.max(SDF.inset(t.tr[i] - pad, top), SDF.inset(t.br[i] - pad, bottom));
                if (x2 > x1) {
                    double u = (x1 + dx) / sx, z = (x2 + dx) / sx;
                    int start = Math.max(l, (int) Math.ceil(Math.min(u, z)));
                    int end = Math.min(r, (int) Math.floor(Math.max(u, z)));
                    if (start < end) {
                        if (t.border[i] == 0) fill(i, start, y, end, y + 1, mask);
                        if (l < start) boxEdge(i, l, start, y, ly, mask);
                        if (end < r) boxEdge(i, end, r, y, ly, mask);
                        continue;
                    }
                }
            }
            boxEdge(i, l, r, y, ly, mask);
        }
    }

    /// Evaluates only the columns that can intersect an analytic boundary.
    private void boxEdge(int i, int l, int r, int y, double ly, float @Nullable [] mask) {
        var paint = t.paint[i];
        float[] dst = layers[layer];
        int p = (y - y0) * width + l - x0;
        for (int x = l; x < r; x++, p++) {
            double lx = t.xx(i) * (x + 0.5) + t.tx[i];
            float cov = box(i, lx - t.x[i], ly - t.y[i]);
            if (mask != null) cov *= mask[p];
            if (cov > 0) Blender.over(dst, p * 4, paint.samples, paint.index(lx, ly), cov);
        }
    }

    /// Reusable per-pixel source for layer operators.
    private final float[] source = new float[4];

    /// Oriented edge function in device coordinates.
    private static double edge(float[] v, int a, int b, double x, double y) {
        return ((double)v[b]-v[a])*(y-v[a+1]) - ((double)v[b+1]-v[a+1])*(x-v[a]);
    }

    /// Shared edges belong to the top or left triangle only.
    private static boolean inside(float[] v, int a, int b, double e) {
        return e > 0 || e == 0 && (v[b+1] < v[a+1] || v[b+1] == v[a+1] && v[b] > v[a]);
    }

    /// Interpolates straight UVs and linear premultiplied colors.
    private void triangle(int face) {
        int[] data = t.faces;
        int i = data[face], k = clip * 4;
        int l = Math.max(bounds[k], data[face + 4]), r = Math.min(bounds[k + 2], data[face + 6]);
        int top = Math.max(bounds[k + 1], data[face + 5]), bottom = Math.min(bounds[k + 3], data[face + 7]);
        if (l >= r || top >= bottom || t.scale[i] == 0) return;
        float @Nullable [] mask = unmasked[clip] ? null : masks[clip];
        float[] v = t.vertices;
        int a = data[face + 1], b = data[face + 2], c = data[face + 3];
        double area = edge(v, a, b, v[c], v[c+1]);
        if (area == 0) return;
        if (area < 0) {
            int tmp = c;
            c = b;
            b = tmp;
            area = -area;
        }
        boolean textured = t.payload[i] >= 0;
        if (textured) sampler.bind(t, i);
        double inverse = 1 / area;
        double du = (double) v[b+1] - v[c+1], dw = (double) v[c+1] - v[a+1], dz = (double) v[a+1] - v[b+1];
        for (int y = top; y < bottom; y++) {
            double u = edge(v, b, c, l + 0.5, y + 0.5);
            double w = edge(v, c, a, l + 0.5, y + 0.5);
            double z = edge(v, a, b, l + 0.5, y + 0.5);
            int p = (y - y0) * width + l - x0;
            for (int x = l; x < r; x++, p++, u += du, w += dw, z += dz) {
                if (!inside(v, b, c, u) || !inside(v, c, a, w) || !inside(v, a, b, z)) continue;
                float coverage = mask == null ? 1 : mask[p];
                if (coverage == 0) continue;
                float f = (float) (u * inverse), g = (float) (w * inverse), h = 1 - f - g;
                if (textured) sampler.texture(f*v[a+2]+g*v[b+2]+h*v[c+2], f*v[a+3]+g*v[b+3]+h*v[c+3]);
                for (int j = 0; j < 4; j++) {
                    float color = f*v[a+4+j]+g*v[b+4+j]+h*v[c+4+j];
                    source[j] = textured ? color * sampler.result[j] : color;
                }
                Blender.layer(layers[layer], p * 4, source, 0, t.opacity[i], t.mode[i], coverage);
            }
        }
    }

    /// Bilinear footprint shared by the channels sampled at the current lens coordinate.
    @NotNullByDefault
    private static final class Footprint {
        /// Upper left channel and clamped neighbor offsets.
        private int p, dx, dy;
        /// Horizontal and vertical fractions.
        private float fx, fy;

        /// Clamps a sample once for every participating channel.
        void at(float x, float y, int width, int height) {
            x = Math.clamp(x, 0f, width - 1f);
            y = Math.clamp(y, 0f, height - 1f);
            p = ((int) y * width + (int) x) * 4;
            dx = (int) x == width - 1 ? 0 : 4;
            dy = (int) y == height - 1 ? 0 : width * 4;
            fx = x - (int) x;
            fy = y - (int) y;
        }

        /// Filters one premultiplied channel.
        float channel(float[] data, int channel) {
            int q = p + channel;
            return (data[q] * (1 - fx) + data[q + dx] * fx) * (1 - fy)
                    + (data[q + dy] * (1 - fx) + data[q + dy + dx] * fx) * fy;
        }
    }

    /// Scratch for the five dispersion sample locations.
    private final Footprint tap = new Footprint();
    /// Determinant of the inverse affine transform for the current lens.
    private double lensDet;
    /// Normalization distance for the radial bend.
    private float lensExtent;
    /// Refraction, dispersion and bevel reach in device pixels.
    private float lensBend, lensDispersion, lensBevel;

    /// Interior strips in which the normal stencil cannot intersect a rounded corner.
    private double lensLeft, lensRight, lensTop, lensBottom;
    /// Whether an axis-aligned unit normal is safe under the inverse transform.
    private boolean axisNormals;

    /// Exclusive end and four horizontal tap offsets per contiguous range.
    private int[] glassRuns = new int[0];
    /// Fractional parts of the two horizontal offsets.
    private float[] glassWeights = new float[0];

    /// Partitions the row where clamping or float rounding changes the sampling weights.
    private int glassRanges(float r) {
        if (glassRuns.length < width * 5) {
            glassRuns = new int[width * 5];
            glassWeights = new float[width * 2];
        }
        int count = 0;
        for (int x = 0; x < width; x++) {
            float xm = Math.clamp(x - r, 0f, width - 1f);
            float xp = Math.clamp(x + r, 0f, width - 1f);
            float fxm = xm - (int) xm, fxp = xp - (int) xp;
            int lo = ((int) xm - x) * 4, hi = ((int) xp - x) * 4;
            int lo1 = (int) xm == width - 1 ? lo : lo + 4;
            int hi1 = (int) xp == width - 1 ? hi : hi + 4;
            int last = count * 5 - 5;
            if (count == 0 || glassRuns[last + 1] != lo || glassRuns[last + 2] != lo1
                    || glassRuns[last + 3] != hi || glassRuns[last + 4] != hi1
                    || glassWeights[count * 2 - 2] != fxm || glassWeights[count * 2 - 1] != fxp) {
                last += 5;
                glassRuns[last + 1] = lo;
                glassRuns[last + 2] = lo1;
                glassRuns[last + 3] = hi;
                glassRuns[last + 4] = hi1;
                glassWeights[count * 2] = fxm;
                glassWeights[count * 2 + 1] = fxp;
                count++;
            }
            glassRuns[last] = (x + 1) * 4;
        }
        return count;
    }

    /// Multi-pass separable [1, 2, 1] / 4 snapshot matching the GPU tent schedule.
    private void snapshot(float radius) {
        if (scratch.length < channels) scratch = new float[channels];
        float[] source = layers[layer];
        if (radius <= 0.05f) {
            System.arraycopy(source, 0, scratch, 0, channels);
            return;
        }
        if (scratch2.length < channels) scratch2 = new float[channels];
        int stride = width * 4;
        for (float weight : OpticalGlassSpec.glassBlurSchedule(radius)) {
            float r = radius * weight;
            int count = glassRanges(r);
            for (int row = 0; row < channels; row += stride) {
                int p = row;
                for (int j = 0; j < count; j++) {
                    int k = j * 5, end = row + glassRuns[k];
                    int lm = glassRuns[k + 1], lm1 = glassRuns[k + 2];
                    int lp = glassRuns[k + 3], lp1 = glassRuns[k + 4];
                    float fm = glassWeights[2 * j], fp = glassWeights[2 * j + 1];
                    for (; p < end; p++) {
                        float left = source[p + lm] * (1f - fm) + source[p + lm1] * fm;
                        float right = source[p + lp] * (1f - fp) + source[p + lp1] * fp;
                        scratch2[p] = (source[p] * 2f + left + right) * 0.25f;
                    }
                }
            }
            for (int y = 0; y < height; y++) {
                float ym = Math.clamp(y - r, 0f, height - 1f);
                float yp = Math.clamp(y + r, 0f, height - 1f);
                float fym = ym - (int) ym, fyp = yp - (int) yp;
                int pm0 = (int) ym * stride, pm1 = Math.min((int) ym + 1, height - 1) * stride;
                int pp0 = (int) yp * stride, pp1 = Math.min((int) yp + 1, height - 1) * stride;
                int row = y * stride;
                for (int k = 0; k < stride; k++) {
                    float up = scratch2[pm0 + k] * (1f - fym) + scratch2[pm1 + k] * fym;
                    float down = scratch2[pp0 + k] * (1f - fyp) + scratch2[pp1 + k] * fyp;
                    scratch[row + k] = (scratch2[row + k] * 2f + up + down) * 0.25f;
                }
            }
            source = scratch;
        }
    }

    /// A subsequent backdrop may read the current lens outside the central output.
    private boolean sampledLater(int entry) {
        for (int j = bins.next[entry]; j >= 0; j = bins.next[j]) {
            int i = bins.index[j];
            if (i >= 0 && (t.kind(i) == GLASS || (t.kind(i) == LAYER && t.radius[i] > 0))) return true;
        }
        return false;
    }

    /// Evaluates coverage and the central lens distance together over the clipped glass.
    private void glass(int i, int entry, int outX, int outY, int outW, int outH) {
        int k = clip * 4;
        int l = Math.max(bounds[k], t.left[i]), r = Math.min(bounds[k + 2], t.right[i]);
        int a = Math.max(bounds[k + 1], t.top[i]), b = Math.min(bounds[k + 3], t.bottom[i]);
        if (!sampledLater(entry)) {
            l = Math.max(l, outX);
            r = Math.min(r, outX + outW);
            a = Math.max(a, outY);
            b = Math.min(b, outY + outH);
        }
        if (l >= r || a >= b || t.scale[i] == 0) return;
        float @Nullable [] mask = unmasked[clip] ? null : masks[clip];
        boolean vector = t.first[i] >= 0;
        if (vector) t.strips.copy(t.first[i], t.last[i], x0, y0, width, height, coverage);
        lensDet = t.xx(i) * t.yy(i) - t.xy(i) * t.yx(i);
        lensExtent = Math.max(Math.max(t.w[i], t.h[i]) * 0.5f * t.scale[i], 1f);
        double half = 0.5 / t.scale[i];
        lensLeft = Math.max(t.tl[i], t.bl[i]) + half;
        lensRight = (double) t.w[i] - Math.max(t.tr[i], t.br[i]) - half;
        lensTop = Math.max(t.tl[i], t.tr[i]) + half;
        lensBottom = (double) t.h[i] - Math.max(t.bl[i], t.br[i]) - half;
        axisNormals = !vector && Math.abs(t.xx(i)) >= 1e-4 && Math.abs(t.yy(i)) >= 1e-4;
        int offset = t.payload[i];
        lensBend = t.effects[offset];
        lensDispersion = t.effects[offset + 1];
        lensBevel = Math.max(1f, t.effects[offset + 3]);
        snapshot(t.effects[offset + 2]);
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            double px = t.xy(i) * (y + 0.5) + t.tx[i], py = t.yy(i) * (y + 0.5) + t.ty[i];
            for (int x = l; x < r; x++, p++) {
                float cov = mask == null ? 1 : mask[p];
                if (vector) cov *= coverage[p];
                if (cov == 0) continue;
                double u = t.xx(i) * (x + 0.5) + px - t.x[i], v = t.yx(i) * (x + 0.5) + py - t.y[i];
                double d = SDF.distance(u, v, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i]);
                if (!vector) {
                    cov *= t.has(i, ROUNDED) ? SDF.coverage(u, v, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i],
                            Math.abs(t.xx(i)), Math.abs(t.yy(i)), d) : box(i, u, v);
                }
                if (cov > 0) lens(i, p, x - x0, y - y0, u, v, cov, (float) d * t.scale[i]);
            }
        }
    }

    /// Signed distance in physical pixels.
    private float distance(int i, double x, double y) {
        return (float)SDF.distance(x, y, t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i])*t.scale[i];
    }

    /// Evaluates 3D convex squircle bevel refraction, continuous dispersion, vibrancy, and dual-lobe specular.
    private void lens(int i, int p, int x, int y, double u, double v, float coverage, float d) {
        float bevelT = SDF.cover(1f + d / lensBevel);
        float nx = 0, ny = 0, invLen = 1, refract = 0;
        // Outside both the bevel and the 0.85 ± 1.25 pixel rim, only the radial bend remains.
        if (bevelT > 0 || d > -2.1f) {
            double h = 0.5 / t.scale[i];
            boolean straight = axisNormals && ((u >= lensLeft && u <= lensRight)
                    || (v >= lensTop && v <= lensBottom));
            double sx = Math.max(-u, u - t.w[i]), sy = Math.max(-v, v - t.h[i]);
            // A unique nearest side throughout the stencil has an exact axis normal.
            if (straight && sx > sy + h && Math.abs(2 * u - t.w[i]) > h) {
                nx = (2 * u > t.w[i]) == (t.xx(i) > 0) ? 1 : -1;
            } else if (straight && sy > sx + h && Math.abs(2 * v - t.h[i]) > h) {
                ny = (2 * v > t.h[i]) == (t.yy(i) > 0) ? 1 : -1;
            } else {
                float gx = distance(i, u + h, v) - distance(i, u - h, v);
                float gy = distance(i, u, v + h) - distance(i, u, v - h);
                // Transform local SDF gradient to device space via the Jacobian transpose of the inverse affine.
                nx = (float) (gx * t.xx(i) + gy * t.yx(i));
                ny = (float) (gx * t.xy(i) + gy * t.yy(i));
                float len = Math.max(1e-5f, (float) Math.sqrt(nx * nx + ny * ny));
                nx /= len;
                ny /= len;
            }
            // Superellipse bevel profile and Snell refraction (IOR 1.52 -> 1/IOR = 0.6578947).
            float t2 = bevelT * bevelT;
            float t4 = t2 * t2;
            float slope = t2 / (float) Math.sqrt(Math.max(0.10f, 1f - 0.90f * t4));
            float sg = 0.68f * slope;
            invLen = 1f / (float) Math.sqrt(1f + sg * sg);
            float sinT = sg * invLen * 0.6578947f;
            float cosT = (float) Math.sqrt(Math.max(1e-4f, 1f - sinT * sinT));
            refract = SDF.cover((sinT / cosT) * 1.346f);
        }
        // Forward-map local offset from box center back to physical pixels via the inverse of inverse affine.
        double det = lensDet;
        double du = u - t.w[i] * 0.5, dv = v - t.h[i] * 0.5;
        float rx = det == 0 ? 0f : (float) ((du * t.yy(i) - dv * t.xy(i)) / det);
        float ry = det == 0 ? 0f : (float) ((dv * t.xx(i) - du * t.yx(i)) / det);
        float cDenom = Math.max((float) Math.sqrt((double) rx * rx + (double) ry * ry), lensExtent);
        float cVecX = rx / cDenom, cVecY = ry / cDenom;
        float bendX = (-nx * refract - cVecX * 0.14f * (1f - refract)) * lensBend;
        float bendY = (-ny * refract - cVecY * 0.14f * (1f - refract)) * lensBend;
        float bx = x + bendX;
        float by = y + bendY;
        tap.at(bx, by, width, height);
        float sr = tap.channel(scratch, 0), sgC = tap.channel(scratch, 1);
        float sb = tap.channel(scratch, 2), sa = tap.channel(scratch, 3);
        if (lensDispersion > 0f && refract == 0) {
            // All dispersion coordinates coincide. Keep the original multiply-add order.
            sr = 0.55f * sr + 0.35f * sr + 0.10f * sr;
            sgC = 0.25f * sgC + 0.50f * sgC + 0.25f * sgC;
            sb = 0.10f * sb + 0.35f * sb + 0.55f * sb;
            sa = 0.25f * sa + 0.50f * sa + 0.25f * sa;
        } else if (lensDispersion > 0f) {
            float dispScale = refract * (0.45f + 0.55f * refract);
            float dispX = -nx * (dispScale * lensDispersion), dispY = -ny * (dispScale * lensDispersion);
            float hDispX = dispX * 0.5f, hDispY = dispY * 0.5f;
            tap.at(bx + hDispX, by + hDispY, width, height);
            float pr = tap.channel(scratch, 0), pg = tap.channel(scratch, 1), pa = tap.channel(scratch, 3);
            tap.at(bx - hDispX, by - hDispY, width, height);
            float mg = tap.channel(scratch, 1), mb = tap.channel(scratch, 2), ma = tap.channel(scratch, 3);
            tap.at(bx + dispX, by + dispY, width, height);
            sr = 0.55f * tap.channel(scratch, 0) + 0.35f * pr + 0.10f * sr;
            tap.at(bx - dispX, by - dispY, width, height);
            sgC = 0.25f * pg + 0.50f * sgC + 0.25f * mg;
            sb = 0.10f * sb + 0.35f * mb + 0.55f * tap.channel(scratch, 2);
            sa = 0.25f * pa + 0.50f * sa + 0.25f * ma;
        }
        // Vibrancy boost, sculpted Fresnel grazing depth contrast, and premultiplied tint.
        float lum = sr * 0.2126f + sgC * 0.7152f + sb * 0.0722f;
        float sat = 1.18f + 0.14f * refract;
        float vr = Math.clamp(lum + (sr - lum) * sat, 0f, sa);
        float vg = Math.clamp(lum + (sgC - lum) * sat, 0f, sa);
        float vb = Math.clamp(lum + (sb - lum) * sat, 0f, sa);
        float fresnelBase = 1f - invLen;
        float fresnel = fresnelBase * fresnelBase;
        float fresnel2 = fresnel * fresnel;
        float align = nx * -0.6f + ny * -0.8f;
        float rimStrength = t.opacity[i];
        float rimDepth = fresnel * (0.24f + 0.28f * SDF.cover(-align)) * rimStrength;
        float bodyScale = 1f - rimDepth;
        float[] tint = t.paint[i].samples;
        float invTintA = 1f - tint[3];
        float tintedR = tint[0] + vr * bodyScale * invTintA;
        float tintedG = tint[1] + vg * bodyScale * invTintA;
        float tintedB = tint[2] + vb * bodyScale * invTintA;
        float tintedA = tint[3] + sa * invTintA;
        // Linear-calibrated crystal catchlights, tight Fresnel lip glint, and whisper top gloss.
        float top = SDF.cover(align);
        float top2 = top * top;
        float top3 = top2 * top;
        float bot = SDF.cover(-align);
        float bot2 = bot * bot;
        float bot3 = bot2 * bot;
        float edgeBand = SDF.cover(1f - Math.abs(d + 0.85f) / 1.25f);
        float edgeCurve = edgeBand * edgeBand * (3f - 2f * edgeBand);
        float rimSpec = edgeCurve * (0.025f + 0.975f * top3 + 0.65f * bot3);
        float bevelSheen = fresnel2 * (0.18f + 0.95f * top2 + 0.45f * bot2);
        float topSlope = SDF.cover(0.42f - (float) (v * t.scale[i]) / Math.max(t.h[i] * t.scale[i], 1f));
        float domeGloss = topSlope * topSlope * 0.045f * (1f - fresnel);
        float spec = (rimSpec * 0.85f + bevelSheen * 0.42f + domeGloss) * rimStrength;
        float litR = Math.clamp(tintedR + spec * (1f - tintedR * 0.48f), 0f, 1f);
        float litG = Math.clamp(tintedG + spec * (1f - tintedG * 0.48f), 0f, 1f);
        float litB = Math.clamp(tintedB + spec * (1f - tintedB * 0.48f), 0f, 1f);
        float outA = SDF.cover(tintedA + spec * 0.35f * (1f - tintedA));
        // Replace background proportionally to coverage because result already includes the refracted backdrop.
        float[] dst = layers[layer];
        int o = p * 4;
        float inv = 1f - coverage;
        dst[o] = dst[o] * inv + litR * coverage;
        dst[o + 1] = dst[o + 1] * inv + litG * coverage;
        dst[o + 2] = dst[o + 2] * inv + litB * coverage;
        dst[o + 3] = dst[o + 3] * inv + outA * coverage;
    }

    /// Scales stem darkening by unassociated paint luminance and device size.
    private static float stemStrength(float[] rgba, int q, float size) {
        float luminance = (rgba[q]*0.2126f + rgba[q+1]*0.7152f + rgba[q+2]*0.0722f)
                / Math.max(1e-8f, rgba[q+3]);
        return 0.32f * SDF.cover((luminance - 0.35f)/0.65f) * SDF.cover((48-size)/32);
    }

    /// Blends only occupied mask rectangles, preserving glyph order and local paint coordinates.
    private void glyphs(int i, int l, int a, int r, int b, float @Nullable [] clipMask) {
        var cache = Objects.requireNonNull(t.glyphs);
        var paint = Objects.requireNonNull(t.paint[i]);
        float[] ink = paint.samples, dst = layers[layer];
        boolean solid = ink.length == 4, lcd = t.has(i, LCD);
        int step = lcd ? 3 : 1;
        float strength = solid ? stemStrength(ink, 0, t.glyphSize[i]) : 0;
        for (int j = t.first[i]; j < t.last[i]; j++) {
            int xg = cache.left[j], yg = cache.top[j];
            if (xg >= r || yg >= b) continue;
            var glyph = Objects.requireNonNull(cache.masks[j]);
            int left = Math.max(l, xg), right = Math.min(r, xg + glyph.width);
            int top = Math.max(a, yg), bottom = Math.min(b, yg + glyph.height);
            if (left >= right || top >= bottom) continue;
            for (int y = top; y < bottom; y++) {
                int p = (y - y0) * width + left - x0;
                int s = (y - yg) * glyph.stride + (left - xg) * step + (lcd ? 1 : 0);
                double ly = t.yy(i) * (y + 0.5) + t.ty[i];
                for (int x = left; x < right; x++, p++, s += step) {
                    float mask = clipMask == null ? 1 : clipMask[p];
                    if (mask == 0) continue;
                    if (lcd && dst[p * 4 + 3] == 1) {
                        for (int channel = 0; channel < 3; channel++) {
                            int tap = s + (t.order == SubpixelLayout.RGB_HORIZONTAL ? channel : 2 - channel);
                            float amount = glyph.filter(tap) * (mask / 255);
                            int offset = p * 4 + channel;
                            dst[offset] += (ink[channel] - dst[offset] * ink[3]) * amount;
                        }
                        continue;
                    }
                    float cov = lcd ? (glyph.sample(s) + glyph.sample(s + 1) + glyph.sample(s + 2)) / 3
                            : glyph.sample(s);
                    if (cov == 0) continue;
                    int q = solid ? 0 : paint.index(t.xx(i) * (x + 0.5) + t.tx[i], ly);
                    if (cov < 1) {
                        float k = solid ? strength : stemStrength(ink, q, t.glyphSize[i]);
                        cov += k * cov * (1 - cov);
                    }
                    Blender.over(dst, p * 4, ink, q, cov * mask);
                }
            }
        }
    }

    /// Composites sparse vector coverage without first clearing and expanding a tile mask.
    private void vector(int i, int l, int a, int r, int b, float @Nullable [] mask) {
        var strips = t.coverageSource(i);
        var paint = t.paint[i];
        float[] rgba = paint.samples, dst = layers[layer];
        boolean constant = rgba.length == 4;
        int last = t.last[i];
        for (int k = strips.next(t.first[i], last, l, a, r, b); k < last;
             k = strips.next(k + 1, last, l, a, r, b)) {
            int start = Math.max(l, strips.left(k)), end = Math.min(r, strips.right(k));
            int top = strips.top(k), bottom = Math.min(b, top + 4);
            int stride = strips.alphaPitch(k), offset = strips.alphaOffset(k);
            for (int y = Math.max(a, top); y < bottom; y++) {
                int p = (y - y0) * width + start - x0;
                int s = offset + (y - top) * stride;
                int repeated = stride == 1 ? strips.alphaByte(s) : -1;
                if (repeated == 0) continue;
                if (repeated == 255 && constant && rgba[3] == 1 && mask == null) {
                    solid(dst, rgba, 0, start, y, end, y + 1);
                    continue;
                }
                double dx = t.xy(i) * (y + 0.5) + t.tx[i], dy = t.yy(i) * (y + 0.5) + t.ty[i];
                s += start - strips.left(k);
                for (int x = start; x < end; x++, p++, s++) {
                    int value = repeated < 0 ? strips.alphaByte(s) : repeated;
                    if (value == 0) continue;
                    float cov = value / 255f;
                    if (mask != null) cov *= mask[p];
                    if (cov == 0) continue;
                    int q = constant ? 0 : paint.index(t.xx(i) * (x + 0.5) + dx, t.yx(i) * (x + 0.5) + dy);
                    Blender.over(dst, p * 4, rgba, q, cov);
                }
            }
        }
    }

    /// Applies stem darkening before clipping an uncached grayscale outline.
    private void grayscaleGlyph(int i, int l, int a, int r, int b, float @Nullable [] mask) {
        t.strips.copy(t.first[i], t.last[i], l, a, r - l, b - a, coverage);
        var paint = t.paint[i];
        float[] rgba = paint.samples, dst = layers[layer];
        float size = t.glyphSize[i];
        boolean solid = rgba.length == 4;
        float strength = solid ? stemStrength(rgba, 0, size) : 0;
        int s = 0;
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            double dx = t.xy(i) * (y + 0.5) + t.tx[i], dy = t.yy(i) * (y + 0.5) + t.ty[i];
            for (int x = l; x < r; x++, p++, s++) {
                float cov = coverage[s];
                if (cov == 0 || mask != null && mask[p] == 0) continue;
                int q = solid ? 0 : paint.index(t.xx(i) * (x + 0.5) + dx, t.yx(i) * (x + 0.5) + dy);
                if (cov < 1) cov += (solid ? strength : stemStrength(rgba, q, size)) * cov * (1 - cov);
                Blender.over(dst, p * 4, rgba, q, mask == null ? cov : cov * mask[p]);
            }
        }
    }

    /// Includes one neighboring tap per side of a clipped, horizontally oversampled glyph.
    private void lcdGlyph(int i, int l, int a, int r, int b, float @Nullable [] mask) {
        int stride = (r - l) * 3 + 2, length = stride * (b - a);
        if (subpixels.length < length) subpixels = new float[Math.max(length, subpixels.length * 2)];
        t.strips.copy(t.first[i], t.last[i], l * 3 - 1, a, stride, b - a, subpixels);
        float[] ink = t.paint[i].samples, dst = layers[layer];
        float strength = stemStrength(ink, 0, t.glyphSize[i]);
        boolean rgb = t.order == SubpixelLayout.RGB_HORIZONTAL;
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            int s = (y - a) * stride + 1;
            for (int x = l; x < r; x++, p++, s += 3) {
                float clipCoverage = mask == null ? 1 : mask[p];
                if (clipCoverage == 0) continue;
                if (dst[p * 4 + 3] == 1) {
                    for (int channel = 0; channel < 3; channel++) {
                        int tap = s + (rgb ? channel : 2 - channel);
                        float amount = t.resolvedLcd[i] ? subpixels[tap] * clipCoverage
                                : SubpixelLayout.filter(subpixels, tap) * (clipCoverage / 255);
                        int offset = p * 4 + channel;
                        dst[offset] += (ink[channel] - dst[offset] * ink[3]) * amount;
                    }
                } else {
                    // Earlier layers can erase an opaque background. Recover scalar coverage before blending.
                    float cov = (subpixels[s] + subpixels[s + 1] + subpixels[s + 2]) / 3;
                    if (cov == 0) continue;
                    if (cov < 1) cov += strength * cov * (1 - cov);
                    Blender.over(dst, p * 4, ink, 0, cov * clipCoverage);
                }
            }
        }
    }

    /// Evaluates one command only over its intersection with the active clip.
    private void draw(int i) {
        int tag = t.kind(i), k = clip*4;
        int l = Math.max(bounds[k], t.left[i]), r = Math.min(bounds[k+2], t.right[i]);
        int a = Math.max(bounds[k+1], t.top[i]), b = Math.min(bounds[k+3], t.bottom[i]);
        float @Nullable [] mask = unmasked[clip] ? null : masks[clip];
        boolean clipping = tag == CLIP;
        if (clipping) {
            clip++;
            ensure();
            bounds[k+4] = l;
            bounds[k+5] = a;
            // A collapsed transform can still have a nonempty rounded pixel box.
            bounds[k+6] = t.scale[i] == 0 ? l : r;
            bounds[k+7] = b;
            unmasked[clip] = true;
            if (l >= r || a >= b || t.scale[i] == 0) return;
            if (mask == null && t.first[i] < 0 && l == x0 && a == y0 && r == x0 + width && b == y0 + height
                    && t.interior(i, l, a, r, b)) return;
            unmasked[clip] = false;
            if (masks[clip] == null || masks[clip].length < pixels) masks[clip] = new float[pixels];
            else Arrays.fill(masks[clip], 0, pixels, 0);
        } else if (l >= r || a >= b || t.scale[i] == 0) return;
        if (tag == GLYPHS) {
            glyphs(i, l, a, r, b, mask);
            return;
        }
        if (tag == VECTOR) {
            if (t.has(i, LCD)) lcdGlyph(i, l, a, r, b, mask);
            else if (t.glyphSize[i] > 0) grayscaleGlyph(i, l, a, r, b, mask);
            else vector(i, l, a, r, b, mask);
            return;
        }
        boolean vector = t.first[i] >= 0;
        if (!vector && (tag == BOX || tag == SHADOW && !t.has(i, INSET)) && t.interior(i, l, a, r, b)) {
            if (tag == BOX && t.border[i] == 0) fill(i, l, a, r, b, mask);
            return;
        }
        if (tag == BOX && !vector && r - l >= 8) {
            boxRows(i, l, a, r, b, mask);
            return;
        }
        if (vector) t.coverageSource(i).copy(t.first[i], t.last[i], x0, y0, width, height, coverage);
        if (tag == IMAGE) {
            sampler.bind(t, i);
            if (!vector && mask == null && sampler.draw(t, i, l, a, r - l, b - a, layers[layer],
                    4 * ((a - y0) * width + l - x0), width * 4)) return;
        }
        if (tag == SHADOW) {
            int offset = t.payload[i];
            shadowX = t.effects[offset];
            shadowY = t.effects[offset + 1];
            float spread = t.effects[offset + 3];
            inner = t.has(i, INSET);
            shadow.prepare(t.w[i], t.h[i], t.tl[i], t.tr[i], t.br[i], t.bl[i],
                    inner ? -spread : spread, t.effects[offset + 2] * 0.5, t.scale[i]);
        }
        float[] dst = layers[layer];
        for (int y = a; y < b; y++) {
            int p = (y-y0)*width+l-x0;
            double px = t.xy(i)*(y+0.5)+t.tx[i], py = t.yy(i)*(y+0.5)+t.ty[i];
            for (int x = l; x < r; x++, p++) {
                float clipCoverage = mask == null ? 1 : mask[p];
                if (clipCoverage == 0) continue;
                double lx = t.xx(i)*(x+0.5)+px, ly = t.yx(i)*(x+0.5)+py;
                double u = lx-t.x[i], v = ly-t.y[i];
                float cov = vector ? coverage[p] : box(i, u, v);
                if (tag == SHADOW) cov = shadow(u, v, cov);
                cov *= clipCoverage;
                if (cov <= 0) continue;
                if (clipping) {
                    masks[clip][p] = cov;
                } else if (tag == IMAGE) {
                    sampler.image(u, v, t.w[i], t.h[i]);
                    Blender.over(dst, p*4, sampler.result, 0, cov*t.opacity[i]);
                } else {
                    var brush = t.paint[i];
                    Blender.over(dst, p*4, brush.samples, brush.index(lx, ly), cov);
                }
            }
        }
    }

    /// Encodes additive excess separately from the associated contribution.
    private static byte encodePremul(float premul, float alpha) {
        if (alpha == 1 || alpha == 0) return (byte) Color.linearToSRGB8(premul);
        if (premul <= alpha) return (byte) Color.linearToPremultipliedSRGB8(premul / alpha, alpha);
        return (byte) Math.round(Math.min(1f, alpha + Color.linearToSRGB(premul - alpha)) * 255);
    }

    /// Quantizes a linear channel, saturating out-of-gamut output.
    private static byte linear(float v) {
        return (byte) Math.round(Math.clamp(v, 0f, 1f) * 255);
    }

    /// Encodes one opaque row without consulting the alpha plane.
    private void opaqueRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            row[i] = srgb ? (byte) Color.linearToSRGB8(data[p + red]) : linear(data[p + red]);
            row[i + 1] = srgb ? (byte) Color.linearToSRGB8(data[p + 1]) : linear(data[p + 1]);
            row[i + 2] = srgb ? (byte) Color.linearToSRGB8(data[p + blue]) : linear(data[p + blue]);
            row[i + 3] = (byte) 255;
        }
    }

    /// Preserves premultiplication in the target transfer space.
    private void associatedRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        if (!srgb) {
            for (int i = 0; i < bytes; i += 4, p += 4) {
                row[i] = linear(data[p + red]);
                row[i + 1] = linear(data[p + 1]);
                row[i + 2] = linear(data[p + blue]);
                row[i + 3] = linear(data[p + 3]);
            }
            return;
        }
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float alpha = Math.clamp(data[p + 3], 0f, 1f);
            row[i] = encodePremul(data[p + red], alpha);
            row[i + 1] = encodePremul(data[p + 1], alpha);
            row[i + 2] = encodePremul(data[p + blue], alpha);
            row[i + 3] = (byte) Math.round(alpha * 255);
        }
    }

    /// Removes linear premultiplication before converting to the output color space.
    private void straightRow(float[] data, int p, int bytes, int red, boolean srgb) {
        int blue = 2 - red;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float alpha = Math.clamp(data[p + 3], 0f, 1f);
            float k = alpha == 0 ? 0 : 1 / alpha;
            float r = data[p + red] * k, g = data[p + 1] * k, b = data[p + blue] * k;
            row[i] = srgb ? (byte) Color.linearToSRGB8(r) : linear(r);
            row[i + 1] = srgb ? (byte) Color.linearToSRGB8(g) : linear(g);
            row[i + 2] = srgb ? (byte) Color.linearToSRGB8(b) : linear(b);
            row[i + 3] = (byte) Math.round(alpha * 255);
        }
    }

    /// Encodes the requested number of 4-byte pixels in the target layout.
    private void encodeRow(TileOutput target, float[] data, int p, int bytes) {
        if (target.needsColorResolve) {
            managedRow8(target, data, p, bytes);
            return;
        }
        switch (target.alpha) {
            case OPAQUE -> opaqueRow(data, p, bytes, target.red, target.srgb);
            case PREMULTIPLIED -> associatedRow(data, p, bytes, target.red, target.srgb);
            case STRAIGHT -> straightRow(data, p, bytes, target.red, target.srgb);
        }
    }

    /// Encodes 4-byte rows through {@link ColorMapping} for wide-gamut, HDR, or bypass targets.
    private void managedRow8(TileOutput target, float[] data, int p, int bytes) {
        int red = target.red;
        int blue = 2 - red;
        boolean opaque = target.alpha == org.glavo.oruto.scene.resource.SceneAlphaMode.OPAQUE;
        boolean premul = target.alpha == org.glavo.oruto.scene.resource.SceneAlphaMode.PREMULTIPLIED;
        float headroom = target.targetHeadroom;
        float peak = target.contentPeak;
        float whiteNits = target.sdrWhiteNits;
        var mode = target.toneMapping;
        var policy = target.policy;
        var space = target.colorSpace;
        for (int i = 0; i < bytes; i += 4, p += 4) {
            float a = opaque ? 1f : Math.clamp(data[p + 3], 0f, 1f);
            float invA = (opaque || a == 1f) ? 1f : (a > 0f ? 1f / a : 0f);
            float r = data[p] * invA;
            float g = data[p + 1] * invA;
            float b = data[p + 2] * invA;
            ColorMapping.encodeExtendedLinearToTarget(r, g, b, space, headroom, peak, whiteNits,
                    mode, policy, rgbScratch, 0);
            float outR = rgbScratch[0], outG = rgbScratch[1], outB = rgbScratch[2];
            if (policy == ColorManagementPolicy.EXACT_BYPASS
                    && (space == ColorSpace.SRGB || space == ColorSpace.DISPLAY_P3)) {
                // Match GPU hardware *_SRGB render target OETF on bypassed 8-bit outputs.
                outR = Color.linearToSRGB(Math.clamp(outR, 0f, 1f));
                outG = Color.linearToSRGB(Math.clamp(outG, 0f, 1f));
                outB = Color.linearToSRGB(Math.clamp(outB, 0f, 1f));
            }
            if (premul && a < 1f) {
                outR *= a;
                outG *= a;
                outB *= a;
            }
            if (red == 0) {
                row[i] = linear(outR);
                row[i + 1] = linear(outG);
                row[i + 2] = linear(outB);
            } else {
                row[i] = linear(outB);
                row[i + 1] = linear(outG);
                row[i + 2] = linear(outR);
            }
            row[i + 3] = opaque ? (byte) 255 : (byte) Math.round(a * 255);
        }
    }

    /// Encodes IEEE 754 binary16 RGBA rows without clamping extended-range channels to [0, 1].
    private void encodeFloat16Row(TileOutput target, float[] data, int p, int bytes) {
        boolean opaque = target.alpha == org.glavo.oruto.scene.resource.SceneAlphaMode.OPAQUE;
        boolean premul = target.alpha == org.glavo.oruto.scene.resource.SceneAlphaMode.PREMULTIPLIED;
        float headroom = target.targetHeadroom;
        float peak = target.contentPeak;
        float whiteNits = target.sdrWhiteNits;
        var mode = target.toneMapping;
        var policy = target.policy;
        var space = target.colorSpace;
        for (int i = 0; i < bytes; i += 8, p += 4) {
            float a = opaque ? 1f : Math.clamp(data[p + 3], 0f, 1f);
            float invA = (opaque || a == 1f) ? 1f : (a > 0f ? 1f / a : 0f);
            float r = data[p] * invA;
            float g = data[p + 1] * invA;
            float b = data[p + 2] * invA;
            if (policy == ColorManagementPolicy.MANAGED || space != ColorSpace.EXTENDED_LINEAR_SRGB) {
                ColorMapping.encodeExtendedLinearToTarget(r, g, b, space, headroom, peak, whiteNits,
                        mode, policy, rgbScratch, 0);
                r = rgbScratch[0];
                g = rgbScratch[1];
                b = rgbScratch[2];
            }
            if (premul && a < 1f) {
                r *= a;
                g *= a;
                b *= a;
            }
            short hr = Float.floatToFloat16(r);
            short hg = Float.floatToFloat16(g);
            short hb = Float.floatToFloat16(b);
            short ha = Float.floatToFloat16(a);
            row[i] = (byte) hr;
            row[i + 1] = (byte) (hr >>> 8);
            row[i + 2] = (byte) hg;
            row[i + 3] = (byte) (hg >>> 8);
            row[i + 4] = (byte) hb;
            row[i + 5] = (byte) (hb >>> 8);
            row[i + 6] = (byte) ha;
            row[i + 7] = (byte) (ha >>> 8);
        }
    }

    /// Centered thresholds in units of one output code.
    private static final float @Unmodifiable [] BAYER4 = thresholds();

    /// Builds a zero-mean 4 by 4 Bayer matrix.
    private static float @Unmodifiable [] thresholds() {
        float[] matrix = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
        for (int i = 0; i < matrix.length; i++) matrix[i] = (matrix[i] + 0.5f) / 16 - 0.5f;
        return matrix;
    }

    /// Quantizes in the destination transfer space.
    private static int quantize(float linear, boolean srgb, int max, float dither) {
        float value = Math.clamp(linear, 0f, 1f);
        if (srgb) value = Color.linearToSRGB(value);
        return Math.clamp(Math.round(value * max + dither), 0, max);
    }

    /// Keeps dither phase anchored to the physical display across damage and tile boundaries.
    private void packedRow(TileOutput target, float[] data, int p, int x, int y, int bytes) {
        for (int i = 0; i < bytes; x++, p += 4) {
            float d = target.dither ? BAYER4[((y & 3) << 2) | (x & 3)] : 0;
            if (target.format == ScenePixelFormat.RGB565 || target.format == ScenePixelFormat.RGB565_SWAPPED) {
                int packed = quantize(data[p], target.srgb, 31, d) << 11
                        | quantize(data[p + 1], target.srgb, 63, d) << 5
                        | quantize(data[p + 2], target.srgb, 31, d);
                if (target.format == ScenePixelFormat.RGB565_SWAPPED) {
                    row[i++] = (byte) (packed >>> 8);
                    row[i++] = (byte) packed;
                } else {
                    row[i++] = (byte) packed;
                    row[i++] = (byte) (packed >>> 8);
                }
            } else {
                float luma = 0.2126f * data[p] + 0.7152f * data[p + 1] + 0.0722f * data[p + 2];
                row[i++] = (byte) quantize(luma, target.srgb, 255, d);
            }
        }
    }

    /// Copies only the central output rectangle to the borrowed strided target.
    private void write(TileOutput target, int x, int y, int w, int h) {
        if (!target.format.hasAlpha() && target.damage != null && target.damage.size() > 1) {
            for (var clip : target.damage.rects()) {
                int l = Math.max(x, clip.x()), a = Math.max(y, clip.y());
                int r = Math.min(x + w, clip.right()), b = Math.min(y + h, clip.bottom());
                if (l < r && a < b) writeRect(target, l, a, r - l, b - a);
            }
        } else writeRect(target, x, y, w, h);
    }

    /// Encodes one contiguous portion of the central output.
    private void writeRect(TileOutput target, int x, int y, int w, int h) {
        if (target.rotation != SurfaceRotation.DEGREES_0) {
            writeRotatedRect(target, x, y, w, h);
            return;
        }
        int bpp = target.format.bytesPerPixel();
        int end = Math.min(x + w, target.right);
        x = Math.max(x, target.left);
        if (end <= x) return;
        int bytes = (end - x) * bpp;
        if (row.length < bytes) row = new byte[bytes];
        var data = layers[0];
        for (int j = Math.max(y, target.top); j < Math.min(y + h, target.bottom); j++) {
            int p = 4 * ((j - y0) * width + x - x0);
            if (bpp == 8) encodeFloat16Row(target, data, p, bytes);
            else if (bpp == 4) encodeRow(target, data, p, bytes);
            else packedRow(target, data, p, x, j, bytes);
            MemorySegment.copy(row, 0, target.storage, JAVA_BYTE, target.offset + (long) j * target.stride + (long) x * bpp, bytes);
        }
    }

    /// Transposes or flips a rendered tile inside L1-resident scratch storage before copying scanout rows.
    private void writeRotatedRect(TileOutput target, int x, int y, int w, int h) {
        int bpp = target.format.bytesPerPixel();
        int startX = Math.max(x, target.left);
        int endX = Math.min(x + w, target.right);
        int startY = Math.max(y, target.top);
        int endY = Math.min(y + h, target.bottom);
        if (endX <= startX || endY <= startY) return;
        int rw = endX - startX;
        int rh = endY - startY;
        int rowBytes = rw * bpp;
        if (row.length < rowBytes) row = new byte[rowBytes];
        int totalBytes = rowBytes * rh;
        if (rotatedTile.length < totalBytes) rotatedTile = new byte[totalBytes];
        var data = layers[0];
        var rot = target.rotation;
        int scanRowBytes;
        int scanRows;
        int scanX;
        int scanY;
        switch (rot) {
            case DEGREES_90 -> {
                scanRowBytes = rh * bpp;
                scanRows = rw;
                scanX = target.height - endY;
                scanY = startX;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, startX, j, rowBytes, bpp);
                    int dstColByte = (endY - 1 - j) * bpp;
                    copyColumn(row, rotatedTile, rw, bpp, scanRowBytes, dstColByte, false);
                }
            }
            case DEGREES_180 -> {
                scanRowBytes = rowBytes;
                scanRows = rh;
                scanX = target.width - endX;
                scanY = target.height - endY;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, startX, j, rowBytes, bpp);
                    int dstRowOffset = (endY - 1 - j) * scanRowBytes;
                    copyReversedRow(row, rotatedTile, rw, bpp, dstRowOffset);
                }
            }
            case DEGREES_270 -> {
                scanRowBytes = rh * bpp;
                scanRows = rw;
                scanX = startY;
                scanY = target.width - endX;
                for (int j = startY; j < endY; j++) {
                    encodeOutputRow(target, data, startX, j, rowBytes, bpp);
                    int dstColByte = (j - startY) * bpp;
                    copyColumn(row, rotatedTile, rw, bpp, scanRowBytes, dstColByte, true);
                }
            }
            default -> throw new AssertionError(rot);
        }
        long base = target.offset + (long) scanY * target.stride + (long) scanX * bpp;
        for (int r = 0; r < scanRows; r++) {
            MemorySegment.copy(rotatedTile, r * scanRowBytes, target.storage, JAVA_BYTE,
                    base + (long) r * target.stride, scanRowBytes);
        }
    }

    /// Encodes one rendered scanline segment into {@link #row}.
    private void encodeOutputRow(TileOutput target, float[] data, int x, int y, int bytes, int bpp) {
        int p = 4 * ((y - y0) * width + x - x0);
        if (bpp == 8) encodeFloat16Row(target, data, p, bytes);
        else if (bpp == 4) encodeRow(target, data, p, bytes);
        else packedRow(target, data, p, x, y, bytes);
    }

    /// Scatters one encoded horizontal row into a transposed column of the L1 tile buffer.
    private static void copyColumn(byte[] src, byte[] dst, int pixels, int bpp,
                                   int dstStride, int dstColByte, boolean reverseRows) {
        if (bpp == 4) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 2;
                int d = (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte;
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
                dst[d + 2] = src[s + 2];
                dst[d + 3] = src[s + 3];
            }
        } else if (bpp == 2) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 1;
                int d = (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte;
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
            }
        } else if (bpp == 1) {
            for (int k = 0; k < pixels; k++) {
                dst[(reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte] = src[k];
            }
        } else {
            for (int k = 0; k < pixels; k++) {
                System.arraycopy(src, k * bpp, dst, (reverseRows ? pixels - 1 - k : k) * dstStride + dstColByte, bpp);
            }
        }
    }

    /// Reverses one encoded row horizontally into the rotated L1 tile buffer.
    private static void copyReversedRow(byte[] src, byte[] dst, int pixels, int bpp, int dstRowOffset) {
        if (bpp == 4) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 2;
                int d = dstRowOffset + ((pixels - 1 - k) << 2);
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
                dst[d + 2] = src[s + 2];
                dst[d + 3] = src[s + 3];
            }
        } else if (bpp == 2) {
            for (int k = 0; k < pixels; k++) {
                int s = k << 1;
                int d = dstRowOffset + ((pixels - 1 - k) << 1);
                dst[d] = src[s];
                dst[d + 1] = src[s + 1];
            }
        } else if (bpp == 1) {
            for (int k = 0; k < pixels; k++) {
                dst[dstRowOffset + (pixels - 1 - k)] = src[k];
            }
        } else {
            for (int k = 0; k < pixels; k++) {
                System.arraycopy(src, k * bpp, dst, dstRowOffset + (pixels - 1 - k) * bpp, bpp);
            }
        }
    }
}
