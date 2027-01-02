package org.glavo.oruto.render.cpu.internal.tile;

import java.util.Arrays;
import org.glavo.oruto.render.cpu.internal.sdf.BrushEvaluator;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.*;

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
    /// Analytical rounded-rect, border, and shadow rasterizer.
    private final TileSDFRasterizer sdf = new TileSDFRasterizer();
    /// Optical glass backdrop blur and convex lens stage.
    private final TileGlassStage glassStage = new TileGlassStage();
    /// Grayscale and LCD subpixel glyph compositor.
    private final TileGlyphBlitter glyphBlitter = new TileGlyphBlitter();
    /// Color-managed output encoding and rotated scanout writeback.
    private final TilePixelOutput pixelOutput = new TilePixelOutput();
    /// Tile-local layers, one linear RGBA plane per active level.
    private float[] @Nullable [] layers = new float[8][];
    /// Clip coverage stack.
    private float[] @Nullable [] masks = new float[8][];
    /// Full coverage is implicit for root planes and clips that contain the entire work area.
    private boolean[] unmasked = new boolean[8];
    /// Per-depth active rectangles.
    private int[] bounds = new int[32];
    /// Strip and blur workspaces.
    private float[] coverage = new float[1024], scratch = new float[0];
    /// Vertical box-filter sums for a complete RGBA row.
    private double[] sums = new double[0];
    /// Reusable per-worker scratch pyramid storage for large-radius layer backdrop blur.
    private final Blender.BlurWorkspace blurWorkspace = new Blender.BlurWorkspace();
    /// Current work rectangle including the optional blur halo.
    private int x0, y0, width, height, pixels, channels;
    /// Stack depths.
    private int layer, clip;
    /// Reusable per-pixel source for layer operators.
    private final float[] source = new float[4];

    /// Binds the frame structures populated before any tile is dispatched.
    TileCompositor(Commands commands, TileBins bins, BrushEvaluator background) {
        this.t = commands;
        this.bins = bins;
        this.background = background;
    }

    /// Grows and returns the tile-local scratch float buffer.
    float[] ensureScratch(int length) {
        if (scratch.length < length) scratch = new float[length];
        return scratch;
    }

    /// Composites a tile or its entire shared filtering rectangle.
    void render(TileOutput target, int x, int y) {
        int tile = y * bins.pitch + x;
        if (bins.backdrop.owner(tile) != tile) return;
        int w = bins.backdrop.width(tile), h = bins.backdrop.height(tile);
        if (target.rotation == SurfaceRotation.DEGREES_0
                && (target.format.hasAlpha() || (target.format.isSubByte() && !target.dither))
                && bins.backdrop.margin(tile) == 0 && !tileOverlapsUnmatchedHole(x * 32, y * 32, w, h)
                && uniform(target, tile, x * 32, y * 32, w, h)) {
            return;
        }
        renderTile(x * 32, y * 32, tile, w, h);
        pixelOutput.write(target, layers[0], x0, y0, width, x * 32, y * 32, w, h);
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
        pixelOutput.writeUniform(target, color, x, y, right, bottom);
        return true;
    }

    /// Drops the last borrowed source.
    void release() {
        sampler.clear();
    }

    /// Ensures storage at the current depth.
    private void ensure() {
        if (layer >= layers.length) layers = Arrays.copyOf(layers, layer * 2);
        if (clip >= masks.length) {
            masks = Arrays.copyOf(masks, clip * 2);
            unmasked = Arrays.copyOf(unmasked, clip * 2);
            bounds = Arrays.copyOf(bounds, clip * 8);
        }
        if (layers[layer] == null || layers[layer].length < channels) layers[layer] = new float[channels];
    }

    /// Starts an unclipped plane. A layer inherits the parent mask at composite time only.
    private void fullMask() {
        int p = clip * 4;
        bounds[p] = x0;
        bounds[p + 1] = y0;
        bounds[p + 2] = x0 + width;
        bounds[p + 3] = y0 + height;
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
        if (!bins.covered[tile]) {
            TileSDFRasterizer.solid(layers[0], x0, y0, width, background.samples, 0, x0, y0, x0 + width, y0 + height);
        }
        punchUnmatchedHoles(layers[0]);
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
                        if (t.radius[i] > Blender.FULL_RES_BLUR_MAX_RADIUS) {
                            Blender.blurDownsampled(blurWorkspace, layers[layer - 1], layers[layer],
                                    x0, y0, width, height, t.width, t.height, t.radius[i], false);
                        } else {
                            float[] blurScratch = ensureScratch(channels);
                            System.arraycopy(layers[layer - 1], 0, layers[layer], 0, channels);
                            if (sums.length < width * 4) sums = new double[width * 4];
                            Blender.blur(layers[layer], blurScratch, sums, width, height, t.radius[i]);
                        }
                    } else {
                        Arrays.fill(layers[layer], 0, channels, 0);
                    }
                }
                case END -> endLayer(t.first[i]);
                case HOLE_CLEAR -> punchHole(i);
                case GLASS -> drawGlass(i, entry, x, y, w, h);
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

    /// Returns whether a tile intersects any underlay hole not already emitted as a {@code HOLE_CLEAR} command.
    private boolean tileOverlapsUnmatchedHole(int tx, int ty, int tw, int th) {
        if (t.holeCount == 0) return false;
        int tx1 = tx + tw, ty1 = ty + th;
        for (int i = 0; i < t.holeCount; i++) {
            if (t.holeMatched[i]) continue;
            int o = i * 4;
            if (tx < t.holeCoords[o + 2] && tx1 > t.holeCoords[o]
                    && ty < t.holeCoords[o + 3] && ty1 > t.holeCoords[o + 1]) {
                return true;
            }
        }
        return false;
    }

    /// Punches transparent `alpha = 0` holes for unmatched underlay rects after background clearing.
    private void punchUnmatchedHoles(float[] dst) {
        if (t.holeCount == 0) return;
        for (int i = 0; i < t.holeCount; i++) {
            if (t.holeMatched[i]) continue;
            int o = i * 4;
            clearRect(dst, t.holeCoords[o], t.holeCoords[o + 1], t.holeCoords[o + 2], t.holeCoords[o + 3], null);
        }
    }

    /// Executes a {@code HOLE_CLEAR} command inside the active clip region.
    private void punchHole(int i) {
        int k = clip * 4;
        int l = Math.max(bounds[k], t.left[i]);
        int a = Math.max(bounds[k + 1], t.top[i]);
        int r = Math.min(bounds[k + 2], t.right[i]);
        int b = Math.min(bounds[k + 3], t.bottom[i]);
        clearRect(layers[layer], l, a, r, b, unmasked[clip] ? null : masks[clip]);
    }

    /// Clears destination RGBA channels to transparent black `(0, 0, 0, 0)` within the tile intersection.
    private void clearRect(float[] dst, int rx0, int ry0, int rx1, int ry1, float @Nullable [] mask) {
        int l = Math.max(x0, rx0);
        int a = Math.max(y0, ry0);
        int r = Math.min(x0 + width, rx1);
        int b = Math.min(y0 + height, ry1);
        if (l >= r || a >= b) return;
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + (l - x0);
            if (mask == null) {
                Arrays.fill(dst, p * 4, (p + (r - l)) * 4, 0f);
            } else {
                for (int x = l; x < r; x++, p++) {
                    float keep = 1f - mask[p];
                    int q = p * 4;
                    dst[q] *= keep;
                    dst[q + 1] *= keep;
                    dst[q + 2] *= keep;
                    dst[q + 3] *= keep;
                }
            }
        }
    }

    /// Dispatches one optical glass primitive over its clipped work area.
    private void drawGlass(int i, int entry, int outX, int outY, int outW, int outH) {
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
        glassStage.render(this, t, layers[layer], coverage, x0, y0, width, height, channels,
                i, l, a, r, b, unmasked[clip] ? null : masks[clip]);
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

    /// Consecutive full-tile tints share a conversion to four contiguous channel planes.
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
        float[] plane = ensureScratch(channels);
        float[] dst = layers[layer];
        for (int p = 0; p < 1024; p++) {
            plane[p] = dst[p * 4];
            plane[p + 1024] = dst[p * 4 + 1];
            plane[p + 2048] = dst[p * 4 + 2];
            plane[p + 3072] = dst[p * 4 + 3];
        }
        int last = first;
        for (int entry = first; entry != end; entry = bins.next[entry]) {
            Blender.tint(plane, t.paint[bins.index[entry]].samples);
            last = entry;
        }
        for (int p = 0; p < 1024; p++) {
            dst[p * 4] = plane[p];
            dst[p * 4 + 1] = plane[p + 1024];
            dst[p * 4 + 2] = plane[p + 2048];
            dst[p * 4 + 3] = plane[p + 3072];
        }
        return last;
    }

    /// Oriented edge function in device coordinates.
    private static double edge(float[] v, int a, int b, double x, double y) {
        return ((double) v[b] - v[a]) * (y - v[a + 1]) - ((double) v[b + 1] - v[a + 1]) * (x - v[a]);
    }

    /// Shared edges belong to the top or left triangle only.
    private static boolean inside(float[] v, int a, int b, double e) {
        return e > 0 || e == 0 && (v[b + 1] < v[a + 1] || v[b + 1] == v[a + 1] && v[b] > v[a]);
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
        double area = edge(v, a, b, v[c], v[c + 1]);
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
        double du = (double) v[b + 1] - v[c + 1], dw = (double) v[c + 1] - v[a + 1], dz = (double) v[a + 1] - v[b + 1];
        for (int y = top; y < bottom; y++) {
            double u = edge(v, b, c, l + 0.5, y + 0.5);
            double w = edge(v, c, a, l + 0.5, y + 0.5);
            double z = edge(v, a, b, l + 0.5, y + 0.5);
            int p = (y - y0) * width + l - x0;
            for (int x = l; x < r; x++, p++, u += du, w += dw, z += dz) {
                if (!inside(v, b, c, u) || !inside(v, c, a, w) || !inside(v, a, b, z)) continue;
                float cov = mask == null ? 1 : mask[p];
                if (cov == 0) continue;
                float f = (float) (u * inverse), g = (float) (w * inverse), h = 1 - f - g;
                if (textured) sampler.texture(f * v[a + 2] + g * v[b + 2] + h * v[c + 2], f * v[a + 3] + g * v[b + 3] + h * v[c + 3]);
                for (int j = 0; j < 4; j++) {
                    float color = f * v[a + 4 + j] + g * v[b + 4 + j] + h * v[c + 4 + j];
                    source[j] = textured ? color * sampler.result[j] : color;
                }
                Blender.layer(layers[layer], p * 4, source, 0, t.opacity[i], t.mode[i], cov);
            }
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
                    TileSDFRasterizer.solid(dst, x0, y0, width, rgba, 0, start, y, end, y + 1);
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

    /// Evaluates one command only over its intersection with the active clip.
    private void draw(int i) {
        int tag = t.kind(i), k = clip * 4;
        int l = Math.max(bounds[k], t.left[i]), r = Math.min(bounds[k + 2], t.right[i]);
        int a = Math.max(bounds[k + 1], t.top[i]), b = Math.min(bounds[k + 3], t.bottom[i]);
        float @Nullable [] mask = unmasked[clip] ? null : masks[clip];
        boolean clipping = tag == CLIP;
        if (clipping) {
            clip++;
            ensure();
            bounds[k + 4] = l;
            bounds[k + 5] = a;
            bounds[k + 6] = t.scale[i] == 0 ? l : r;
            bounds[k + 7] = b;
            unmasked[clip] = true;
            if (l >= r || a >= b || t.scale[i] == 0) return;
            if (mask == null && t.first[i] < 0 && l == x0 && a == y0 && r == x0 + width && b == y0 + height
                    && t.interior(i, l, a, r, b)) return;
            unmasked[clip] = false;
            if (masks[clip] == null || masks[clip].length < pixels) masks[clip] = new float[pixels];
            else Arrays.fill(masks[clip], 0, pixels, 0);
        } else if (l >= r || a >= b || t.scale[i] == 0) return;
        float[] dst = layers[layer];
        if (tag == GLYPHS) {
            glyphBlitter.blitCached(t, dst, x0, y0, width, i, l, a, r, b, mask);
            return;
        }
        if (tag == VECTOR) {
            if (t.has(i, LCD)) glyphBlitter.blitLcd(t, dst, x0, y0, width, i, l, a, r, b, mask);
            else if (t.glyphSize[i] > 0) glyphBlitter.blitGrayscale(t, dst, coverage, x0, y0, width, i, l, a, r, b, mask);
            else vector(i, l, a, r, b, mask);
            return;
        }
        boolean vector = t.first[i] >= 0;
        if (!vector && (tag == BOX || tag == SHADOW && !t.has(i, INSET)) && t.interior(i, l, a, r, b)) {
            if (tag == BOX && t.border[i] == 0) sdf.fill(t, dst, this, x0, y0, width, i, l, a, r, b, mask);
            return;
        }
        if (tag == BOX && !vector && r - l >= 8) {
            sdf.boxRows(t, dst, this, x0, y0, width, i, l, a, r, b, mask);
            return;
        }
        if (vector) t.coverageSource(i).copy(t.first[i], t.last[i], x0, y0, width, height, coverage);
        if (tag == IMAGE) {
            sampler.bind(t, i);
            if (!vector && mask == null && sampler.draw(t, i, l, a, r - l, b - a, dst,
                    4 * ((a - y0) * width + l - x0), width * 4)) return;
        }
        if (tag == SHADOW) {
            int offset = t.payload[i];
            sdf.prepareShadow(t, i, t.effects[offset], t.effects[offset + 1],
                    t.effects[offset + 3], t.has(i, INSET));
        }
        for (int y = a; y < b; y++) {
            int p = (y - y0) * width + l - x0;
            double px = t.xy(i) * (y + 0.5) + t.tx[i], py = t.yy(i) * (y + 0.5) + t.ty[i];
            for (int x = l; x < r; x++, p++) {
                float clipCoverage = mask == null ? 1 : mask[p];
                if (clipCoverage == 0) continue;
                double lx = t.xx(i) * (x + 0.5) + px, ly = t.yx(i) * (x + 0.5) + py;
                double u = lx - t.x[i], v = ly - t.y[i];
                float cov = vector ? coverage[p] : TileSDFRasterizer.box(t, i, u, v);
                if (tag == SHADOW) cov = sdf.shadowCoverage(u, v, cov);
                cov *= clipCoverage;
                if (cov <= 0) continue;
                if (clipping) {
                    masks[clip][p] = cov;
                } else if (tag == IMAGE) {
                    sampler.image(u, v, t.w[i], t.h[i]);
                    Blender.over(dst, p * 4, sampler.result, 0, cov * t.opacity[i]);
                } else {
                    var brush = t.paint[i];
                    Blender.over(dst, p * 4, brush.samples, brush.index(lx, ly), cov);
                }
            }
        }
    }
}
