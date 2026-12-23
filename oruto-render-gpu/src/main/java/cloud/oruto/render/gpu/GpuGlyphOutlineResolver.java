package cloud.oruto.render.gpu;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.scene.PathSink;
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
}
