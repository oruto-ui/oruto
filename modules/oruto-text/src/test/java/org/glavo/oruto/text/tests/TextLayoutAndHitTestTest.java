package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.InlineEmbed;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.text.WritingMode.*;
import static org.junit.jupiter.api.Assertions.*;

/// Line edges, physical caret positions and selection geometry on both axes.
@NotNullByDefault
final class TextLayoutAndHitTestTest {
    /// Uniform 12-unit advances, 24-unit line boxes and an 18-unit alphabetic baseline.
    private final TextStyle style = TestFontBuilder.style();
    /// One workspace across unrelated paragraphs.
    private final TextLayoutEngine engine = new TextLayoutEngine();

    /// Applies an explicit line measure.
    private TextLayoutResult layout(String text, float measure, WritingMode mode, TextAlign align) {
        return engine.layout(TextParagraph.of(text, style),
                new TextLayoutConstraints(measure, mode, TextDirection.AUTO, align, 42, 32));
    }

    /// Recovers both neighboring caret positions including bidi transitions and soft wraps.
    private static void roundTrip(TextLayoutResult result, int end) {
        for (int p = 0;;) {
            for (var affinity : CaretAffinity.values()) {
                var m = result.caretFor(new TextPosition(p, affinity));
                float x = (m.start().x() + m.end().x()) / 2;
                float y = (m.start().y() + m.end().y()) / 2;
                assertEquals(p, result.hitTest(x, y).utf16Offset(), m.toString());
            }
            if (p == end) break;
            int q = result.nextGraphemeOffset(p);
            assertTrue(q > p && q <= end);
            assertEquals(p, result.previousGraphemeOffset(q));
            p = q;
        }
    }

    /// Greedy wrapping and a forced split through a two-component ligature.
    @Test
    void reshapesBothSides() {
        var words = layout("AA BB", 48, HORIZONTAL_TB, TextAlign.START);
        assertEquals(3, words.lines().getFirst().endUtf16());
        assertEquals(2, words.lines().size());
        assertEquals(42, words.revision());
        assertEquals(18, words.firstBaseline());
        assertEquals(42, words.lastBaseline());
        roundTrip(words, 5);
        var split = layout("fi", 7, HORIZONTAL_TB, TextAlign.START);
        assertEquals(2, split.lines().size());
        assertEquals('f', split.glyphRuns().getFirst().glyphId(0));
        assertEquals('i', split.glyphRuns().getLast().glyphId(0));
        assertEquals(12, split.lines().getFirst().bounds().width());
        var broken = layout("\u0628\u0628\u0628", 24, HORIZONTAL_TB, TextAlign.START);
        assertEquals(608, broken.glyphRuns().getFirst().glyphId(0));
        assertEquals(408, broken.glyphRuns().getFirst().glyphId(1));
        assertEquals(308, broken.glyphRuns().getLast().glyphId(0));
        roundTrip(broken, 3);
        var emoji = layout("👨‍👩‍👦A", 5, HORIZONTAL_TB, TextAlign.START);
        assertEquals(8, emoji.lines().getFirst().endUtf16());
        roundTrip(emoji, 9);
    }

    /// Alignment includes logical RTL start and physical left.
    @Test
    void alignsAndPreservesEmptyLines() {
        assertEquals(0, layout("A", 60, HORIZONTAL_TB, TextAlign.START).lines().getFirst().bounds().x());
        assertEquals(24, layout("A", 60, HORIZONTAL_TB, TextAlign.CENTER).lines().getFirst().bounds().x());
        assertEquals(48, layout("A", 60, HORIZONTAL_TB, TextAlign.END).lines().getFirst().bounds().x());
        assertEquals(48, layout("\u05d0", 60, HORIZONTAL_TB, TextAlign.START).lines().getFirst().bounds().x());
        assertEquals(0, layout("\u05d0", 60, HORIZONTAL_TB, TextAlign.LEFT).lines().getFirst().bounds().x());
        var mixed = layout("A\n\u05d0", 60, HORIZONTAL_TB, TextAlign.START);
        assertEquals(48, mixed.lines().getLast().bounds().x());
        var blank = layout("A\r\n\n", 60, HORIZONTAL_TB, TextAlign.CENTER);
        assertEquals(3, blank.lines().size());
        roundTrip(blank, 4);
        roundTrip(layout("", 0, HORIZONTAL_TB, TextAlign.END), 0);
    }

    /// A placement can be hit on either side but never entered.
    @Test
    void inlineObjectAndColors() {
        var badge = new InlineEmbed(7, 16, 16, 12);
        var second = TextStyle.builder(style.fonts(), 20).styleTag(3).color(Color.WHITE).build();
        var builder = TextParagraph.builder().append("A", style).appendEmbed(badge).append("B", second);
        var paragraph = builder.build();
        builder.append("C", style);
        var result = engine.layout(paragraph, new TextLayoutConstraints(100, HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 8, 2));
        assertEquals("A\ufffcB", paragraph.text());
        assertEquals(new Rect(12, 6, 16, 16), result.inlineEmbeds().getFirst().bounds());
        assertEquals(1, result.hitTest(13, 14).utf16Offset());
        assertEquals(2, result.hitTest(27, 14).utf16Offset());
        assertEquals(Color.WHITE, result.positionedGlyphRuns().getLast().color());
        assertEquals(3, result.positionedGlyphRuns().getLast().style().styleTag());
        assertThrows(UnsupportedOperationException.class, result.lines()::clear);
        roundTrip(result, 3);
    }

    /// A logical selection can consist of disjoint physical pieces.
    @Test
    void bidiAndLigatureCarets() {
        var result = layout("fi\u05d0\u05d1Z👨‍👩‍👦", 200, HORIZONTAL_TB, TextAlign.START);
        assertEquals(6, result.caretFor(new TextPosition(1, CaretAffinity.DOWNSTREAM)).start().x());
        assertNotNull(result.caretFor(new TextPosition(2, CaretAffinity.UPSTREAM)).secondaryStart());
        assertEquals(List.of(new Rect(6, 0, 6, 24), new Rect(24, 0, 12, 24)), result.selectionRects(1, 3));
        roundTrip(result, 13);
        roundTrip(layout("A\u05d0", 100, HORIZONTAL_TB, TextAlign.START), 2);
        roundTrip(layout("fi\u05d0\u05d12", 100, HORIZONTAL_TB, TextAlign.START), 5);
    }

    /// Central baseline and column order are independent of inline direction.
    @Test
    void orthogonalColumns() {
        var mong = layout("\u1820\u1821\u1822\u1823", 24, VERTICAL_LR, TextAlign.START);
        assertEquals(12, mong.firstBaseline());
        assertEquals(36, mong.lastBaseline());
        assertEquals(12, mong.glyphRuns().getFirst().yOffset(1));
        assertEquals(List.of(new Rect(0, 12, 24, 12), new Rect(24, 0, 24, 12)), mong.selectionRects(1, 3));
        roundTrip(mong, 4);
        roundTrip(layout("\u1820\u180e\u1821", 80, VERTICAL_LR, TextAlign.START), 3);
        roundTrip(layout("A\u200b\u2060B", 80, HORIZONTAL_TB, TextAlign.START), 4);
        var cjk = layout("中文日本", 40, VERTICAL_RL, TextAlign.START);
        assertEquals(36, cjk.firstBaseline());
        assertEquals(12, cjk.lastBaseline());
        assertEquals(List.of(new Rect(24, 20, 24, 20), new Rect(0, 0, 24, 20)), cjk.selectionRects(1, 3));
        var m = cjk.caretFor(new TextPosition(1, CaretAffinity.DOWNSTREAM));
        assertEquals(20, m.start().y());
        assertEquals(m.start().y(), m.end().y());
        roundTrip(cjk, 4);
    }

    /// A soft opportunity before a shaping chunk boundary protects a crossing ligature.
    @Test
    void keepsWordsTogetherAcrossChunks() {
        String text = "A".repeat(4094) + " fi";
        var result = layout(text, Float.POSITIVE_INFINITY, HORIZONTAL_TB, TextAlign.START);
        assertEquals(1, result.lines().size());
        assertEquals(160, result.glyphRuns().getLast().glyphId(0));
    }

    /// Long ASCII lines are bounded without truncating source ranges.
    @Test
    void chunkBudget() {
        var face = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var grid = TextStyle.builder(FontFallbackChain.of(face), 20).build();
        String input = "x".repeat(3 * 4096 + 500);
        var result = engine.layout(TextParagraph.of(input, grid), new TextLayoutConstraints(
                Float.POSITIVE_INFINITY, HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START, 10, 3));
        assertEquals(input.length(), result.lines().getLast().endUtf16());
        assertTrue(result.lines().stream().allMatch(l -> l.endUtf16() - l.startUtf16() <= 3 * 4096));
        assertEquals(input.length(), result.glyphRuns().stream().mapToInt(GlyphRun::glyphCount).sum());
    }

    /// RTL trailing spaces hang past the line box start edge, while NBSP and space-before-! wrap together.
    @Test
    void hangingSpaceRules() {
        var rtl = layout("\u05d0\u05d1 ", 24, HORIZONTAL_TB, TextAlign.START);
        assertEquals(1, rtl.lines().size());
        assertEquals(0f, rtl.lines().getFirst().bounds().x());
        assertEquals(24f, rtl.lines().getFirst().bounds().width());
        var nbsp = layout("AA\u00A0B", 30, HORIZONTAL_TB, TextAlign.START);
        assertEquals(2, nbsp.lines().size());
        var bang = layout("AA !", 30, HORIZONTAL_TB, TextAlign.START);
        assertEquals(2, bang.lines().size());
    }
}
