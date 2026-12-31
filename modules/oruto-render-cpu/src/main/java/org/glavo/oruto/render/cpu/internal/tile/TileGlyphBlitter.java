package org.glavo.oruto.render.cpu.internal.tile;

import java.util.Objects;
import org.glavo.oruto.render.cpu.internal.sdf.SDF;
import org.glavo.oruto.scene.SubpixelLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.render.cpu.internal.tile.CommandTable.LCD;

/// Composites cached and uncached grayscale and horizontal RGB/BGR LCD subpixel glyph masks
/// with stem darkening.
@NotNullByDefault
final class TileGlyphBlitter {
    /// Horizontally oversampled LCD coverage scratch buffer.
    private float[] subpixels = new float[0];

    /// Scales stem darkening by unassociated paint luminance and device size.
    private static float stemStrength(float[] rgba, int q, float size) {
        float luminance = (rgba[q] * 0.2126f + rgba[q + 1] * 0.7152f + rgba[q + 2] * 0.0722f)
                / Math.max(1e-8f, rgba[q + 3]);
        return 0.32f * SDF.cover((luminance - 0.35f) / 0.65f) * SDF.cover((48 - size) / 32);
    }

    /// Blends occupied cached glyph mask rectangles, preserving glyph order and local paint coordinates.
    void blitCached(Commands t, float[] dst, int x0, int y0, int width,
                    int i, int l, int a, int r, int b, float @Nullable [] clipMask) {
        var cache = Objects.requireNonNull(t.glyphs);
        var paint = Objects.requireNonNull(t.paint[i]);
        float[] ink = paint.samples;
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

    /// Applies stem darkening before clipping an uncached grayscale glyph outline.
    void blitGrayscale(Commands t, float[] dst, float[] coverage, int x0, int y0, int width,
                       int i, int l, int a, int r, int b, float @Nullable [] mask) {
        t.strips.copy(t.first[i], t.last[i], l, a, r - l, b - a, coverage);
        var paint = t.paint[i];
        float[] rgba = paint.samples;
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

    /// Includes one neighboring tap per side of a clipped, horizontally oversampled LCD glyph.
    void blitLcd(Commands t, float[] dst, int x0, int y0, int width,
                 int i, int l, int a, int r, int b, float @Nullable [] mask) {
        int stride = (r - l) * 3 + 2, length = stride * (b - a);
        if (subpixels.length < length) subpixels = new float[Math.max(length, subpixels.length * 2)];
        t.strips.copy(t.first[i], t.last[i], l * 3 - 1, a, stride, b - a, subpixels);
        float[] ink = t.paint[i].samples;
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
                    float cov = (subpixels[s] + subpixels[s + 1] + subpixels[s + 2]) / 3;
                    if (cov == 0) continue;
                    if (cov < 1) cov += strength * cov * (1 - cov);
                    Blender.over(dst, p * 4, ink, 0, cov * clipCoverage);
                }
            }
        }
    }
}
