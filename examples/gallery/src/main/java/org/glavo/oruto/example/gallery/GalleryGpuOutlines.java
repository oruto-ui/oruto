package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.render.cpu.GlyphOutlineResolver;
import org.glavo.oruto.render.gpu.GpuGlyphOutlineResolver;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Keeps the normalized variation instance identical on the CPU and GPU.
@NotNullByDefault
record GalleryGpuOutlines(GlyphOutlineResolver source) implements GpuGlyphOutlineResolver {
    /// Supplies the physical alignment zones of the selected face.
    @Override public void beginHinting(FontResourceId id, float ppem, float baseline,
                                       GlyphBlueZones lines) {
        source.beginHinting(id, ppem, baseline, lines);
    }

    /// Emits a default design.
    @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
        return source.emitOutline(id, glyph, size, sink);
    }

    /// Emits the design selected during shaping.
    @Override public boolean emitOutline(FontResourceId id, int glyph, float size,
                                         VariationCoordinates coordinates, PathSink sink) {
        return source.emitOutline(id, glyph, size, coordinates, sink);
    }
}
