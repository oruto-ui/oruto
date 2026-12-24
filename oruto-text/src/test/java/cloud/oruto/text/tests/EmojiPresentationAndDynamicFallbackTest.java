package cloud.oruto.text.tests;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.text.*;
import cloud.oruto.text.unicode.UnicodeProperties;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Presentation rules and lazy discovery with in-memory faces.
@NotNullByDefault
final class EmojiPresentationAndDynamicFallbackTest {
    /// Shapes one unwrapped line.
    private static TextLayoutResult layout(String text, FontFallbackChain chain) {
        return new TextLayoutEngine().layout(TextParagraph.of(text, TextStyle.builder(chain, 20).build()),
                new TextLayoutConstraints(500, WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START, 1, 1));
    }

    /// Selectors override Unicode defaults and fixed order.
    @Test void presentation() {
        var plain = new FontEntry(new FontResourceId(1), new TestFontBuilder().presentation(false).build());
        var color = new FontEntry(new FontResourceId(2), new TestFontBuilder().presentation(true).build());
        for (var chain : List.of(FontFallbackChain.of(color, plain), FontFallbackChain.of(plain, color))) {
            for (int cp : new int[] {0x1f600, 0x1f680, 0x2705, 0xa9, 0x2764, 0x2122}) {
                boolean emoji = cp == 0x1f600 || cp == 0x1f680 || cp == 0x2705;
                assertEquals(emoji, UnicodeProperties.isEmojiPresentation(cp));
                assertSame(emoji ? color : plain, chain.resolve(cp));
                var text = Character.toString(cp);
                assertEquals(plain.id(), layout(text + "\ufe0e", chain).glyphRuns().getFirst().fontId());
                assertEquals(color.id(), layout(text + "\ufe0f", chain).glyphRuns().getFirst().fontId());
            }
        }
    }

    /// A missing glyph is looked up once per presentation, including misses.
    @Test void discovery() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var fallback = new FontEntry(new FontResourceId(2), TestFontBuilder.face());
        var count = new AtomicInteger();
        var chain = new FontFallbackChain(List.of(primary), (cp, emoji) -> {
            count.incrementAndGet();
            return cp == 0x4e2d ? fallback : null;
        });
        for (int i = 0; i < 3; i++) {
            assertSame(primary, chain.resolve('a'));
            assertSame(fallback, chain.resolve(0x4e2d));
            assertSame(fallback, chain.resolve(0x4e2d, true));
            assertSame(primary, chain.resolve(0x1f680));
        }
        assertEquals(3, count.get());
        var runs = layout("\u4e2d , \u4e2d", chain).glyphRuns();
        assertEquals(1, runs.size());
        assertEquals(fallback.id(), runs.getFirst().fontId());
        assertEquals(3, count.get());
    }

    /// Bridging neutral punctuation preserves right-to-left order and leaves strong text alone.
    @Test void bidiNeutrals() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var fallback = new FontEntry(new FontResourceId(2), TestFontBuilder.face());
        var chain = FontFallbackChain.of(primary, fallback);
        var result = layout("\u05d0 , \u05d1", chain);
        var runs = result.glyphRuns();
        assertEquals(1, runs.size());
        assertEquals(fallback.id(), runs.getFirst().fontId());
        assertEquals(4, result.positionedGlyphRuns().getFirst().cluster(0));
        assertEquals(0, result.positionedGlyphRuns().getFirst().cluster(4));
        var mixed = layout("\u05d0A\u05d1", chain).glyphRuns();
        assertEquals(3, mixed.size());
        assertEquals(primary.id(), mixed.get(1).fontId());
    }
}
