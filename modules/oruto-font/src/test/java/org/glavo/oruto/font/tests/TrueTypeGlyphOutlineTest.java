package org.glavo.oruto.font.tests;

import org.glavo.oruto.font.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Numeric probes for simple, composite and malformed TrueType contours.
@NotNullByDefault
class TrueTypeGlyphOutlineTest {
    /// Extracts unscaled points.
    private static OutlineProbe outline(FontFace face, int id) {
        var probe = new OutlineProbe();
        assertTrue(face.emitOutline(id, 1000, false, probe));
        return probe;
    }

    /// Checks implicit midpoints, contour starts and both offset widths.
    @Test
    void simpleOutlines() {
        var face = FontFace.parse(new TestFontBuilder().build());
        var rect = outline(face, 1);
        assertEquals(1, rect.contours);
        assertArrayEquals(new float[]{0, 0, 200, 0, 200, 400, 0, 400}, Arrays.copyOf(rect.coords, rect.used));
        var explicit = outline(face, 3);
        assertEquals(2, explicit.curves);
        assertArrayEquals(new float[]{0, 0, 200, 0, 200, 200, 200, 400, 0, 400},
                Arrays.copyOf(explicit.coords, explicit.used));
        var firstOff = outline(face, 4);
        assertEquals(400, firstOff.coords[1]);
        assertEquals(3, firstOff.curves);
        var circle = outline(face, 5);
        assertEquals(4, circle.curves);
        assertArrayEquals(new float[]{0, 200, 0, 0, 100, 0, 200, 0, 200, 200, 200, 400,
                100, 400, 0, 400, 0, 200}, Arrays.copyOf(circle.coords, circle.used));
        var empty = new OutlineProbe();
        assertFalse(face.emitOutline(0, 1000, true, empty));
        assertEquals(0, empty.used);
        var repeated = cat(words(1, 0, 0, 200, 400, 3, 0), bytes(9, 3),
                words(0, 200, 0, -200, 0, 0, 400, 0));
        var wide = FontFace.parse(new TestFontBuilder().glyphs(true, new byte[0], repeated).build());
        assertArrayEquals(rect.coords, outline(wide, 1).coords);
        var flipped = new OutlineProbe();
        assertTrue(wide.emitOutline(1, 500, true, flipped));
        for (int i = 0; i < rect.used; i++) assertEquals(rect.coords[i] * (i % 2 == 0 ? 0.5f : -0.5f), flipped.coords[i]);
        assertThrows(IllegalArgumentException.class, () -> wide.emitOutline(1, 0, true, flipped));
        assertThrows(IndexOutOfBoundsException.class, () -> wide.emitOutline(2, 10, true, flipped));
    }

    /// The reserved high bit does not affect ordinary or repeated point flags.
    @Test
    void reservedPointFlag() {
        var ordinary = simple(0x81, 1, 1, 1);
        var repeated = cat(words(1, 0, 0, 200, 400, 3, 0), bytes(0x89, 3),
                words(0, 200, 0, -200, 0, 0, 400, 0));
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, new byte[0], rectangle(), ordinary, repeated).build());
        var expected = outline(face, 1);
        assertArrayEquals(expected.coords, outline(face, 2).coords);
        assertArrayEquals(expected.coords, outline(face, 3).coords);
    }

    /// Checks translation, independent scales, rotation, point matching and nesting.
    @Test
    void components() {
        var face = FontFace.parse(new TestFontBuilder().build());
        assertArrayEquals(new float[]{300, 100, 500, 100, 500, 500, 300, 500},
                Arrays.copyOf(outline(face, 2).coords, 8));
        assertArrayEquals(new float[]{20, 30, 120, 30, 120, 230, 20, 230},
                Arrays.copyOf(outline(face, 6).coords, 8));
        assertArrayEquals(new float[]{0, 0, 100, 0, 100, 100, 0, 100},
                Arrays.copyOf(outline(face, 7).coords, 8));
        assertArrayEquals(new float[]{0, 0, 0, 200, -400, 200, -400, 0},
                Arrays.copyOf(outline(face, 8).coords, 8));
        var matched = outline(face, 9);
        assertEquals(2, matched.contours);
        assertEquals(200, matched.coords[8]);
        assertEquals(400, matched.coords[9]);
        assertEquals(310, outline(face, 10).coords[0]);
        assertEquals(120, outline(face, 10).coords[1]);
        assertEquals(-5, outline(face, 11).coords[0]);
        assertEquals(10, outline(face, 11).coords[1]);
    }

    /// Malformed data must fail before any partial outline reaches the sink.
    private static void reject(TestFontBuilder b) {
        var sink = new OutlineProbe();
        assertThrows(CorruptFontException.class, () -> FontFace.parse(b.build()).emitOutline(1, 12, true, sink));
        assertEquals(0, sink.used);
    }

    /// Bounds checks are glyph-local, including in recursively referenced components.
    @Test
    void malformed() {
        var bad = new TestFontBuilder();
        ByteBuffer.wrap(bad.table(LOCA)).putShort(6, (short) 1);
        reject(bad);
        for (var glyph : new byte[][]{composite(3, 1, 0, 0), composite(3, 12, 0, 0),
                composite(1, 0, 4, 0), words(1, 0, 0, 0, 0, 3, 500),
                words(2, 0, 0, 0, 0, 3, 2, 0), cat(words(1, 0, 0, 0, 0, 1, 0), bytes(9, 2)),
                cat(words(1, 0, 0, 0, 0, 1, 0), bytes(0xb9, 2)), Arrays.copyOf(rectangle(), 20)}) {
            reject(new TestFontBuilder().glyphs(false, new byte[0], glyph, rectangle()));
        }
        var chain = new byte[19][];
        chain[0] = new byte[0];
        for (int i = 1; i < 18; i++) chain[i] = composite(3, i + 1, 0, 0);
        chain[18] = rectangle();
        reject(new TestFontBuilder().glyphs(true, chain));
    }
}
