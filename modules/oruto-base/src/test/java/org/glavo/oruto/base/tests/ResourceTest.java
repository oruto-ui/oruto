package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Logical resource identities and immutable positioned runs.
@NotNullByDefault
class ResourceTest {
    /// Zero and negative identifiers are reserved.
    @Test
    void identities() {
        assertThrows(IllegalArgumentException.class, () -> new ImageResourceId(0));
        assertThrows(IllegalArgumentException.class, () -> new FontResourceId(-1));
        assertEquals(Long.MAX_VALUE, new ImageResourceId(Long.MAX_VALUE).value());
        assertEquals(new FontResourceId(1), new FontResourceId(1));
    }

    /// Caller edits cannot affect indexing, equality or hashes.
    @Test
    void snapshot() {
        var font = new FontResourceId(19);
        var box = new Rect(0, -10, 32, 12);
        int[] ids = {1, 7};
        float[] x = {0, 8}, y = {1, 2};
        var run = GlyphRun.of(font, 12, ids, x, y, box);
        var copy = GlyphRun.of(font, 12, GlyphOrientation.HORIZONTAL_0, ids, x, y, box);
        var rotated = GlyphRun.of(font, 12, GlyphOrientation.ROTATED_90_CW, ids, x, y, box);
        int hash = run.hashCode();
        ids[0] = 99;
        x[1] = 9;
        y[0] = 4;
        assertEquals(copy, run);
        assertNotEquals(rotated, run);
        assertEquals(hash, run.hashCode());
        assertEquals(copy.hashCode(), hash);
        assertEquals(2, run.glyphCount());
        assertEquals(1, run.glyphId(0));
        assertEquals(8, run.xOffset(1));
        assertEquals(1, run.yOffset(0));
        assertEquals(box, run.bounds());
        assertEquals(font, run.fontId());
        assertEquals(12, run.fontSize());
        assertThrows(IndexOutOfBoundsException.class, () -> run.glyphId(2));
    }

    /// Empty arrays are valid only together and the em size must be positive.
    @Test
    void validation() {
        var font = new FontResourceId(3);
        float[] empty = new float[0];
        assertTrue(GlyphRun.of(font, 10, new int[0], empty, empty, Rect.EMPTY).isEmpty());
        for (float size : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> GlyphRun.of(font, size, new int[0], empty, empty, Rect.EMPTY));
        }
        assertThrows(IllegalArgumentException.class,
                () -> GlyphRun.of(font, 12, new int[1], empty, empty, Rect.EMPTY));
        assertThrows(IllegalArgumentException.class,
                () -> GlyphRun.of(font, 12, new int[1], new float[]{Float.NaN}, new float[1], Rect.EMPTY));
    }
}
