package org.glavo.oruto.scene.tests;

import org.glavo.oruto.scene.strips.LineBuffer;
import org.glavo.oruto.scene.strips.StripRasterizer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Signed native glyph coverage and channel ordering.
@NotNullByDefault
final class GlyphCoverageTest {
    /// A vertical stem with a one-pixel width illuminates both neighboring subpixels.
    @Test void lcdStem() {
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        lines.reset(10, 20, 13, 22);
        lines.accept(11, 21, 11, 20);
        lines.accept(12, 20, 12, 21);
        assertTrue(strips.appendHintedGlyph(lines, true, false));
        float[] mask = new float[9];
        strips.copy(0, strips.size(), 0, 0, 9, 1, mask);
        assertArrayEquals(new float[]{0, 0, 84 / 255f, 172 / 255f, 1, 172 / 255f, 84 / 255f, 0, 0}, mask);
        strips.reset();
        assertTrue(strips.appendHintedGlyph(lines, false, false));
        strips.copy(0, strips.size(), 0, 0, 3, 1, mask);
        assertEquals(1, mask[1]);
        assertEquals(0, mask[2]);
    }

    /// A diagonal grid crossing distributes the triangular area once.
    @Test void cornerCrossing() {
        var lines = new LineBuffer();
        lines.reset(0, 0, 2, 2);
        lines.accept(0, 2, 0, 0);
        lines.accept(2, 0, 0, 2);
        var strips = new StripRasterizer();
        assertTrue(strips.appendHintedGlyph(lines, false, false));
        float[] mask = new float[4];
        strips.copy(0, strips.size(), 0, 0, 2, 2, mask);
        assertEquals(1, mask[0]);
        assertEquals(.5, mask[1], .005);
        assertEquals(.5, mask[2], .005);
        assertEquals(0, mask[3]);
    }

    /// Coincident half-pixel stems retain half the coverage when oversampled.
    @Test void overlap() {
        var lines = new LineBuffer();
        lines.reset(0, 0, 2, 1);
        for (int i = 0; i < 2; i++) {
            lines.accept(0, 1, 0, 0);
            lines.accept(.5f, 0, .5f, 1);
        }
        var strips = new StripRasterizer();
        assertTrue(strips.appendHintedGlyph(lines, false, true));
        float[] mask = new float[2];
        strips.copy(0, strips.size(), 0, 0, 2, 1, mask);
        assertEquals(128 / 255f, mask[0]);
        assertEquals(0, mask[1]);
    }

    /// Clipped and oversized glyphs keep their original edges for the sparse fallback.
    @Test void fallback() {
        var lines = new LineBuffer();
        var strips = new StripRasterizer();
        lines.reset(0, 0, 1024, 1024);
        lines.accept(1, 0, 1, 4);
        lines.accept(700, 4, 700, 0);
        assertFalse(strips.appendHintedGlyph(lines, false, false));
        lines.reset(0, 0, 8, 8);
        lines.accept(1, 1, 1, 4);
        lines.accept(10, 4, 10, 1);
        assertFalse(strips.appendHintedGlyph(lines, false, false));
        lines.reset(0, 0, 8, 8);
        lines.accept(1, -2, 1, 4);
        lines.accept(4, 4, 4, -2);
        assertFalse(strips.appendHintedGlyph(lines, true, false));
        assertEquals(0, strips.size());
        strips.appendGlyph(lines, true);
        assertTrue(strips.size() > 0);
    }
}
