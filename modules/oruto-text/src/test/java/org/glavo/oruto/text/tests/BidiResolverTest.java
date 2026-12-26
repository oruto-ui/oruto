package org.glavo.oruto.text.tests;

import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.unicode.BidiParagraph;
import org.glavo.oruto.text.unicode.BidiResolver;
import org.glavo.oruto.text.unicode.BidiRun;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Directional resolution and line reordering across mixed scripts and explicit controls.
@NotNullByDefault
final class BidiResolverTest {
    /// Plain text has a single LTR run and preserves UTF-16 indexing.
    @Test
    void unidirectional() {
        var latin = BidiResolver.resolve("A\uD83D\uDE00BC", TextDirection.AUTO);
        assertTrue(latin.isPureLtr());
        assertEquals(TextDirection.LTR, latin.resolvedBaseDirection());
        assertEquals(List.of(new BidiRun(1, 5, (byte) 0)), latin.visualRuns(1, 5));
        assertTrue(latin.visualRuns(2, 2).isEmpty());
        assertThrows(IndexOutOfBoundsException.class, () -> latin.levelAt(5));
        var hebrew = BidiResolver.resolve("\u05D0\u05D1\u05D2", TextDirection.AUTO);
        assertEquals(TextDirection.RTL, hebrew.resolvedBaseDirection());
        assertEquals(List.of(new BidiRun(0, 3, (byte) 1)), hebrew.visualRuns(0, 3));
    }

    /// Compares one decimal level per UTF-16 code unit.
    private static void levels(BidiParagraph paragraph, String expected) {
        for (int i = 0; i < expected.length(); i++) {
            assertEquals(expected.charAt(i) - '0', paragraph.levelAt(i), "Offset " + i);
        }
    }

    /// Weak numbers, separators and currency resolve before visual run reversal.
    @Test
    void mixedNumbers() {
        var paragraph = BidiResolver.resolve("\u0627 12,34 \u05D0 abc", TextDirection.AUTO);
        levels(paragraph, "1122222111222");
        assertEquals(List.of(new BidiRun(10, 13, (byte) 2), new BidiRun(7, 10, (byte) 1),
                new BidiRun(2, 7, (byte) 2), new BidiRun(0, 2, (byte) 1)), paragraph.visualRuns(0, 13));
        levels(BidiResolver.resolve("\u05D0 $12+3", TextDirection.LTR), "1122222");
        levels(BidiResolver.resolve("\u0627 \u0661,\u0662", TextDirection.LTR), "11222");
    }

    /// Brackets share their enclosed strong context and account for canonical angle brackets.
    @Test
    void pairedBrackets() {
        levels(BidiResolver.resolve("(hello) \u05E2\u05D1\u05E8\u05D9\u05EA", TextDirection.AUTO), "0000000011111");
        levels(BidiResolver.resolve("\u05E2\u05D1\u05E8\u05D9\u05EA (hello)", TextDirection.AUTO), "1111111222221");
        levels(BidiResolver.resolve("\u05D0 a\u2329b\u3009\u0301", TextDirection.RTL), "1122222");
        assertEquals(')', UnicodeProperties.bidiMirror('('));
        assertEquals('[', UnicodeProperties.bidiMirror(']'));
        assertEquals(0xBB, UnicodeProperties.bidiMirror(0xAB));
    }

    /// First-strong scans skip nested isolates and resume at matching PDI.
    @Test
    void isolatesAndOverrides() {
        var nested = BidiResolver.resolve("\u2068\u2066a\u2069\u05D0\u2067\u0627\u2069\u2069b", TextDirection.AUTO);
        assertEquals(TextDirection.LTR, nested.resolvedBaseDirection());
        levels(nested, "0121113100");
        levels(BidiResolver.resolve("\u202Eab\u202C!", TextDirection.LTR), "01110");
        var deep = BidiResolver.resolve("\u202B".repeat(140) + "ab" + "\u202C".repeat(140) + "c", TextDirection.LTR);
        assertEquals(126, deep.levelAt(140));
        assertEquals(0, deep.levelAt(282));
    }

    /// Whitespace resets at soft wraps without modifying levels for the full line.
    @Test
    void lineAndParagraphResets() {
        var paragraph = BidiResolver.resolve("a\u05D0 \u05D1 ", TextDirection.AUTO);
        levels(paragraph, "01110");
        assertEquals(new BidiRun(2, 3, (byte) 0), paragraph.visualRuns(0, 3).getLast());
        assertEquals(1, paragraph.levelAt(2));
        levels(BidiResolver.resolve("ab\n\u05D0 \ncd", TextDirection.AUTO), "00011100");
    }

    /// Exceeding the 63-pair bracket stack stops bracket resolution without throwing.
    @Test
    void deepNestedBrackets() {
        String deep = "(".repeat(64) + "\u05D0" + ")".repeat(64);
        var paragraph = BidiResolver.resolve(deep, TextDirection.LTR);
        assertEquals(TextDirection.LTR, paragraph.resolvedBaseDirection());
        assertEquals(0, paragraph.levelAt(0));
        assertEquals(1, paragraph.levelAt(64));
    }
}
