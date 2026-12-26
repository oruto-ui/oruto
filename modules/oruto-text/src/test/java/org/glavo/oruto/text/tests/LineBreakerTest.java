package org.glavo.oruto.text.tests;

import org.glavo.oruto.text.*;
import org.glavo.oruto.text.unicode.BreakOpportunity;
import org.glavo.oruto.text.unicode.BuiltInComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.ComplexLineBreakProvider;
import org.glavo.oruto.text.unicode.LineBreaker;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Priority between punctuation, glue, mandatory breaks and dictionary tailoring.
@NotNullByDefault
class LineBreakerTest {
    /// Encodes mandatory offsets as negative numbers.
    private static List<Integer> breaks(String text, ComplexLineBreakProvider provider) {
        var stops = new ArrayList<Integer>();
        LineBreaker.forEachBreak(text, provider, (p, kind) ->
                stops.add(kind == BreakOpportunity.MANDATORY ? -p : p));
        return stops;
    }

    /// Preserves non-breaking characters and graphemes within CJK and Latin text.
    @Test
    void resolvesOpportunities() {
        var none = ComplexLineBreakProvider.NONE;
        assertEquals(List.of(-3, -5, -7, -9, -10), breaks("a\r\nb\nc\u2028d\u2029e", none));
        assertEquals(List.of(2, 4, 6, -7), breaks("a b-c/d", none));
        assertEquals(List.of(-9), breaks("a\u00a0b\u202fc\u2060d\ufeffe", none));
        assertEquals(List.of(1, 2, 5, -7), breaks("中文（字）句。", none));
        assertEquals(List.of(-9), breaks("$1,234.5%", none));
        assertEquals(List.of(4, -9), breaks("🇺🇸👨‍👦", none));
    }

    /// Allows a dictionary to suppress a safe default break.
    @Test
    void tailorsComplexScripts() {
        String thai = "\u0e01\u0e02\u0e03";
        assertEquals(List.of(1, 2, -3), breaks(thai, ComplexLineBreakProvider.NONE));
        assertEquals(List.of(2, -3), breaks(thai, (text, offset) -> offset == 2));
    }

    private static TextLayoutResult wrap(String text, float width, Hyphens mode) {
        return TextLayoutEngine.withDefaultDictionaries().layout(TextParagraph.of(text, TestFontBuilder.style()),
                new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                        TextAlign.START, 0, 64).withHyphens(mode));
    }

    @Test
    void dictionaryHyphensAndDiscretionaryBreaks() {
        var dictionary = BuiltInComplexLineBreakProvider.INSTANCE;
        assertTrue(dictionary.canBreak("ภาษาไทย", 4));
        assertFalse(dictionary.canBreak("ภาษาไทย", 2));
        assertFalse(dictionary.canBreak("ខ្មែរ", 2));
        assertFalse(dictionary.canBreak("เก", 1));
        String s = "ab\u00adcd";
        assertEquals(48, wrap(s, 60, Hyphens.MANUAL).lines().getFirst().bounds().width());
        var manual = wrap(s, 36, Hyphens.MANUAL);
        assertEquals(36, manual.lines().getFirst().bounds().width());
        assertEquals('-', manual.glyphRuns().get(1).glyphId(0));
        assertEquals(3, manual.lines().getFirst().endUtf16());
        assertArrayEquals(new int[]{2}, new LiangHyphenator(".ab1c").hyphenationPoints("abcdef", Locale.ENGLISH));
        // Duplicate patterns merge scores with max instead of overwriting a higher score.
        assertArrayEquals(new int[0], new LiangHyphenator(".ab2c .ab1c").hyphenationPoints("abcdef", Locale.ENGLISH));
        assertEquals(2, wrap("hyphenation", 36, Hyphens.AUTO).lines().getFirst().endUtf16());
        var thai = wrap("ภาษาไทย", 49, Hyphens.NONE);
        assertEquals(4, thai.lines().getFirst().endUtf16());
        var khmer = wrap("ខ្មែរ", 1, Hyphens.NONE);
        for (var line : khmer.lines()) {
            assertTrue(BuiltInComplexLineBreakProvider.syllableBoundary("ខ្មែរ", line.endUtf16()));
        }
    }
}
