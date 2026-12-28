package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/// Design-space stem widths and alignment zones for TrueType ideographs.
@NotNullByDefault
record CjkMetrics(int xWidth, int yWidth, @Nullable Zone top, @Nullable Zone bottom) implements LightMetrics {
    /// Reference height of dense and flat outlines at the same boundary.
    @NotNullByDefault
    record Zone(int fill, int flat) {}

    /// Measures the face at its current variation coordinates, independently of the requested size.
    static CjkMetrics measure(TrueType outlines, FontFace face, boolean ideographic) {
        int em = face.unitsPerEm();
        var s = new GlyphOutlineScratch();
        int x = 50 * em / 2048, y = x;
        int id = face.glyphId(ideographic ? 0x7530 : 'o');
        if (ideographic && id == 0) id = face.glyphId(0x56d7);
        if (load(outlines, id, s)) {
            var h = new LightHinter();
            x = h.standardWidth(s, em, true);
            y = h.standardWidth(s, em, false);
        }
        if (!ideographic) return new CjkMetrics(x, y, null, null);
        // FreeType's Han blue strings, separated into dense and flat samples.
        return new CjkMetrics(x, y,
                zone(outlines, face, s, true,
                        "\u4ed6\u4eec\u4f60\u4f86\u5011\u5230\u548c\u5730\u5bf9\u5c0d\u5c31\u5e2d\u6211\u65f6\u6642\u6703\u6765\u70ba\u80fd\u8230\u8aaa\u8bf4\u8fd9\u9019\u9f4a",
                        "\u519b\u540c\u5df2\u613f\u65e2\u661f\u662f\u666f\u6c11\u7167\u73b0\u73fe\u7406\u7528\u7f6e\u8981\u8ecd\u90a3\u914d\u91cc\u958b\u96f7\u9732\u9762\u987e"),
                zone(outlines, face, s, false,
                        "\u4e2a\u4e3a\u4eba\u4ed6\u4ee5\u4eec\u4f60\u4f86\u500b\u5011\u5230\u548c\u5927\u5bf9\u5c0d\u5c31\u6211\u65f6\u6642\u6709\u6765\u70ba\u8981\u8aaa\u8bf4",
                        "\u4e3b\u4e9b\u56e0\u5b83\u60f3\u610f\u7406\u751f\u7576\u770b\u7740\u7f6e\u8005\u81ea\u8457\u88e1\u8fc7\u8fd8\u8fdb\u9032\u904e\u9053\u9084\u91cc\u9762"));
    }

    /// Ignores absent or damaged reference glyphs.
    private static boolean load(TrueType outlines, int id, GlyphOutlineScratch s) {
        try {
            return id != 0 && outlines.loadDesign(id, s, true);
        } catch (FontException ignored) {
            return false;
        }
    }

    /// Collapses inverted boundaries and accepts a single available reference group.
    private static @Nullable Zone zone(TrueType outlines, FontFace face, GlyphOutlineScratch s,
                                      boolean top, String dense, String sparse) {
        int fill = median(outlines, face, s, top, dense);
        int flat = median(outlines, face, s, top, sparse);
        if (fill == Integer.MIN_VALUE) fill = flat;
        if (fill == Integer.MIN_VALUE) return null;
        if (flat == Integer.MIN_VALUE) flat = fill;
        if (top ? flat > fill : flat < fill) flat = fill = (flat + fill) / 2;
        return new Zone(fill, flat);
    }

    /// Measures extrema of the original control polygons before implicit points are inserted.
    private static int median(TrueType outlines, FontFace face, GlyphOutlineScratch s, boolean top, String sample) {
        int[] values = new int[sample.length()];
        int n = 0;
        for (int i = 0; i < sample.length(); i++) {
            if (!load(outlines, face.glyphId(sample.charAt(i)), s)) continue;
            float value = s.ys[0];
            for (int j = 1; j < s.points; j++) value = top ? Math.max(value, s.ys[j]) : Math.min(value, s.ys[j]);
            values[n++] = Math.round(value);
        }
        Arrays.sort(values, 0, n);
        return n == 0 ? Integer.MIN_VALUE : values[n / 2];
    }
}
