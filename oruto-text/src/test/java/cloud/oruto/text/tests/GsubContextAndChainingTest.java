package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import static cloud.oruto.text.tests.TestFontBuilder.*;

/// Filtered contextual substitutions and positioning on synthetic fonts.
@NotNullByDefault
final class GsubContextAndChainingTest {
    /// Matches -> with optional surrounding a and b.
    private static byte[] context(int format, boolean chain) {
        if (format == 3) return chain ? words(3, 1, 22, 2, 28, 34, 1, 40, 1, 1, 1,
                1, 1, 'a', 1, 1, '-', 1, 1, '>', 1, 1, 'b') : words(3, 2, 1, 14, 20, 1, 1, 1, 1, '-', 1, 1, '>');
        boolean cls = format == 2;
        int header = 8 + (cls ? chain ? 6 : 2 : 0);
        int def = header + 6;
        var rule = chain ? words(1, cls ? 0 : 'a', 2, cls ? 1 : '>', 1, cls ? 0 : 'b', 1, 1, 1)
                : words(2, 1, cls ? 1 : '>', 1, 1);
        return cat(words(format, header), cls ? chain ? words(def, def, def) : words(def) : words(),
                words(1, def + (cls ? 8 : 0), 1, 1, '-'), cls ? words(1, '>', 1, 1) : words(), words(1, 4), rule);
    }

    /// Both tables use the same six rule forms.
    @Test void allFormats() {
        for (boolean chain : new boolean[]{false, true}) {
            for (int format = 1; format <= 3; format++) {
                var rule = context(format, chain);
                var font = new TestFontBuilder().contextual("GSUB", lookup(chain ? 6 : 5, 8, rule),
                        lookup(1, 0, words(1, 6, 100, 1, 1, '>')));
                assertEquals('>' + 100, font.shape("a-\u0301>b").glyphRuns().getFirst().glyphId(3));
                assertEquals('>', font.shape("a-x>b").glyphRuns().getFirst().glyphId(3));
                var pos = new TestFontBuilder().contextual("GPOS", lookup(chain ? 8 : 7, 0, rule),
                        lookup(1, 0, words(1, 8, 1, 100, 1, 1, '>')));
                assertEquals(26, pos.shape("a->b").glyphRuns().getFirst().xOffset(2), .001);
            }
        }
    }

    /// Reverse matching observes substitutions already made on the right.
    @Test void reverseAndCycle() {
        var reverse = lookup(8, 0, words(1, 14, 0, 1, 20, 1, 'b', 1, 1, 'a', 1, 1, 'b'));
        var font = new TestFontBuilder().contextual("GSUB", reverse, reverse);
        assertEquals('b', font.shape("aaab").glyphRuns().getFirst().glyphId(0));
        var loop = lookup(5, 0, words(3, 1, 1, 12, 0, 0, 1, 1, 'a'));
        assertEquals('a', new TestFontBuilder().contextual("GSUB", loop, loop)
                .shape("a").glyphRuns().getFirst().glyphId(0));
    }
}
