package org.glavo.oruto.text.tests;

import static org.glavo.oruto.text.tests.TestFontBuilder.style;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Locale;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDictionaries;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 107D per-line {@link LineExclusion} regions and pluggable dictionary SPIs.
@NotNullByDefault
final class LineExclusionAndDictionaryTest {
    private static final float EPS = 0.05f;
    private static final float FONT_SIZE = 16f;

    private static TextLayoutConstraints constraints(float width) {
        return new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                TextAlign.START, 0, 64);
    }

    @Test
    void leadingExclusionShiftsEarlyLinesAndExpandsBackAfterClearingFloat() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).lineHeightMultiplier(1.25f).build();
        String text = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau";
        var excl = new LineExclusion(0f, 0f, 120f, 40f);
        var result = new TextLayoutEngine().layout(
                TextParagraph.of(text, st),
                constraints(300f).withExclusions(List.of(excl))
        );

        assertTrue(result.lines().size() >= 4, "Expected at least 4 wrapped lines");
        boolean sawExcluded = false;
        boolean sawCleared = false;
        for (var line : result.lines()) {
            var b = line.bounds();
            if (b.y() < 40f) {
                sawExcluded = true;
                assertTrue(b.x() >= 120f - EPS, "Line overlapping exclusion must start at x >= 120, was " + b.x());
                assertTrue(b.width() <= 180f + EPS, "Line overlapping exclusion must fit inside <= 180dp, was " + b.width());
                var caret = result.caretFor(new TextPosition(line.startUTF16(), CaretAffinity.DOWNSTREAM));
                assertEquals(b.x(), caret.start().x(), EPS);
                assertEquals(line.startUTF16(), result.hitTest(caret.start().x() + 0.1f, b.y() + 1f).utf16Offset());
            } else {
                sawCleared = true;
                assertEquals(0f, b.x(), EPS, "Cleared line must return to x == 0");
                assertTrue(b.width() <= 300f + EPS);
            }
        }
        assertTrue(sawExcluded && sawCleared, "Expected both excluded and full-width cleared lines");
    }

    @Test
    void trailingExclusionAndFullWidthObstacleJumpCleanly() {
        var st = TextStyle.builder(style().fonts(), FONT_SIZE).lineHeightMultiplier(1.25f).build();
        String text = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu";
        var trailing = new LineExclusion(180f, 0f, 120f, 40f);
        var trailed = new TextLayoutEngine().layout(
                TextParagraph.of(text, st),
                constraints(300f).withExclusions(List.of(trailing))
        );
        var first = trailed.lines().getFirst().bounds();
        assertEquals(0f, first.x(), EPS);
        assertTrue(first.maxX() <= 180f + EPS, "Trailing exclusion must cap line end at 180dp");

        // Full-width obstacle pushes line 0 cleanly below y == 50 without infinite looping.
        var fullBlock = new LineExclusion(0f, 0f, 300f, 50f);
        var jumped = new TextLayoutEngine().layout(
                TextParagraph.of("hello world", st),
                constraints(300f).withExclusions(List.of(fullBlock))
        );
        assertFalse(jumped.lines().isEmpty());
        assertTrue(jumped.lines().getFirst().bounds().y() >= 50f - EPS,
                "Full-width obstacle must push text cleanly below blockEnd=50");
    }

    @Test
    void builtInEnglishHyphenationWorksOutOfTheBoxUnderHyphensAuto() {
        var hyphenator = TextDictionaries.resolveHyphenator(Locale.ENGLISH);
        assertNotNull(hyphenator, "Built-in English fallback must resolve automatically");
        int[] points = hyphenator.hyphenationPoints("internationalization", Locale.ENGLISH);
        assertTrue(points.length > 0, "Expected automatic English hyphenation points for 'internationalization'");

        var st = TextStyle.builder(style().fonts(), FONT_SIZE).build();
        var result = new TextLayoutEngine().layout(
                TextParagraph.of("internationalization", st),
                constraints(120f).withHyphens(Hyphens.AUTO)
        );
        assertTrue(result.lines().size() >= 2,
                "Expected 'internationalization' to wrap across lines automatically under Hyphens.AUTO");
        assertNotNull(TextDictionaries.resolveComplexLineBreaker());
    }
}
