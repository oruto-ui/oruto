package org.glavo.oruto.scene.strips;

import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.geometry.PathFlattener;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.jetbrains.annotations.NotNullByDefault;

/// Selects the outline source and coordinate space for a monochrome glyph run.
@NotNullByDefault
public enum GlyphOutlineStrategy {
    /// Preserve the design outline.
    DESIGN,
    /// Fit the flattened design outline using the face's blue zones.
    AUTO,
    /// Use the native device outline on an integer baseline.
    NATIVE,
    /// Use the provider's light fitting on an integer baseline.
    LIGHT,
    /// Scale to physical pixels before flattening, preserving the fractional baseline.
    RASTER;

    /// Whether an upright run permits LCD coverage on a compatible target.
    public static boolean supportsLCD(GlyphRun run, SubpixelLayout layout, float displayScale, float ppem) {
        return !run.verticalLayout() && layout != SubpixelLayout.NONE && displayScale < 1.5f && ppem <= 32;
    }

    /// Preferred strategy for an upright run with the effective layout of the current draw.
    public static GlyphOutlineStrategy resolve(GlyphHintingMode mode, SubpixelLayout layout,
                                               float displayScale, float ppem) {
        if (mode.prefersNative(displayScale, ppem)) return NATIVE;
        if (mode.active(displayScale, ppem)) return AUTO;
        return ppem > 0 && ppem <= 128 ? RASTER.forLayout(layout) : DESIGN;
    }

    /// LCD masks need design geometry when no fitting is active.
    public GlyphOutlineStrategy forLayout(SubpixelLayout layout) {
        return this == RASTER && layout != SubpixelLayout.NONE ? DESIGN : this;
    }

    /// Resolves face capabilities for the transform's fitting and unhinted raster eligibility.
    public GlyphOutlineStrategy forFace(GlyphOutlineResolver resolver, GlyphRun run, float ppem,
                                        boolean canFit, boolean canRaster) {
        if (this == DESIGN) return DESIGN;
        if (this == RASTER) {
            return canRaster && run.syntheticObliqueSkew() == 0 && resolver.supportsUnhintedRasterOutlines()
                    ? RASTER : DESIGN;
        }
        if (!canFit || run.syntheticObliqueSkew() != 0) return AUTO;
        if (this == NATIVE ? resolver.supportsNativeHinting(run.fontId(), ppem)
                : resolver.supportsNativeLightHinting(run.fontId())) return NATIVE;
        return resolver.supportsAutoLightHinting(run.fontId()) ? LIGHT : AUTO;
    }

    /// Whether the outline uses a snapped device baseline.
    public boolean deviceFit() {
        return this == NATIVE || this == LIGHT;
    }

    /// Whether the outline is already scaled to physical pixels.
    public boolean physical() {
        return deviceFit() || this == RASTER;
    }

    /// Emits into a prepared flattener with the selected scale and baseline.
    public boolean emit(GlyphOutlineResolver resolver, GlyphRun run, int index, float ppem,
                        PathFlattener flat, boolean lcd) {
        var font = run.fontId();
        int glyph = run.glyphId(index);
        var variations = run.variations();
        return switch (this) {
            case DESIGN, AUTO -> resolver.emitOutline(font, glyph, run.fontSize(), variations, flat);
            case NATIVE -> resolver.emitHintedOutline(font, glyph, ppem, variations, flat.hintedGlyph(lcd));
            case LIGHT -> resolver.emitAutoLightOutline(font, glyph, ppem, variations, flat.hintedGlyph(lcd));
            case RASTER -> resolver.emitUnhintedRasterOutline(font, glyph, ppem, variations, flat.hintedGlyph(false));
        };
    }
}
