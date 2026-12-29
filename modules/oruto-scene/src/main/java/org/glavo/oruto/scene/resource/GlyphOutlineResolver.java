package org.glavo.oruto.scene.resource;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Supplies scaled glyph outlines at a local origin for software and GPU renderers.
@NotNullByDefault
@FunctionalInterface
public interface GlyphOutlineResolver {
    /// Reports every outline as missing.
    GlyphOutlineResolver EMPTY = (font, glyph, size, sink) -> false;

    /// Stable identity of the outlines and hinting data, or null to disable mask reuse.
    /// Renderers may retain this token. Replace it before changing a face under the same ID.
    /// Cacheable outlines and blue zones must be invariant under integer translations.
    default @Nullable Object glyphCacheKey() {
        return null;
    }

    /// Emits the outline synchronously and returns false when unavailable.
    boolean emitOutline(FontResourceId fontId, int glyphId, float fontSize, PathSink sink);

    /// Emits one normalized instance. Legacy resolvers draw the default design.
    default boolean emitOutline(FontResourceId fontId, int glyphId, float fontSize,
                                VariationCoordinates variations, PathSink sink) {
        return emitOutline(fontId, glyphId, fontSize, sink);
    }

    /// Whether the provider can scale unhinted points before curve decomposition.
    default boolean supportsUnhintedRasterOutlines() {
        return false;
    }

    /// Emits screen-oriented mask geometry in physical pixels without grid fitting.
    default boolean emitUnhintedRasterOutline(FontResourceId id, int glyph, float ppem,
                                              VariationCoordinates coords, PathSink sink) {
        return emitOutline(id, glyph, ppem, coords, sink);
    }

    /// Supplies blue zones in physical pixels before flattening.
    default void beginHinting(FontResourceId id, float ppem, float baseline, GlyphBlueZones lines) {
        lines.beginHinting(baseline, 0, 0);
    }

    /// Whether the face permits native grid fitting at this physical size.
    default boolean supportsNativeHinting(FontResourceId fontId, float ppem) {
        return false;
    }

    /// Emits a Y-down outline in physical pixels, with no additional scaling or auto-hinting.
    default boolean emitHintedOutline(FontResourceId fontId, int glyphId, float ppem,
                                      VariationCoordinates variations, PathSink sink) {
        return emitOutline(fontId, glyphId, ppem, variations, sink);
    }

    /// Whether light rendering uses the same device outline as native fitting.
    default boolean supportsNativeLightHinting(FontResourceId fontId) {
        return false;
    }

    /// Whether the provider can fit design outlines before flattening.
    default boolean supportsAutoLightHinting(FontResourceId fontId) {
        return false;
    }

    /// Emits a vertically fitted outline in physical pixels on an integer baseline.
    default boolean emitAutoLightOutline(FontResourceId fontId, int glyphId, float ppem,
                                         VariationCoordinates variations, PathSink sink) {
        return emitOutline(fontId, glyphId, ppem, variations, sink);
    }
}
