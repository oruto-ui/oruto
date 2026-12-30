package org.glavo.oruto.core.font;

import java.util.LinkedHashMap;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.color.SVGGlyphDocument;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.svg.SVGException;
import org.glavo.oruto.svg.SVGParseOptions;
import org.glavo.oruto.svg.SVGRenderOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Isolated OpenType SVG glyph renderer confining all optional {@code org.glavo.oruto.svg} linkage
/// to this single class so core callers never load SVG types unless the module is present at runtime.
@NotNullByDefault
final class OpenTypeSVGGlyphRenderer implements SVGGlyphRenderer {
    /// A range is unique within a font resource.
    @NotNullByDefault
    private record Range(FontResourceId font, int first) {}

    /// Bounded access-order index of parsed XML trees.
    private final LinkedHashMap<Range, SVGDocument.OpenTypeGlyphs> documents = new LinkedHashMap<>(16, .75f, true);

    /// Creates an empty document cache.
    private OpenTypeSVGGlyphRenderer() {}

    /// Eagerly probes optional SVG linkage before returning a new renderer instance.
    static SVGGlyphRenderer createIfAvailable() {
        // Trigger linkage eagerly so absent-classpath NoClassDefFoundError is caught during discovery.
        if (SVGParseOptions.DEFAULT == null) {
            throw new AssertionError("SVGParseOptions.DEFAULT must be non-null");
        }
        return new OpenTypeSVGGlyphRenderer();
    }

    /// Records only the selected glyph, leaving unsupported artwork to the catalog fallback.
    @Override
    public synchronized @Nullable DisplayList render(FontResourceId fontId, SVGGlyphDocument document,
            int glyphId, int unitsPerEm, float fontSize, Color foreground, @Unmodifiable List<Color> paletteColors) {
        try {
            var index = documents.computeIfAbsent(new Range(fontId, document.startGlyphId()),
                    ignored -> new SVGDocument.OpenTypeGlyphs(document.xmlUTF8(), SVGParseOptions.DEFAULT));
            if (documents.size() > 16) documents.pollFirstEntry();
            @Nullable var glyph = index.glyph(glyphId);
            return glyph == null ? null : glyph.toGlyphDisplayList(fontSize / unitsPerEm,
                    SVGRenderOptions.DEFAULT.withCurrentColor(foreground).withPaletteColors(paletteColors));
        } catch (SVGException unsupported) {
            return null;
        }
    }
}
