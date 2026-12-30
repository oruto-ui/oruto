package org.glavo.oruto.svg.tests;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.svg.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.svg.tests.SVG39ATest.*;

/// Checks glyph isolation, inherited transforms, palette fallback and design-unit placement.
@NotNullByDefault
final class OpenTypeSVGGlyphTest {
    /// A shared gradient and parent transform remain visible to the selected subtree.
    @Test void indexed() {
        byte[] xml = """
                <svg viewBox="0 0 1000 1000">
                  <defs><linearGradient id="g"><stop offset="0" stop-color="var(--color0)"/>
                    <stop offset="1" stop-color="var(--color0)"/></linearGradient></defs>
                  <g transform="translate(2 1)">
                    <rect id="glyph1" width="4" height="4" fill="url(#g)"/>
                    <rect id="glyph2" x="5" width="4" height="4" fill="var(--color1, #ff00aa)"/>
                  </g>
                </svg>
                """.getBytes(StandardCharsets.UTF_8);
        var index = new SVGDocument.OpenTypeGlyphs(xml, SVGParseOptions.DEFAULT);
        var options = SVGRenderOptions.DEFAULT.withPaletteColors(List.of(Color.WHITE));
        assertNull(index.glyph(3));
        for (int id = 1; id <= 2; id++) {
            var list = Objects.requireNonNull(index.glyph(id)).toGlyphDisplayList(2, options);
            var image = renderRGBA(Scene.of(1, new Size(24, 12), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list)));
            assertArrayEquals(id == 1 ? new int[]{255, 255, 255, 255} : new int[]{0, 0, 0, 255}, pixelAt(image, 24, 6, 4));
            assertArrayEquals(id == 2 ? new int[]{255, 0, 170, 255} : new int[]{0, 0, 0, 255}, pixelAt(image, 24, 16, 4));
        }
    }

    /// A single unindexed document uses its entire root.
    @Test void rootGlyph() {
        var xml = "<svg><rect width='8' height='8' fill='var(--color2, currentColor)'/></svg>";
        var doc = Objects.requireNonNull(SVGDocument.parseOpenTypeGlyph(xml.getBytes(StandardCharsets.UTF_8), 55));
        var list = doc.toGlyphDisplayList(1, SVGRenderOptions.DEFAULT.withCurrentColor(Color.WHITE));
        var image = renderRGBA(Scene.of(1, new Size(8, 8), 1, Color.BLACK, new DisplayListNode(1, Point.ZERO, list)));
        assertEquals(255, pixelAt(image, 8, 2, 2)[0]);
    }
}
