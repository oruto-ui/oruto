package org.glavo.oruto.core.font;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.color.SVGGlyphDocument;
import org.glavo.oruto.scene.DisplayList;
import org.jetbrains.annotations.*;

/// Compiles OpenType SVG artwork in screen coordinates relative to a glyph origin.
@NotNullByDefault
@FunctionalInterface
public interface SVGGlyphRenderer {
    /// Returns null to fall back to bitmap strikes or the monochrome outline.
    @Nullable DisplayList render(FontResourceId fontId, SVGGlyphDocument document, int glyphId,
                                 int unitsPerEm, float fontSize, Color foreground, @Unmodifiable List<Color> paletteColors);
}
