package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.geometry.PathFlattener;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

/// Device grid conversion and curve subdivision for hinted glyphs.
@NotNullByDefault
final class HintedGlyphPathTest {
    /// The pen phase is applied after rounding signed coordinates in the font's upward-positive grid.
    @Test void penPhase() {
        var flat = new PathFlattener();
        var edges = new ArrayList<float[]>();
        for (boolean nativeFit : new boolean[]{true, false}) {
            flat.begin(1, 0, .3, 0, 1, 2, .003f, false, (a, b, c, d) -> edges.add(new float[]{a, b, c, d}));
            var path = nativeFit ? flat.hintedGlyph(false) : flat;
            path.moveTo(-.01f, -.01f);
            path.lineTo(.01f, .01f);
            flat.finish();
        }
        assertEquals(2, edges.size());
        assertArrayEquals(new float[]{.3f - 1f / 64, 2, .3f, 2 + 1f / 64}, edges.get(0), 1e-6f);
        assertArrayEquals(new float[]{.29f, 1.99f, .31f, 2.01f}, edges.get(1), 1e-6f);
    }

    /// Implied TrueType midpoints retain a half grid step during overlap sampling.
    @Test void overlapMidpoint() {
        var flat = new PathFlattener();
        var edges = new ArrayList<float[]>();
        flat.begin(1, 0, 0, 0, 1, 0, .003f, false, (a, b, c, d) -> edges.add(new float[]{a, b, c, d}));
        var path = flat.hintedGlyph(false);
        path.overlappingContours();
        path.moveTo(-1f / 128, 1f / 128);
        path.lineTo(1, 1);
        flat.finish();
        assertArrayEquals(new float[]{-1f / 128, 1f / 128, 1, 1}, edges.getFirst());
    }

    /// Neither LCD sampling nor the next glyph inherits a grayscale overlap request.
    @Test void overlapScope() {
        var flat = new PathFlattener();
        flat.hintedGlyph(false).overlappingContours();
        assertTrue(flat.oversampledGlyph());
        flat.hintedGlyph(false);
        assertFalse(flat.oversampledGlyph());
        flat.hintedGlyph(true).overlappingContours();
        assertFalse(flat.oversampledGlyph());
    }

    /// A mixed contour preserves its extrema, endpoints and closing segment.
    @Test void mixedCurves() {
        var flat = new PathFlattener();
        var edges = new ArrayList<float[]>();
        flat.begin(1, 0, 0, 0, 1, 0, .003f, true, (a, b, c, d) -> edges.add(new float[]{c, d}));
        var path = flat.hintedGlyph(false);
        path.moveTo(0, 0);
        path.quadTo(1, -2, 2, 0);
        path.cubicTo(2, 2, 4, 2, 4, 0);
        path.closePath();
        flat.finish();
        assertArrayEquals(new float[]{1, -1}, edges.get(1));
        assertArrayEquals(new float[]{2, 0}, edges.get(3));
        assertTrue(edges.stream().anyMatch(p -> p[0] == 3 && p[1] == 1.5f));
        assertArrayEquals(new float[]{4, 0}, edges.get(edges.size() - 2));
        assertArrayEquals(new float[]{0, 0}, edges.getLast());
    }
}
