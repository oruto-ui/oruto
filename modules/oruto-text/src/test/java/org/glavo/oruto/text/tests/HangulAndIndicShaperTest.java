package org.glavo.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import static org.glavo.oruto.text.tests.TestFontBuilder.*;

@NotNullByDefault
final class HangulAndIndicShaperTest {
    private static byte[] substitute(int glyph) {
        return lookup(1, 0, words(1, 6, 100, 1, 1, glyph));
    }

    static void check(TestFontBuilder font, String input, int... expected) {
        var result = font.shape(input);
        var actual = result.glyphRuns().stream().flatMapToInt(g ->
                java.util.stream.IntStream.range(0, g.glyphCount()).map(g::glyphId)).toArray();
        assertArrayEquals(expected, actual);
    }

    @Test void modernAndArchaic() {
        String jamo = "\u1100\u1161\u11a8";
        check(new TestFontBuilder().script(jamo + "\uac01\u302e", Map.of()), jamo + "\u302e", 14, 13);
        var masks = Map.of("ljmo", substitute(10), "vjmo", substitute(11), "tjmo", substitute(12));
        check(new TestFontBuilder().script(jamo, masks), jamo, 110, 111, 112);
        String old = "\ua960\ud7b0\ud7cb";
        check(new TestFontBuilder().script(old, masks), old, 110, 111, 112);
    }

    @Test void splitAndPreBase() {
        check(new TestFontBuilder().script("\u0915\u093f", Map.of()), "\u0915\u093f", 11, 10);
        check(new TestFontBuilder().script("\u0995\u09c7\u09be", Map.of()), "\u0995\u09cb", 11, 10, 12);
        check(new TestFontBuilder().script("\u0b95\u0bc6\u0bbe", Map.of()), "\u0b95\u0bca", 11, 10, 12);
    }

    @Test void conjuncts() {
        String syllable = "\u0930\u094d\u0915";
        var lig = lookup(4, 0, words(1, 18, 1, 8, 1, 4, 160, 2, 11, 1, 1, 10));
        check(new TestFontBuilder().script(syllable, Map.of("rphf", lig)), syllable, 12, 160);
        check(new TestFontBuilder().script("\u0915\u094d", Map.of("half", substitute(10))),
                "\u0915\u094d\u0915", 110, 11, 10);
    }

    @Test void useMarksAndStacks() {
        check(new TestFontBuilder().script("\u0e01\u0e4d\u0e32", Map.of()), "\u0e01\u0e33", 10, 11, 12);
        check(new TestFontBuilder().script("\u1000\u103c", Map.of()), "\u1000\u103c", 11, 10);
        check(new TestFontBuilder().script("\u1780\u17d2\u179a", Map.of()), "\u1780\u17d2\u179a", 11, 12, 10);
        check(new TestFontBuilder().script("\u0e81\u0ecd\u0eb2", Map.of()), "\u0e81\u0eb3", 10, 11, 12);
        check(new TestFontBuilder().script("\u0f40\u0f90", Map.of()), "\u0f40\u0f90", 10, 11);
        check(new TestFontBuilder().script("\u0d9a\u0dca\u0dbb", Map.of()), "\u0d9a\u0dca\u200d\u0dbb", 10, 11, 12);
    }

    /// Khmer keeps the original vowel after a pre-base sign, even when both glyphs are available.
    @Test void khmerSplitVowels() {
        for (char vowel : "\u17be\u17bf\u17c0\u17c4\u17c5".toCharArray()) {
            String text = "\u1780" + vowel;
            check(new TestFontBuilder().script("\u1780\u17c1" + vowel, Map.of()), text, 11, 10, 12);
            check(new TestFontBuilder().script(text, Map.of()), text, 10, 11);
        }
    }

    /// A missing final Khmer glyph cannot be synthesized from the pre-base sign alone.
    @Test void missingKhmerSplitVowel() {
        check(new TestFontBuilder().script("\u1780\u17c1", Map.of()), "\u1780\u17be", 10, 0);
    }

    /// Two-stage split vowels U+0CCB (Kannada) and U+0DDD (Sinhala) decompose recursively into three leaf glyphs.
    @Test void recursiveSplitVowels() {
        check(new TestFontBuilder().script("\u0c95\u0cc6\u0cc2\u0cd5", Map.of()), "\u0c95\u0ccb", 10, 11, 12, 13);
        check(new TestFontBuilder().script("\u0d9a\u0dd9\u0dcf\u0dca", Map.of()), "\u0d9a\u0ddd", 11, 10, 12, 13);
    }
}
