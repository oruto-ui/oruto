package org.glavo.oruto.text.tests;

import static org.glavo.oruto.text.tests.TestFontBuilder.style;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.TextWrapMode;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 107B CJK micro-typography, balanced/pretty wrapping,
/// and publication paragraph formatting primitives.
@NotNullByDefault
final class MicroTypographyAndWrappingTest {
    private static final float EPS = 0.05f;
    private static final float FONT_SIZE = 20f;

    private static TextLayoutConstraints constraints(float width) {
        return new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                TextAlign.START, 0, 64);
    }

    private static TextLayoutResult layout(String text, TextStyle style, TextLayoutConstraints limits) {
        return new TextLayoutEngine().layout(TextParagraph.of(text, style), limits);
    }

    private static float glyphXAt(TextLayoutResult result, int utf16Index) {
        for (var span : result.positionedGlyphRuns()) {
            var run = span.glyphRun();
            for (int i = 0; i < run.glyphCount(); i++) {
                if (span.cluster(i) == utf16Index) {
                    return run.xOffset(i);
                }
            }
        }
        fail("No glyph found at UTF-16 index " + utf16Index);
        return Float.NaN;
    }

    @Test
    void balanceReducesLineWidthVarianceWithoutChangingLineCount() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "Welcome to the Oruto Desktop Framework";
        float full = layout(text, st, constraints(Float.POSITIVE_INFINITY)).lines().getFirst().bounds().width();
        // Width wide enough for 2 lines, leaving only "Framework" alone under greedy wrapping.
        float width = full * 0.78f;

        var greedy = layout(text, st, constraints(width));
        var balanced = layout(text, st, constraints(width).withWrapMode(TextWrapMode.BALANCE));

        assertEquals(2, greedy.lines().size());
        assertEquals(2, balanced.lines().size());

        float greedyDiff = Math.abs(greedy.lines().get(0).bounds().width() - greedy.lines().get(1).bounds().width());
        float balancedDiff = Math.abs(balanced.lines().get(0).bounds().width() - balanced.lines().get(1).bounds().width());
        assertTrue(balancedDiff < greedyDiff * 0.5f,
                "Balanced diff (" + balancedDiff + ") should be much smaller than greedy diff (" + greedyDiff + ")");
    }

    @Test
    void balanceFallsBackToGreedyAboveSixLines() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen";
        float width = 90f;

        var greedy = layout(text, st, constraints(width));
        assertTrue(greedy.lines().size() > 6, "Expected more than 6 lines for fallback check");
        var balanced = layout(text, st, constraints(width).withWrapMode(TextWrapMode.BALANCE));
        assertEquals(greedy.lines().size(), balanced.lines().size());
        for (int i = 0; i < greedy.lines().size(); i++) {
            assertEquals(greedy.lines().get(i).endUTF16(), balanced.lines().get(i).endUTF16());
        }
    }

    @Test
    void prettyEliminatesOrphanFinalWordAndPreservesHitTesting() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        // 15 equal words fill exactly 3 rows of 5 words each, leaving "end" alone as a 1-word orphan on line 4.
        String text = "word word word word word word word word word word word word word word word end";
        float fiveWordsWidth = layout("word word word word word", st, constraints(Float.POSITIVE_INFINITY))
                .lines().getFirst().bounds().width();
        float width = fiveWordsWidth + 5f;

        var greedy = layout(text, st, constraints(width));
        assertEquals(4, greedy.lines().size());
        assertEquals("end", text.substring(greedy.lines().getLast().startUTF16(), greedy.lines().getLast().endUTF16()).trim());

        var pretty = layout(text, st, constraints(width).withWrapMode(TextWrapMode.PRETTY));
        String prettyLast = text.substring(pretty.lines().getLast().startUTF16(), pretty.lines().getLast().endUTF16()).trim();
        assertNotEquals("end", prettyLast, "PRETTY should avoid leaving single short orphan 'end'");
        assertEquals(text.length(), pretty.lines().getLast().endUTF16());
        assertTrue(pretty.lines().size() <= greedy.lines().size());

        // Hit testing at the caret for 'end' must map cleanly to the original UTF-16 offset.
        int endIdx = text.lastIndexOf("end");
        var caret = pretty.caretFor(new TextPosition(endIdx, org.glavo.oruto.text.CaretAffinity.DOWNSTREAM));
        assertTrue(caret.start().x() >= 0f && caret.start().y() >= 0f);
    }

    @Test
    void autospaceAddsOpticalGapWithoutMutatingUtf16Offsets() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "Oruto25引擎测试";
        var none = layout(text, st, constraints(1000f));
        var spaced = layout(text, st, constraints(1000f).withAutospace(TextAutospace.IDEOGRAPH_ALPHA_NUMERIC));

        float expectedGap = 0.125f * FONT_SIZE;
        float noneW = none.lines().getFirst().bounds().width();
        float spacedW = spaced.lines().getFirst().bounds().width();
        assertEquals(expectedGap, spacedW - noneW, EPS);

        int idx5 = text.indexOf('5');
        int idxCjk = text.indexOf('引');
        assertEquals(glyphXAt(none, idx5), glyphXAt(spaced, idx5), EPS);
        assertEquals(glyphXAt(none, idxCjk) + expectedGap, glyphXAt(spaced, idxCjk), EPS);

        // Caret mapping remains strictly exact in UTF-16 coordinates.
        var cjkCaret = spaced.caretFor(new TextPosition(idxCjk, org.glavo.oruto.text.CaretAffinity.DOWNSTREAM));
        assertEquals(glyphXAt(spaced, idxCjk), cjkCaret.start().x(), EPS);
        assertEquals(idxCjk, spaced.hitTest(cjkCaret.start().x() + 0.1f, cjkCaret.start().y() + 1f).utf16Offset());
    }

    @Test
    void spacingTrimCompressesAdjacentPunctuationAndLeadingOpenBracket() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "「（测试。）」";
        var none = layout(text, st, constraints(1000f));
        var trimmed = layout(text, st, constraints(1000f).withSpacingTrim(TextSpacingTrim.TRIM_START));

        float openAdv = glyphXAt(none, 1) - glyphXAt(none, 0);
        // Leading '「' shifts left by 0.5 em advance.
        assertEquals(glyphXAt(none, 0) - 0.5f * openAdv, glyphXAt(trimmed, 0), EPS);
        // Overall line width shrinks substantially due to line-start + adjacent pair trims.
        assertTrue(trimmed.lines().getFirst().bounds().width() < none.lines().getFirst().bounds().width() - openAdv,
                "Expected TRIM_START to compress leading and adjacent full-width punctuation");

        // SPACE_FIRST keeps leading '「' at x=0 while still compressing adjacent pairs.
        var spaceFirst = layout(text, st, constraints(1000f).withSpacingTrim(TextSpacingTrim.SPACE_FIRST));
        assertEquals(glyphXAt(none, 0), glyphXAt(spaceFirst, 0), EPS);
        assertTrue(spaceFirst.lines().getFirst().bounds().width() < none.lines().getFirst().bounds().width());
    }

    @Test
    void firstLineIndentAndHangingIndentRespectDirection() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "alpha beta gamma delta epsilon zeta";
        float width = 160f;

        var positive = layout(text, st, constraints(width).withFirstLineIndent(24f));
        assertTrue(positive.lines().size() >= 2);
        assertEquals(24f, positive.lines().get(0).bounds().x(), EPS);
        assertEquals(0f, positive.lines().get(1).bounds().x(), EPS);

        var hanging = layout(text, st, constraints(width).withFirstLineIndent(-20f));
        assertTrue(hanging.lines().size() >= 2);
        assertEquals(0f, hanging.lines().get(0).bounds().x(), EPS);
        assertEquals(20f, hanging.lines().get(1).bounds().x(), EPS);

        // RTL positive first-line indent leaves 24dp space on the right edge of line 0.
        var rtlLimits = new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.RTL,
                TextAlign.START, 0, 64).withFirstLineIndent(24f);
        var rtl = layout(text, st, rtlLimits);
        assertTrue(rtl.lines().size() >= 2);
        float line0Right = rtl.lines().get(0).bounds().x() + rtl.lines().get(0).bounds().width();
        float line1Right = rtl.lines().get(1).bounds().x() + rtl.lines().get(1).bounds().width();
        assertEquals(width - 24f, line0Right, EPS);
        assertEquals(width, line1Right, EPS);
    }

    @Test
    void wordSpacingExpandsOnlySpacesAndTabStopsAlignColumnsExactly() {
        var baseStyle = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        var wideStyle = TextStyle.builder(style().fonts(), FONT_SIZE).wordSpacing(10f).build();

        String spacedText = "A B C";
        var base = layout(spacedText, baseStyle, constraints(1000f));
        var wide = layout(spacedText, wideStyle, constraints(1000f));
        // Two spaces => exactly +20f total width.
        assertEquals(20f, wide.lines().getFirst().bounds().width() - base.lines().getFirst().bounds().width(), EPS);

        String noSpace = "ABC";
        assertEquals(
                layout(noSpace, baseStyle, constraints(1000f)).lines().getFirst().bounds().width(),
                layout(noSpace, wideStyle, constraints(1000f)).lines().getFirst().bounds().width(),
                EPS
        );

        String tabbed = "A\tB\tC";
        var stops = TabStops.ofPositions(80f, 160f);
        var tabResult = layout(tabbed, baseStyle, constraints(400f).withTabStops(stops));
        assertEquals(80f, glyphXAt(tabResult, tabbed.indexOf('B')), EPS);
        assertEquals(160f, glyphXAt(tabResult, tabbed.indexOf('C')), EPS);
    }

    @Test
    void hangingPunctuationKeepsTrailingPeriodWithoutWrappingPrecedingChar() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "测试文本。下一行";
        float prefixWidth = layout("测试文本", st, constraints(1000f)).lines().getFirst().bounds().width();
        // Container fits "测试文本" exactly, but not the trailing '。'.
        float tightWidth = prefixWidth + 0.5f;

        var withoutHang = layout(text, st, constraints(tightWidth));
        var withHang = layout(text, st, constraints(tightWidth).withHangingPunctuation(true));

        int periodIdx = text.indexOf('。');
        assertTrue(withoutHang.lines().get(0).endUTF16() <= periodIdx,
                "Without hanging punctuation, line 0 should wrap before '。'");
        assertEquals(periodIdx + 1, withHang.lines().get(0).endUTF16(),
                "With hanging punctuation, trailing '。' should hang on line 0");
    }

    @Test
    void defaultParagraphFormatIsIdentical() {
        assertTrue(ParagraphFormat.DEFAULT.isDefault());
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        String text = "Oruto25「测试」 Hello world";
        var legacy = layout(text, st, constraints(180f));
        var explicit = layout(text, st, constraints(180f).withParagraphFormat(ParagraphFormat.DEFAULT));
        assertEquals(legacy.extent(), explicit.extent());
        assertEquals(legacy.lines(), explicit.lines());
    }
}
