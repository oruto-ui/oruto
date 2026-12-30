package org.glavo.oruto.app.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.font.SVGGlyphRenderer;
import org.glavo.oruto.font.color.SVGGlyphDocument;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies OpenType SVG glyph rendering activates automatically when {@code org.glavo.oruto.svg} is present.
@NotNullByDefault
final class OpenTypeRendererTest {
    @Test
    void sharedDocumentVariablesCurrentColorEvictionAndInvalidXml() {
        var renderer = assertInstanceOf(SVGGlyphRenderer.class, SVGGlyphRenderer.createDefault());
        var font = new FontResourceId(42);
        var xml = "<svg>"
                + "<rect id='glyph1' width='20' height='20' fill='var(--color0, #00ff00)'/>"
                + "<circle id='glyph2' r='20' fill='currentColor'/>"
                + "</svg>";
        var doc = new SVGGlyphDocument(1, 3, xml.getBytes(StandardCharsets.UTF_8));

        assertNotNull(renderer.render(font, doc, 1, 1000, 14f, Color.BLACK, List.of(Color.srgb(1f, 0f, 0f))));
        assertNotNull(renderer.render(font, doc, 2, 1000, 20f, Color.WHITE, List.of()));
        assertNull(renderer.render(font, doc, 3, 1000, 20f, Color.WHITE, List.of()));

        // Exercise bounded 16-entry LRU cache eviction cleanly.
        for (int i = 0; i < 20; i++) {
            var otherFont = new FontResourceId(100 + i);
            assertNotNull(renderer.render(otherFont, doc, 1, 1000, 16f, Color.BLACK, List.of()));
        }

        // Invalid XML falls back gracefully to null.
        var broken = new SVGGlyphDocument(1, 1, "<svg><unclosed".getBytes(StandardCharsets.UTF_8));
        assertNull(renderer.render(new FontResourceId(999), broken, 1, 1000, 16f, Color.BLACK, List.of()));
    }
}
