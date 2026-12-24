package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import static cloud.oruto.text.tests.TestFontBuilder.*;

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
}
