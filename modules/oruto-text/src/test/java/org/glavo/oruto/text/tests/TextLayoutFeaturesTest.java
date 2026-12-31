package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.text.*;
import java.nio.ByteBuffer;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Justification, mixed baselines, overflow ellipsis, decorations, synthetic styles, and mark invariants.
@NotNullByDefault
final class TextLayoutFeaturesTest {
    private static TextLayoutResult justify(TextParagraph paragraph, float width) {
        return new TextLayoutEngine().layout(paragraph,
                new TextLayoutConstraints(width, WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.JUSTIFY, 0, 64));
    }

    private static TextLayoutResult ellipsis(String text, float width, int lines, TextOverflow overflow) {
        var primary = new FontEntry(new FontResourceId(1), TestFontBuilder.face());
        var fallback = new FontEntry(new FontResourceId(2), new TestFontBuilder().presentation(false).build());
        var style = TextStyle.builder(FontFallbackChain.of(primary, fallback), 20).build();
        return new TextLayoutEngine().layout(TextParagraph.of(text, style), new TextLayoutConstraints(width,
                WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START, 1, 1).withMaxLines(lines)
                .withOverflow(overflow));
    }

    @Test
    void justifyAndMixedBaseline() {
        for (String sample : new String[]{"a b c d", "\u4e2d\u6587\u65e5\u672c\u4e2d"}) {
            var result = justify(TextParagraph.of(sample, TestFontBuilder.style()), 53);
            assertEquals(53, result.lines().getFirst().bounds().width(), .01);
            assertTrue(result.lines().getLast().bounds().width() < 53);
            assertEquals(53, result.selectionRects(0, sample.startsWith("a") ? 3 : 4).getFirst().width(), .01);
            assertEquals(0, result.hitTest(1, 1).utf16Offset());
        }
        assertEquals(36, justify(TextParagraph.of("a b\nc", TestFontBuilder.style()), 53).lines().getFirst().bounds().width());
        var style = TestFontBuilder.style();
        var mixed = justify(TextParagraph.builder().append("a", style)
                .append("b", TextStyle.builder(style.fonts(), 12).build()).build(), 53);
        assertEquals(mixed.glyphRuns().getFirst().yOffset(0), mixed.glyphRuns().getLast().yOffset(0));

        // RTL justification with a combining mark keeps the mark anchored to its base glyph.
        var rtl = justify(TextParagraph.of("\u05d0\u0301 \u05d1\n\u05d2", style), 48);
        var run = rtl.glyphRuns().getFirst();
        int baseIdx = -1, markIdx = -1;
        for (int i = 0; i < run.glyphCount(); i++) {
            if (run.glyphId(i) == 130) baseIdx = i;
            if (run.glyphId(i) == 2) markIdx = i;
        }
        assertTrue(baseIdx >= 0 && markIdx >= 0);
        assertEquals(2f, run.xOffset(markIdx) - run.xOffset(baseIdx), 0.01f);
    }

    @Test
    void overflowEllipsis() {
        assertFalse(ellipsis("ABC", 36, 1, TextOverflow.ELLIPSIS).truncated());
        var clip = ellipsis("ABCDEF", 36, 1, TextOverflow.CLIP);
        assertTrue(clip.truncated());
        assertEquals(3, clip.lines().getFirst().endUTF16());
        assertEquals(1, clip.glyphRuns().size());
        var result = ellipsis("ABCDEF", 36, 1, TextOverflow.ELLIPSIS);
        assertTrue(result.truncated());
        assertEquals(2, result.lines().getFirst().endUTF16());
        assertEquals(36, result.lines().getFirst().bounds().width());
        assertEquals(171, result.glyphRuns().getLast().glyphId(0));
        assertEquals(24, result.glyphRuns().getLast().xOffset(0));
        assertEquals(5, ellipsis("A longword", 72, 1, TextOverflow.ELLIPSIS).lines().getFirst().endUTF16());
        var multi = ellipsis("AB\nCD   \nEF", 60, 2, TextOverflow.ELLIPSIS);
        assertTrue(multi.truncated());
        assertEquals(2, multi.lines().size());
        assertEquals(5, multi.lines().getLast().endUTF16());
        assertEquals(36, multi.lines().getLast().bounds().width());
        assertEquals(171, multi.glyphRuns().getLast().glyphId(0));

        assertEquals(1, ellipsis("\u4e2d\u6587\u65e5\u672c", 24, 1, TextOverflow.ELLIPSIS).lines().getFirst().endUTF16());
        var rtl = ellipsis("\u05d0\u05d1\u05d2\u05d3", 36, 1, TextOverflow.ELLIPSIS);
        assertEquals(171, rtl.glyphRuns().getFirst().glyphId(0));
        assertEquals(0, rtl.glyphRuns().getFirst().xOffset(0));
        assertEquals(12, rtl.glyphRuns().getLast().xOffset(0));
        var family = ellipsis("\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc66ABC", 10, 1, TextOverflow.ELLIPSIS);
        assertEquals(0, family.lines().getFirst().endUTF16());
        assertEquals(1, family.glyphRuns().size());
        assertEquals(171, family.glyphRuns().getFirst().glyphId(0));

        var periods = new TextLayoutEngine().layout(TextParagraph.of("ABCDE", TestFontBuilder.style()),
                new TextLayoutConstraints(48, WritingMode.HORIZONTAL_TB, TextDirection.AUTO, TextAlign.START,
                        1, 1, 1, TextOverflow.ELLIPSIS, Hyphens.MANUAL, null, java.util.Locale.ENGLISH,
                        TextBaseline.AUTO, ParagraphFormat.DEFAULT));
        assertEquals(3, periods.glyphRuns().getLast().glyphCount());
        assertEquals('.', periods.glyphRuns().getLast().glyphId(0));
        assertEquals(48, periods.lines().getFirst().bounds().width());

        var mixed = ellipsis("\u05d0ABCDEF", 48, 1, TextOverflow.ELLIPSIS);
        assertEquals(171, mixed.glyphRuns().getFirst().glyphId(0));
        assertEquals(0, mixed.glyphRuns().getFirst().xOffset(0));
        assertEquals(3, mixed.lines().getFirst().endUTF16());
        var narrow = ellipsis("A\nBCD", 12, 2, TextOverflow.ELLIPSIS);
        assertTrue(narrow.truncated());
        assertEquals(2, narrow.lines().size());
        assertEquals(2, narrow.lines().getLast().endUTF16());
        assertEquals(171, narrow.glyphRuns().getLast().glyphId(0));
        assertTrue(ellipsis("A\n", 48, 1, TextOverflow.ELLIPSIS).truncated());
    }

    @Test
    void decorationsSynthesisAndSkipInkEdgeCases() {
        var font = new FontEntry(new FontResourceId(1), new TestFontBuilder().decorations().build());
        var style = TextStyle.builder(FontFallbackChain.of(font), 20).build();
        var engine = new TextLayoutEngine();
        var constraints = new TextLayoutConstraints(100, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 1, 1);
        assertTrue(engine.layout(TextParagraph.of("ab", style), constraints).decorations().isEmpty());
        var decorated = engine.layout(TextParagraph.of("ab", style.withDecoration(
                TextDecoration.of(TextDecorationLine.values()).withStyle(TextDecorationStyle.WAVY)
                        .withColor(Color.WHITE).withThicknessScale(2)).withWeight(450)), constraints);
        assertEquals(3, decorated.decorations().size());
        for (var segment : decorated.decorations()) {
            assertEquals(Color.WHITE, segment.color());
            assertEquals(TextDecorationStyle.WAVY, segment.style());
            assertEquals(24, segment.width());
            assertEquals(segment.line() == TextDecorationLine.STRIKETHROUGH ? 3 : 2, segment.thickness());
            float offset = switch (segment.line()) {
                case UNDERLINE -> 2;
                case STRIKETHROUGH -> -6;
                case OVERLINE -> -16;
            };
            assertEquals(decorated.firstBaseline() + offset, segment.y());
        }

        // Positive underlinePosition puts low >= high relative to the baseline; skip-ink must not throw.
        var highUnderline = new FontEntry(new FontResourceId(2), new TestFontBuilder().table("post",
                ByteBuffer.allocate(32).putInt(0x30000).put(8, TestFontBuilder.words(500, 50)).array()).build());
        var highStyle = TextStyle.builder(FontFallbackChain.of(highUnderline), 20)
                .decoration(TextDecoration.UNDERLINE.withSkipInk(true)).build();
        assertFalse(engine.layout(TextParagraph.of("ab", highStyle), constraints).decorations().isEmpty());

        // Synthetic bold and oblique survive monospace fast path.
        var ascii = new FontEntry(new FontResourceId(3), new TestFontBuilder().asciiOnly().build());
        var regular = engine.layout(TextParagraph.of("ab", TextStyle.builder(FontFallbackChain.of(ascii), 20).build()), constraints);
        var synthesized = new FontEntry(ascii.id(), ascii.face(), true, .2f);
        var synth = engine.layout(TextParagraph.of("ab", TextStyle.builder(FontFallbackChain.of(synthesized), 20).build()), constraints);
        var run = synth.glyphRuns().getFirst();
        assertTrue(run.syntheticBold());
        assertEquals(.2f, run.syntheticObliqueSkew());
        assertNotEquals(regular.glyphRuns().getFirst(), run);
        assertEquals(25.2f, synth.lines().getFirst().bounds().width(), .001f);
        assertEquals(12.6f, run.xOffset(1), .001f);
    }

    @Test
    void zwnjPreventsMarkReorderingAcrossBarrier() {
        var font = new TestFontBuilder().script("e\u0301\u0323", java.util.Map.of()).build();
        var style = TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), font)), 20).build();
        var result = new TextLayoutEngine().layout(TextParagraph.of("e\u0301\u200c\u0323", style),
                new TextLayoutConstraints(100, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 1, 1));
        var run = result.glyphRuns().getFirst();
        // U+0301 (glyph 11, ccc 230) must stay before U+0323 (glyph 12, ccc 220) because ZWNJ acts as a barrier.
        assertEquals(11, run.glyphId(1));
        assertEquals(12, run.glyphId(2));
    }
}
