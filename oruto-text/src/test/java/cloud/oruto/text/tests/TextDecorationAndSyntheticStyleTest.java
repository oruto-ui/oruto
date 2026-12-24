package cloud.oruto.text.tests;

import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.text.*;
import cloud.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests use design-unit metrics from synthetic SFNT tables.
@NotNullByDefault
final class TextDecorationAndSyntheticStyleTest {
    /// Lays out a two-glyph sample.
    private static TextLayoutResult layout(TextStyle style) {
        return new TextLayoutEngine().layout(TextParagraph.of("ab", style),
                new TextLayoutConstraints(100, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 1, 1));
    }

    /// Stroke offsets respect Y-up design metrics and the line baseline.
    @Test void metrics() {
        var font = new FontEntry(new FontResourceId(1), new TestFontBuilder().decorations().build());
        var style = TextStyle.builder(FontFallbackChain.of(font), 20).build();
        assertTrue(layout(style).decorations().isEmpty());
        var result = layout(style.withDecoration(TextDecoration.of(TextDecorationLine.values())
                .withStyle(TextDecorationStyle.WAVY).withColor(Color.WHITE).withThicknessScale(2)).withWeight(450));
        assertEquals(3, result.decorations().size());
        for (var segment : result.decorations()) {
            assertEquals(Color.WHITE, segment.color());
            assertEquals(TextDecorationStyle.WAVY, segment.style());
            assertEquals(24, segment.width());
            assertEquals(segment.line() == TextDecorationLine.STRIKETHROUGH ? 3 : 2, segment.thickness());
            float offset = switch (segment.line()) {
                case UNDERLINE -> 2;
                case STRIKETHROUGH -> -6;
                case OVERLINE -> -16;
            };
            assertEquals(result.firstBaseline() + offset, segment.y());
        }
    }

    /// Synthetic styling survives the monospace path and contributes to advance and run identity.
    @Test void synthesis() {
        var font = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var regular = layout(TextStyle.builder(FontFallbackChain.of(font), 20).build());
        var synthesized = new FontEntry(font.id(), font.face(), true, .2f);
        var result = layout(TextStyle.builder(FontFallbackChain.of(synthesized), 20).build());
        var run = result.glyphRuns().getFirst();
        assertTrue(run.syntheticBold());
        assertEquals(.2f, run.syntheticObliqueSkew());
        assertNotEquals(regular.glyphRuns().getFirst(), run);
        assertEquals(25.2f, result.lines().getFirst().bounds().width(), .001f);
        assertEquals(12.6f, run.xOffset(1), .001f);
    }
}
