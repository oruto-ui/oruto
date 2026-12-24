package cloud.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.text.*;

/// Justification, line edges and mixed-size baselines.
@NotNullByDefault
final class JustifyAndMixedBaselineTest {
    /// Aligns at a non-integral number of fixed advances.
    private static TextLayoutResult layout(TextParagraph paragraph) {
        return new TextLayoutEngine().layout(paragraph,
                new TextLayoutConstraints(53, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.JUSTIFY, 0, 64));
    }

    /// Gaps contribute to both the visual run and selectable geometry.
    @Test void gaps() {
        for (String sample : new String[]{"a b c d", "\u4e2d\u6587\u65e5\u672c\u4e2d"}) {
            var result = layout(TextParagraph.of(sample, TestFontBuilder.style()));
            assertEquals(53, result.lines().getFirst().bounds().width(), .01);
            assertTrue(result.lines().getLast().bounds().width() < 53);
            assertEquals(53, result.selectionRects(0, sample.startsWith("a") ? 3 : 4).getFirst().width(), .01);
            assertEquals(0, result.hitTest(1, 1).utf16Offset());
        }
        assertEquals(36, layout(TextParagraph.of("a b\nc", TestFontBuilder.style())).lines().getFirst().bounds().width());
    }

    /// Smaller runs share the alphabetic baseline.
    @Test void baseline() {
        var style = TestFontBuilder.style();
        var result = layout(TextParagraph.builder().append("a", style)
                .append("b", TextStyle.builder(style.fonts(), 12).build()).build());
        assertEquals(result.glyphRuns().getFirst().yOffset(0), result.glyphRuns().getLast().yOffset(0));
    }
}
