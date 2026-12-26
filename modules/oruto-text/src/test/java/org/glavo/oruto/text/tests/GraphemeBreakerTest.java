package org.glavo.oruto.text.tests;

import org.glavo.oruto.text.unicode.GraphemeBreaker;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// UTF-16 navigation must agree with streamed cluster boundaries.
@NotNullByDefault
class GraphemeBreakerTest {
    /// Checks every code unit, including the low half of a supplementary scalar.
    private static void check(String text, int... stops) {
        for (int i = 0; i <= text.length(); i++) {
            int previous = 0, next = text.length();
            for (int stop : stops) {
                if (stop < i) previous = stop;
                if (stop > i) {
                    next = stop;
                    break;
                }
            }
            assertEquals(Arrays.binarySearch(stops, i) >= 0, GraphemeBreaker.isBoundary(text, i));
            assertEquals(previous, GraphemeBreaker.previousBoundary(text, i));
            assertEquals(next, GraphemeBreaker.nextBoundary(text, i));
        }
    }

    /// Breaks, marks, Hangul, Indic conjuncts, flags, modifiers and emoji joiners.
    @Test
    void navigatesBothWays() {
        check("a\r\nb\u0308", 0, 1, 3, 5);
        check("\u1100\u1161\u11a8", 0, 3);
        check("\u0915\u094d\u0937", 0, 3);
        check("🇺🇸🇨🇳🇦", 0, 4, 8, 10);
        check("👨‍👩‍👧‍👦👍🏾", 0, 11, 15);
        check("\u0600A\u0903", 0, 3);
    }

    /// RI parity and emoji state survive arbitrary scalar-aligned splits.
    @Test
    void carriesPrefix() {
        var state = new GraphemeBreaker.State();
        for (String chunk : List.of("🇺", "🇸🇨", "🇳")) {
            chunk.codePoints().forEach(cp -> assertEquals(cp == 0x1f1fa || cp == 0x1f1e8, state.accept(cp)));
        }
        assertTrue(state.accept(0x1f468));
        assertFalse(state.accept(0xfe0f));
        assertFalse(state.accept(0x200d));
        assertFalse(state.accept(0x1f469));
        state.reset();
        assertTrue(state.accept(0x0300));
    }
}
