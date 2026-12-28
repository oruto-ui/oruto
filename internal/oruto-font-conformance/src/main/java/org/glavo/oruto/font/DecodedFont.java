package org.glavo.oruto.font;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Classpath-only access to the same SFNT or TTC storage used by Oruto.
@NotNullByDefault
public final class DecodedFont {
    /// No instances.
    private DecodedFont() {}

    /// Retains the decoded collection for native readers.
    public static MemorySegment bytes(FontCollection fonts) {
        return fonts.data();
    }

    /// Compares explicit contour points before decomposition introduces implied midpoints.
    public static float pointDelta(GlyphOutlineScratch scratch, org.lwjgl.util.freetype.FT_Outline outline) {
        if (scratch.points != outline.n_points() || scratch.contours != outline.n_contours()) return Float.NaN;
        var points = outline.points();
        var ends = outline.contours();
        var tags = outline.tags();
        for (int i = 0; i < scratch.contours; i++)
            if (ends.get(i) != scratch.endPts[i]) return Float.NaN;
        float delta = 0;
        for (int i = 0; i < scratch.points; i++) {
            if ((tags.get(i) & 1) != (scratch.flags[i] & 1)) return Float.NaN;
            var p = points.get(i);
            delta = Math.max(delta, Math.max(Math.abs(scratch.xs[i] - p.x()), Math.abs(scratch.ys[i] - p.y())));
        }
        return delta / 64;
    }

    /// Whether the native request completed without reverting to design geometry.
    public static boolean fitted(GlyphOutlineScratch scratch) {
        return scratch.hintState != null && scratch.hintState.fitted;
    }
}
