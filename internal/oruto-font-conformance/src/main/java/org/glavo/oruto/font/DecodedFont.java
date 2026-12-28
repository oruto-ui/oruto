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

    /// Returns the component that supplies the unscaled horizontal origin.
    public static int horizontalMetricSource(FontFace font, int glyph) {
        return font.horizontalMetricSource(glyph);
    }

    /// Returns the horizontal offset translating Oruto's unscaled TrueType origin to FreeType's left phantom point.
    public static int unscaledOriginShift(FontFace font, int glyph) {
        return font.unscaledOriginShift(glyph);
    }

    /// Returns HVAR and gvar horizontal advance deltas in design units, or null when either table is inactive.
    public static int @org.jetbrains.annotations.Nullable [] hvarAndGvarAdvanceDeltas(FontFace font, int glyph) {
        return font.hvarAndGvarAdvanceDeltas(glyph);
    }

    /// Whether the last emitted outline already applied the left phantom point origin shift.
    public static boolean originApplied(GlyphOutlineScratch scratch) {
        return scratch.hintState != null && scratch.hintState.originApplied;
    }

    /// Returns the last top-level horizontal advance recorded in 26.6 pixels.
    public static int hintedHorizontalAdvance26Dot6(GlyphOutlineScratch scratch) {
        return scratch.hintState != null ? scratch.hintState.horizontalAdvance() : 0;
    }

    /// Scales font units to 26.6 pixels using a 16.16 fixed-point factor.
    public static int scaleFUnit(int value, int scale16Dot16) {
        return org.glavo.oruto.font.internal.hint.FixedMath.scaleFUnit(value, scale16Dot16);
    }

    /// Computes a 16.16 fixed-point ratio using TrueType rounding semantics.
    public static int divFix(int a, int b) {
        return org.glavo.oruto.font.internal.hint.FixedMath.divFix(a, b);
    }

    /// Identifies a closing point before the device grid merges nearby compact coordinates.
    public static boolean repeatsStart(GlyphOutlineScratch scratch) {
        return scratch.cff != null && scratch.cff.repeatsStart();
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

    /// Reports the first differing endpoint, point flag or coordinate beyond the parity threshold.
    public static String firstDifference(GlyphOutlineScratch scratch, org.lwjgl.util.freetype.FT_Outline outline) {
        if (scratch.contours != outline.n_contours() || scratch.points != outline.n_points())
            return " points=" + scratch.points + "/" + outline.n_points();
        var ends = outline.contours();
        for (int i = 0; i < scratch.contours; i++)
            if (ends.get(i) != scratch.endPts[i]) return " contour=" + i;
        var points = outline.points();
        var tags = outline.tags();
        for (int i = 0; i < scratch.points; i++) {
            var p = points.get(i);
            if ((tags.get(i) & 1) != (scratch.flags[i] & 1) || Math.abs(scratch.xs[i] - p.x()) > 2
                    || Math.abs(scratch.ys[i] - p.y()) > 2)
                return " point=" + i + " in 26.6 Oruto=(" + scratch.xs[i] + "," + scratch.ys[i]
                        + ") FreeType=(" + p.x() + "," + p.y() + ")";
        }
        return "";
    }

    /// Whether the native request completed without reverting to design geometry.
    public static boolean fitted(GlyphOutlineScratch scratch) {
        return scratch.hintState != null && scratch.hintState.fitted;
    }
}
