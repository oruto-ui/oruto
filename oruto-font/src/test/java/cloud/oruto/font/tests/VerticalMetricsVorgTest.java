package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.font.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Checks explicit, default and outline-derived vertical origins.
@NotNullByDefault
final class VerticalMetricsVorgTest {
    @Test void overridesAndDefault() {
        var face = FontFace.parse(new TestFontBuilder().put(TableTag.VORG,
                TestFontBuilder.words(1, 0, 810, 2, 1, 900, 3, -21)).build());
        assertTrue(face.hasVerticalOrigin());
        assertEquals(900, face.verticalOriginY(1));
        assertEquals(810, face.verticalOriginY(2));
        assertEquals(-21, face.verticalOriginY(3));
        assertThrows(IndexOutOfBoundsException.class, () -> face.verticalOriginY(-1));
    }

    @Test void outlineAndEmptyGlyph() {
        var face = FontFace.parse(new TestFontBuilder().build());
        assertEquals(440, face.verticalOriginY(1));
        assertEquals(800, face.verticalOriginY(0));
    }

    @Test void truncatedMetrics() {
        var data = new TestFontBuilder().put(TableTag.VORG, TestFontBuilder.words(1, 0, 810, 1)).build();
        assertThrows(CorruptFontException.class, () -> FontFace.parse(data));
    }
}
