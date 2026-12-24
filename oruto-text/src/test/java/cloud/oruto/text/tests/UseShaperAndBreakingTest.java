package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.text.*;
import cloud.oruto.text.unicode.BuiltInComplexLineBreakProvider;
import java.util.Locale;
import java.util.Map;
import static cloud.oruto.text.tests.HangulAndIndicShaperTest.check;

@NotNullByDefault
final class UseShaperAndBreakingTest {
    @Test void marks() {
        check(new TestFontBuilder().script("\u0e01\u0e4d\u0e32", Map.of()), "\u0e01\u0e33", 10, 11, 12);
        check(new TestFontBuilder().script("\u1000\u103c", Map.of()), "\u1000\u103c", 11, 10);
    }

    @Test void boundaries() {
        var dictionary = BuiltInComplexLineBreakProvider.INSTANCE;
        assertTrue(dictionary.canBreak("ภาษาไทย", 4));
        assertFalse(dictionary.canBreak("ภาษาไทย", 2));
        assertFalse(dictionary.canBreak("ខ្មែរ", 2));
        assertFalse(dictionary.canBreak("เก", 1));
    }

    private static TextLayoutResult wrap(String text, float width, Hyphens mode) {
        return TextLayoutEngine.withDefaultDictionaries().layout(TextParagraph.of(text, TestFontBuilder.style()),
                new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                        TextAlign.START, 0, 64).withHyphens(mode));
    }

    @Test void discretionaryBreaks() {
        String s = "ab\u00adcd";
        assertEquals(48, wrap(s, 60, Hyphens.MANUAL).lines().getFirst().bounds().width());
        var manual = wrap(s, 36, Hyphens.MANUAL);
        assertEquals(36, manual.lines().getFirst().bounds().width());
        assertEquals('-', manual.glyphRuns().get(1).glyphId(0));
        assertEquals(3, manual.lines().getFirst().endUtf16());
        assertArrayEquals(new int[]{2}, new LiangHyphenator(".ab1c").hyphenationPoints("abcdef", Locale.ENGLISH));
        assertEquals(2, wrap("hyphenation", 36, Hyphens.AUTO).lines().getFirst().endUtf16());
    }

    @Test void dictionaryWrapAndStacks() {
        var thai = wrap("ภาษาไทย", 49, Hyphens.NONE);
        assertEquals(4, thai.lines().getFirst().endUtf16());
        var khmer = wrap("ខ្មែរ", 1, Hyphens.NONE);
        for (var line : khmer.lines()) {
            assertTrue(BuiltInComplexLineBreakProvider.syllableBoundary("ខ្មែរ", line.endUtf16()));
        }
        check(new TestFontBuilder().script("\u1780\u17d2\u179a", Map.of()), "\u1780\u17d2\u179a", 11, 12, 10);
        check(new TestFontBuilder().script("\u0e81\u0ecd\u0eb2", Map.of()), "\u0e81\u0eb3", 10, 11, 12);
        check(new TestFontBuilder().script("\u0f40\u0f90", Map.of()), "\u0f40\u0f90", 10, 11);
        check(new TestFontBuilder().script("\u0d9a\u0dca\u0dbb", Map.of()), "\u0d9a\u0dca\u200d\u0dbb", 10, 11, 12);
    }
}
