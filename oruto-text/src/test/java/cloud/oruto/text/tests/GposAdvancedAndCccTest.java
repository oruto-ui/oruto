package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.text.unicode.UnicodeProperties;
import static cloud.oruto.text.tests.TestFontBuilder.*;

/// Canonical order and chained anchors.
@NotNullByDefault
final class GposAdvancedAndCccTest {
    /// Canonical equivalents keep the same marks and source grapheme.
    @Test void canonical() {
        assertEquals(220, UnicodeProperties.combiningClass(0x323));
        assertEquals(230, UnicodeProperties.combiningClass(0x301));
        var font = new TestFontBuilder();
        var a = font.shape("e\u0323\u0301").glyphRuns().getFirst();
        var b = font.shape("e\u0301\u0323").glyphRuns().getFirst();
        assertEquals(4, a.glyphId(1));
        assertEquals(a, b);
    }

    /// Entry and exit anchor coordinates align in both directions.
    @Test void cursive() {
        for (int flag = 0; flag <= 1; flag++) {
            var cursive = lookup(3, flag, words(1, 14, 2, 0, 22, 28, 0, 1, 2, 'a', 'b',
                    1, 480, 100, 1, 80, 50));
            var run = new TestFontBuilder().contextual("GPOS", cursive, cursive)
                    .shape("ab").glyphRuns().getFirst();
            assertEquals(8, run.xOffset(1), .001);
            assertEquals(-1, run.yOffset(1) - run.yOffset(0), .001);
        }
    }

    /// An intervening acute belongs to the first component, a trailing one to the last.
    @Test void ligatureAndStack() {
        var ligature = lookup(5, 0, words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 160,
                1, 0, 6, 1, 0, 0, 1, 4, 2, 6, 12, 1, 100, 500, 1, 400, 500));
        var font = new TestFontBuilder().contextual("GPOS", ligature, ligature);
        assertEquals(2, font.shape("f\u0301i").glyphRuns().getFirst().xOffset(1), .001);
        assertEquals(8, font.shape("fi\u0301").glyphRuns().getFirst().xOffset(1), .001);
        var stack = lookup(6, 0, words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 2,
                1, 0, 6, 1, 0, 0, 1, 4, 1, 50, 100));
        var run = new TestFontBuilder().contextual("GPOS", stack, stack)
                .shape("e\u0301\u0301\u0301").glyphRuns().getFirst();
        assertEquals(-4, run.yOffset(3) - run.yOffset(1), .001);
    }
}
