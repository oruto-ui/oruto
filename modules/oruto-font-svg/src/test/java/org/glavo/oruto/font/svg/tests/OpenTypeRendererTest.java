package org.glavo.oruto.font.svg.tests;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.color.SVGGlyphDocument;
import org.glavo.oruto.font.svg.OpenTypeSvgGlyphRenderer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Checks resource-local SVG range selection.
@NotNullByDefault
final class OpenTypeRendererTest {
    /// Revisits one range with different sizes and IDs.
    @Test
    void sharedDocument() {
        var renderer = new OpenTypeSvgGlyphRenderer();
        var font = new FontResourceId(42);
        var xml = "<svg><rect id='glyph1' width='20' height='20'/><circle id='glyph2' r='20'/></svg>";
        var doc = new SVGGlyphDocument(1, 3, xml.getBytes(StandardCharsets.UTF_8));
        assertNotNull(renderer.render(font, doc, 1, 1000, 14, Color.BLACK, List.of()));
        assertNotNull(renderer.render(font, doc, 2, 1000, 20, Color.WHITE, List.of()));
        assertNull(renderer.render(font, doc, 3, 1000, 20, Color.WHITE, List.of()));
    }
}
