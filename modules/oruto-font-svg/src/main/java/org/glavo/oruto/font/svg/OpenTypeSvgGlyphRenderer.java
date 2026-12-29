package org.glavo.oruto.font.svg;

import java.util.LinkedHashMap;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.font.SvgGlyphRenderer;
import org.glavo.oruto.font.color.SvgGlyphDocument;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.svg.SvgDocument;
import org.glavo.oruto.svg.SvgException;
import org.glavo.oruto.svg.SvgParseOptions;
import org.glavo.oruto.svg.SvgRenderOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shares parsed OpenType SVG documents across glyphs, sizes, and palettes in a font catalog.
@NotNullByDefault
public final class OpenTypeSvgGlyphRenderer implements SvgGlyphRenderer {
    /// A range is unique within a font resource.
    @NotNullByDefault
    private record Range(FontResourceId font, int first) {}

    /// Bounded access-order index of parsed XML trees.
    private final LinkedHashMap<Range, SvgDocument.OpenTypeGlyphs> documents = new LinkedHashMap<>(16, .75f, true);

    /// Creates an empty document cache.
    public OpenTypeSvgGlyphRenderer() {}

    /// Records only the selected glyph, leaving unsupported artwork to the catalog fallback.
    @Override
    public synchronized @Nullable DisplayList render(FontResourceId fontId, SvgGlyphDocument document,
            int glyphId, int unitsPerEm, float fontSize, Color foreground, @Unmodifiable List<Color> paletteColors) {
        try {
            var index = documents.computeIfAbsent(new Range(fontId, document.startGlyphId()),
                    ignored -> new SvgDocument.OpenTypeGlyphs(document.xmlUtf8(), SvgParseOptions.DEFAULT));
            if (documents.size() > 16) documents.pollFirstEntry();
            @Nullable var glyph = index.glyph(glyphId);
            return glyph == null ? null : glyph.toGlyphDisplayList(fontSize / unitsPerEm,
                    SvgRenderOptions.DEFAULT.withCurrentColor(foreground).withPaletteColors(paletteColors));
        } catch (SvgException unsupported) {
            return null;
        }
    }
}
