package cloud.oruto.render.cpu;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Supplies scaled glyph outlines at a local origin.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface GlyphOutlineResolver {
    /// Reports every outline as missing.
    GlyphOutlineResolver EMPTY = (font, glyph, size, sink) -> false;

    /// Emits the outline synchronously and returns false when unavailable.
    boolean emitOutline(FontResourceId fontId, int glyphId, float fontSize, PathSink sink);
}
