package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.text.*;

@NotNullByDefault
final class RubyAndTateChuYokoTest {
    private static TextLayoutResult layout(TextParagraph paragraph, WritingMode mode) {
        return new TextLayoutEngine().layout(paragraph,
                new TextLayoutConstraints(100, mode, TextDirection.LTR, TextAlign.START, 0, 64));
    }

    @Test void ruby() {
        var paragraph = TextParagraph.builder().appendRuby("a", TestFontBuilder.style(), new RubyAnnotation("abcd")).build();
        var result = layout(paragraph, WritingMode.HORIZONTAL_TB);
        var spans = result.positionedGlyphRuns();
        assertEquals(24, result.lines().getFirst().bounds().width());
        assertEquals(6, spans.getFirst().x());
        assertTrue(spans.getLast().y() < spans.getFirst().y());
        var vertical = layout(paragraph, WritingMode.VERTICAL_RL).positionedGlyphRuns();
        assertTrue(vertical.getLast().x() > vertical.getFirst().x());
        assertEquals(1, vertical.getLast().clusterEnd(0));
    }

    @Test void horizontalDigits() {
        var style = TextStyle.builder(TestFontBuilder.style().fonts(), 20).combineUpright(true).build();
        var result = layout(TextParagraph.of("2026", style), WritingMode.VERTICAL_RL);
        assertEquals(20, result.lines().getFirst().bounds().height());
        var span = result.positionedGlyphRuns().getFirst();
        assertTrue(span.glyphRun().verticalLayout());
        assertEquals(20, span.horizontalScale() * 48, .001);
        assertEquals(span.glyphRun().yOffset(0), span.glyphRun().yOffset(3));
    }

    @Test void underAndWrapped() {
        var style = TestFontBuilder.style();
        var paragraph = TextParagraph.builder().append("xy", style)
                .appendRuby("ab", style, new RubyAnnotation("reading", .5f, RubyPosition.UNDER)).build();
        var result = new TextLayoutEngine().layout(paragraph, new TextLayoutConstraints(45,
                WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0, 64));
        assertEquals(2, result.lines().getFirst().endUtf16());
        assertEquals(42, result.lines().getLast().bounds().width());
        assertTrue(result.positionedGlyphRuns().getLast().y() > result.lastBaseline());
    }
}
