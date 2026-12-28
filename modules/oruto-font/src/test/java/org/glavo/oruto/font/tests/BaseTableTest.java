package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.glavo.oruto.font.tests.VariableFontAxisAndMetricsTest.*;
import static org.glavo.oruto.font.BaselineTag.*;

/// Script selection, coordinate formats, optional axes and instance deltas.
@NotNullByDefault
final class BaseTableTest {
    /// One script with a MinMax pair, a point reference and an optional delta set.
    private static byte[] axis(String script, int defaultIndex, boolean varied) {
        return cat(words(4, 22, 4), ints(HANGING.value(), IDEOGRAPHIC.value(), MATH.value(), ROMAN.value()),
                words(1), ints(TableTag.of(script).value()), words(8), words(6, 38, 0),
                words(defaultIndex, 4, 12, 16, varied ? 46 : 24, 28), words(1, 720, 2, -140, 1, 2, 1, 250, 1, 0),
                words(6, 10, 0, 1, -200, 1, 850),
                varied ? words(3, 250, 6, 0, 1, 0x8000) : bytes());
    }

    /// Both axes may be independently present.
    @Test void directions() {
        var a = axis("DFLT", 3, false);
        var b = axis("hani", 1, false);
        var face = FontFace.parse(new TestFontBuilder().put(TableTag.BASE, cat(words(1,0,8,8+a.length),a,b)).build());
        assertTrue(face.hasBaselineTable());
        assertEquals(ROMAN, face.defaultBaseline("latn", false));
        assertEquals(IDEOGRAPHIC, face.defaultBaseline("hani", true));
        assertNull(face.defaultBaseline("latn", true));
        assertEquals(-140, face.baselineOffset(IDEOGRAPHIC,"hani",true).orElseThrow());
        assertEquals(720, face.baselineOffset(HANGING,"deva",false).orElseThrow());
        assertTrue(face.baselineOffset(IDEO_TOP,"hani",false).isEmpty());
    }

    /// A shared variation store changes only the requested coordinate.
    @Test void variation() {
        var a = axis("DFLT", 3, true);
        var face = FontFace.parse(variable().put(TableTag.BASE, cat(words(1,1,12,0),ints(12+a.length),a,store())).build());
        assertEquals(250, face.baselineOffset(MATH,"math",false).orElseThrow());
        assertEquals(350, face.withVariations(VariationSetting.weight(800)).baselineOffset(MATH,"math",false).orElseThrow());
        assertNull(face.defaultBaseline("math",true));
        assertThrows(CorruptFontException.class, () -> FontFace.parse(new TestFontBuilder()
                .put(TableTag.BASE, words(1,0,8,0)).build()).defaultBaseline("latn",false));
    }
}
