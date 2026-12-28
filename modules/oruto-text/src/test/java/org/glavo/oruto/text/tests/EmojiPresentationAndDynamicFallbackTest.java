package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.text.*;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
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

    /// Providers and presentation modes have independent positive and negative entries.
    @Test void cachedPresentations() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().script("Z", Map.of()).build());
        var alphabet = new StringBuilder().appendCodePoint(0).append('A').appendCodePoint(127).appendCodePoint(0x1f600);
        for (int cp = 0x4e00; cp <= 0x4e20; cp++) alphabet.appendCodePoint(cp);
        var face = new TestFontBuilder().script(alphabet.toString(), Map.of()).build();
        var regular = new FontEntry(new FontResourceId(2), face);
        var preferred = new FontEntry(new FontResourceId(3), face);
        var calls = new int[4];
        var chain = new FontFallbackChain(List.of(primary), (cp, emoji) -> {
            calls[emoji ? 1 : 0]++;
            return emoji ? regular : null;
        }, (cp, emoji) -> {
            calls[emoji ? 3 : 2]++;
            return !emoji && (cp & 1) == 0 ? preferred : primary;
        });
        alphabet.codePoints().forEach(cp -> {
            java.util.Arrays.fill(calls, 0);
            for (int i = 0; i < 3; i++) {
                assertSame((cp & 1) == 0 ? preferred : primary, chain.resolve(cp, false));
                assertSame(regular, chain.resolve(cp, true));
            }
            assertArrayEquals(new int[]{cp & 1, 1, 1, 1}, calls);
        });
    }

    /// A reset leaves ASCII intact and permits new non-ASCII hits and misses.
    @Test void boundedDiscovery() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().script("Z", Map.of()).build());
        var fallback = new FontEntry(new FontResourceId(2), new TestFontBuilder()
                .script("A\u4e00\u5200\u53ff", Map.of()).build());
        var calls = new AtomicInteger();
        var chain = new FontFallbackChain(List.of(primary), (cp, emoji) -> {
            calls.incrementAndGet();
            return fallback;
        });
        assertSame(fallback, chain.resolve('A', false));
        for (int cp = 0x4e00; cp < 0x5400; cp++) {
            var expected = cp == 0x4e00 || cp == 0x5200 || cp == 0x53ff ? fallback : primary;
            assertSame(expected, chain.resolve(cp, false));
            assertSame(expected, chain.resolve(cp, false));
        }
        assertSame(fallback, chain.resolve('A', false));
        assertSame(fallback, chain.resolve(0x5200, false));
        assertEquals(1537, calls.get());
        assertSame(fallback, chain.resolve(0x4e00, false));
        assertEquals(1538, calls.get());
    }

    /// Concurrent layout workers share both successful and failed discoveries.
    @Test void concurrentDiscovery() throws Exception {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().script("Z", Map.of()).build());
        var fallback = new FontEntry(new FontResourceId(2), TestFontBuilder.face());
        var calls = new AtomicInteger();
        var chain = new FontFallbackChain(List.of(primary), (cp, emoji) -> {
            calls.incrementAndGet();
            return emoji ? null : fallback;
        });
        Runnable lookup = () -> {
            assertSame(fallback, chain.resolve('A', false));
            assertSame(primary, chain.resolve('A', true));
            assertSame(fallback, chain.resolve(0x4e2d, false));
            assertSame(primary, chain.resolve(0x4e2d, true));
        };
        try (var pool = Executors.newFixedThreadPool(4)) {
            var results = java.util.stream.IntStream.range(0, 32).mapToObj(i -> pool.submit(lookup)).toList();
            for (var result : results) result.get();
        }
        assertEquals(4, calls.get());
    }

    /// An invalid scalar cannot alias a valid emoji or priority key.
    @Test void invalidScalars() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var fallback = new FontEntry(new FontResourceId(2), TestFontBuilder.face());
        var chain = new FontFallbackChain(List.of(primary), (cp, emoji) -> fallback);
        assertSame(fallback, chain.resolve(0x4e2d, true));
        for (int cp : new int[]{~0x4e2d, -1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertSame(primary, chain.resolve(cp, false));
        }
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

    /// Entire emoji sequences keep a single color face and logical cluster.
    @Test void clusters() {
        var ranges = TestFontBuilder.ints(49, 49, 49, 0x200d, 0x200d, 151, 0x20e3, 0x20e3, 152,
                0x1f1e6, 0x1f1ff, 201, 0x1f3fb, 0x1f3ff, 230, 0x1f44d, 0x1f44d, 240,
                0x1f466, 0x1f469, 250, 0x1f4bb, 0x1f4bb, 260);
        var map = TestFontBuilder.cat(TestFontBuilder.words(0, 1, 3, 10), TestFontBuilder.ints(12),
                TestFontBuilder.words(12, 0), TestFontBuilder.ints(16 + ranges.length, 0, 8), ranges);
        var liga = TestFontBuilder.lookup(4, 0, TestFontBuilder.words(1, 20, 1, 8, 1, 4, 175, 3, 151, 260, 1, 1, 253));
        var color = new TestFontBuilder().presentation(true).table("cmap", map).contextual("GSUB", liga, liga).build();
        var chain = FontFallbackChain.of(new FontEntry(new FontResourceId(1), TestFontBuilder.face()),
                new FontEntry(new FontResourceId(2), color));
        var style = TextStyle.builder(chain, 20).build();
        for (String text : new String[]{"\ud83d\udc69\u200d\ud83d\udcbb",
                "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66",
                "\ud83d\udc4d\ud83c\udffd", "\ud83c\udde8\ud83c\uddf3", "1\ufe0f\u20e3"}) {
            var result = new TextLayoutEngine().layout(TextParagraph.of(text, style),
                    new TextLayoutConstraints(120, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0, 64));
            assertEquals(1, result.glyphRuns().size());
            var span = result.positionedGlyphRuns().getFirst();
            assertEquals(new FontResourceId(2), span.glyphRun().fontId());
            if (text.endsWith("\ud83d\udcbb")) assertEquals(175, span.glyphRun().glyphId(0));
            for (int i = 0; i < span.glyphRun().glyphCount(); i++) {
                assertEquals(0, span.cluster(i));
                assertEquals(text.length(), span.clusterEnd(i));
                assertNotEquals(0, span.glyphRun().glyphId(i));
            }
        }
    }

    /// When a fixed entry only offers a monochrome glyph and preferColorEmoji is true, dynamic fallback is consulted.
    @Test void dynamicColorEmojiOverridesFixedMonochrome() {
        var mono = new FontEntry(new FontResourceId(1), new TestFontBuilder().presentation(false).build());
        var color = new FontEntry(new FontResourceId(2), new TestFontBuilder().presentation(true).build());
        var chain = new FontFallbackChain(List.of(mono), (cp, emoji) -> emoji && cp == 0x1f600 ? color : null);
        assertSame(color, chain.resolve(0x1f600, true));
        assertSame(mono, chain.resolve(0x1f600, false));
    }

    /// An unconsumed joiner must not appear as a standalone glyph.
    @Test void unconsumedJoiner() {
        var face = new TestFontBuilder().script("A\u200dB", java.util.Map.of());
        var run = face.shape("A\u200dB").glyphRuns().getFirst();
        assertEquals(2, run.glyphCount());
        assertEquals(10, run.glyphId(0));
        assertEquals(12, run.glyphId(1));
    }
}
