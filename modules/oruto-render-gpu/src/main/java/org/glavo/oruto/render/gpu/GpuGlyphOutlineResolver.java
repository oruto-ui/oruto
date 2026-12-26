package org.glavo.oruto.render.gpu;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Streams screen-oriented outlines in local coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GpuGlyphOutlineResolver {
    /// Skips all glyphs.
    GpuGlyphOutlineResolver EMPTY = (font, glyph, size, sink) -> false;

    /// Returns true when the sink received an outline.
    boolean emitOutline(FontResourceId fontId, int glyphId, float fontSize, PathSink sink);

    /// Emits one normalized instance. Legacy resolvers draw the default design.
    default boolean emitOutline(FontResourceId fontId, int glyphId, float fontSize,
                                VariationCoordinates variations, PathSink sink) {
        return emitOutline(fontId, glyphId, fontSize, sink);
    }
    /// Supplies blue zones in physical pixels before flattening.
    default void beginHinting(FontResourceId id, float ppem, float baseline,
                              org.glavo.oruto.scene.GlyphBlueZones lines) {
        lines.beginHinting(baseline, 0, 0);
    }

}
