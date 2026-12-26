package org.glavo.oruto.base.resource;

import org.glavo.oruto.base.geometry.Rect;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, already positioned glyphs in a single font face.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GlyphRun {
    /// Referenced font face.
    private final FontResourceId fontId;
    /// Font size in local units.
    private final float fontSize;
    /// Shared orientation.
    private final GlyphOrientation orientation;
    /// Font-local glyph indices.
    private final int @Unmodifiable [] glyphIds;
    /// Horizontal positions.
    private final float @Unmodifiable [] xOffsets;
    /// Vertical positions.
    private final float @Unmodifiable [] yOffsets;
    /// Conservative local bounds.
    private final Rect bounds;

    /// Whether the rasterizer must embolden outlines.
    private final boolean syntheticBold;
    private final boolean verticalLayout;

    /// True for glyphs in a vertical column, including unrotated ideographs.
    public boolean verticalLayout() { return verticalLayout; }
    /// Horizontal displacement per unit of ascent.
    private final float syntheticObliqueSkew;

    /// Whether the rasterizer must embolden outlines.
    public boolean syntheticBold() { return syntheticBold; }

    /// Horizontal displacement per unit of ascent.
    public float syntheticObliqueSkew() { return syntheticObliqueSkew; }

    /// Normalized design position.
    private final VariationCoordinates variations;

    /// Coordinates shared by every glyph in this run.
    public VariationCoordinates variations() { return variations; }

    /// Snapshots caller-owned arrays and validates all positions.
    private GlyphRun(FontResourceId fontId, float fontSize, GlyphOrientation orientation,
                     int[] glyphIds, float[] xOffsets, float[] yOffsets, Rect bounds, VariationCoordinates variations,
                     boolean syntheticBold, float syntheticObliqueSkew, boolean verticalLayout) {
        this.verticalLayout = verticalLayout;
        if (!Float.isFinite(syntheticObliqueSkew)) throw new IllegalArgumentException("Invalid synthetic skew");
        this.syntheticBold = syntheticBold;
        this.syntheticObliqueSkew = syntheticObliqueSkew;
        this.variations = Objects.requireNonNull(variations);
        if (!Float.isFinite(fontSize) || fontSize <= 0) {
            throw new IllegalArgumentException("Invalid font size");
        }
        if (glyphIds.length != xOffsets.length || glyphIds.length != yOffsets.length) {
            throw new IllegalArgumentException("Glyph and offset counts differ");
        }
        this.fontId = Objects.requireNonNull(fontId);
        this.fontSize = fontSize;
        this.orientation = Objects.requireNonNull(orientation);
        this.bounds = Objects.requireNonNull(bounds);
        this.glyphIds = glyphIds.clone();
        this.xOffsets = xOffsets.clone();
        this.yOffsets = yOffsets.clone();
        for (int i = 0; i < glyphIds.length; i++) {
            if (!Float.isFinite(this.xOffsets[i]) || !Float.isFinite(this.yOffsets[i])) {
                throw new IllegalArgumentException("Nonfinite glyph position");
            }
        }
    }

    /// Copies equally sized arrays, including empty runs.
    public static GlyphRun of(FontResourceId fontId, float fontSize, GlyphOrientation orientation,
                              int[] glyphIds, float[] xOffsets, float[] yOffsets, Rect bounds) {
        return of(fontId, fontSize, orientation, glyphIds, xOffsets, yOffsets, bounds, VariationCoordinates.DEFAULT);
    }

    /// Copies positioned glyphs from one design instance.
    public static GlyphRun of(FontResourceId fontId, float fontSize, GlyphOrientation orientation,
                              int[] glyphIds, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations) {
        return of(fontId, fontSize, orientation, glyphIds, xOffsets, yOffsets, bounds, variations, false, 0);
    }

    /// Copies positioned glyphs with the requested synthetic styling.
    public static GlyphRun of(FontResourceId fontId, float fontSize, GlyphOrientation orientation,
                              int[] glyphIds, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations, boolean syntheticBold, float syntheticObliqueSkew) {
        return of(fontId, fontSize, orientation, glyphIds, xOffsets, yOffsets, bounds, variations,
                syntheticBold, syntheticObliqueSkew, false);
    }

    /// Records writing direction independently of the rotation of individual glyphs.
    public static GlyphRun of(FontResourceId fontId, float fontSize, GlyphOrientation orientation,
                              int[] glyphIds, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations, boolean syntheticBold, float syntheticObliqueSkew,
                              boolean verticalLayout) {
        return new GlyphRun(fontId, fontSize, orientation, glyphIds, xOffsets, yOffsets, bounds, variations,
                syntheticBold, syntheticObliqueSkew, verticalLayout);
    }

    /// Creates a horizontal run.
    public static GlyphRun of(FontResourceId fontId, float fontSize, int[] glyphIds,
                              float[] xOffsets, float[] yOffsets, Rect bounds) {
        return of(fontId, fontSize, GlyphOrientation.HORIZONTAL_0, glyphIds, xOffsets, yOffsets, bounds);
    }

    /// Referenced font face.
    public FontResourceId fontId() {
        return fontId;
    }

    /// Font size in local units.
    public float fontSize() {
        return fontSize;
    }

    /// Shared orientation.
    public GlyphOrientation orientation() {
        return orientation;
    }

    /// Conservative local bounds.
    public Rect bounds() {
        return bounds;
    }

    /// Number of positioned glyphs.
    public int glyphCount() {
        return glyphIds.length;
    }

    /// Whether no glyphs are present.
    public boolean isEmpty() {
        return glyphIds.length == 0;
    }

    /// Font-local glyph indices.
    public int glyphId(int index) {
        return glyphIds[index];
    }

    /// Horizontal positions.
    public float xOffset(int index) {
        return xOffsets[index];
    }

    /// Vertical positions.
    public float yOffset(int index) {
        return yOffsets[index];
    }

    /// Compares font, positions, orientation and bounds by value.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof GlyphRun run && fontId.equals(run.fontId)
                && verticalLayout == run.verticalLayout && syntheticBold == run.syntheticBold && Float.compare(syntheticObliqueSkew, run.syntheticObliqueSkew) == 0
                && variations.equals(run.variations) && fontSize == run.fontSize && orientation == run.orientation && bounds.equals(run.bounds)
                && Arrays.equals(glyphIds, run.glyphIds) && Arrays.equals(xOffsets, run.xOffsets)
                && Arrays.equals(yOffsets, run.yOffsets);
    }

    /// Hashes the same values used by equality.
    @Override
    public int hashCode() {
        int hash = fontId.hashCode();
        hash = 31 * hash + Float.hashCode(fontSize);
        hash = 31 * hash + orientation.hashCode();
        hash = 31 * hash + bounds.hashCode();
        hash = 31 * hash + variations.hashCode();
        hash = 31 * hash + Boolean.hashCode(syntheticBold);
        hash = 31 * hash + Float.hashCode(syntheticObliqueSkew);
        hash = 31 * hash + Boolean.hashCode(verticalLayout);
        hash = 31 * hash + Arrays.hashCode(glyphIds);
        hash = 31 * hash + Arrays.hashCode(xOffsets);
        return 31 * hash + Arrays.hashCode(yOffsets);
    }

    /// Describes the run without dumping its arrays.
    @Override
    public String toString() {
        return "GlyphRun[fontId=" + fontId + ", fontSize=" + fontSize + ", orientation=" + orientation
                + ", glyphCount=" + glyphCount() + ", bounds=" + bounds + "]";
    }
}
