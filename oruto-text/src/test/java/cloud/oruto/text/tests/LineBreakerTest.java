package cloud.oruto.text.tests;

import cloud.oruto.text.unicode.BreakOpportunity;
import cloud.oruto.text.unicode.ComplexLineBreakProvider;
import cloud.oruto.text.unicode.LineBreaker;
import java.util.ArrayList;
import java.util.List;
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
}
