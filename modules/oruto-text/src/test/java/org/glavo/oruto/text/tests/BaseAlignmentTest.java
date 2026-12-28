package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.BaselineTag;
import org.glavo.oruto.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.text.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Script-specific origins share a reference across runs and columns.
@NotNullByDefault
final class BaseAlignmentTest {
    /// Three scripts with distinct default indices and common coordinates.
    private static TextStyle mixed() {
        var scripts = cat(words(3),ints(0x64657661),words(20),ints(0x68616e69),words(54),ints(0x6c61746e),words(88));
        var axis = cat(words(4,22,4),ints(BaselineTag.HANGING.value(),BaselineTag.IDEOGRAPHIC.value(),
                BaselineTag.IDEO_TOP.value(),BaselineTag.ROMAN.value()),scripts,values(0),values(1),values(3));
        var face = new TestFontBuilder().table("BASE",cat(words(1,0,8,8),axis)).build();
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1),face)),20).build();
    }

    /// Four design coordinates followed by no language overrides.
    private static byte[] values(int index) {
        return words(6,0,0,index,4,12,16,20,24,1,700,1,-150,1,850,1,0);
    }

    /// Withers preserve the baseline choice.
    private static TextLayoutResult layout(String text, TextStyle style, TextBaseline baseline, WritingMode mode) {
        var limits = new TextLayoutConstraints(500,mode,TextDirection.LTR,TextAlign.START,1,4)
                .withBaseline(baseline).withMaxLines(2).withHyphens(Hyphens.NONE);
        assertEquals(baseline, limits.baseline());
        return new TextLayoutEngine().layout(TextParagraph.of(text,style),limits);
    }

    /// Moving the reference redistributes ascent and descent without clipping the extreme scripts.
    @Test void scripts() {
        for (var baseline : TextBaseline.values()) {
            var line = layout("A\u4e2d\u0915",mixed(),baseline,WritingMode.HORIZONTAL_TB);
            float expected = switch (baseline) {
                case IDEOGRAPHIC -> -3;
                case HANGING -> 14;
                case CENTRAL -> 7;
                case MATHEMATICAL -> mixed().fonts().entries().getFirst().face().metrics().xHeight() * .01f;
                default -> 0;
            };
            assertEquals(3,line.positionedGlyphRuns().size());
            float y = line.firstBaseline() + expected;
            assertEquals(y,line.positionedGlyphRuns().get(0).y(),.001);
            assertEquals(y+3,line.positionedGlyphRuns().get(1).y(),.001);
            assertEquals(y-14,line.positionedGlyphRuns().get(2).y(),.001);
            assertTrue(line.extent().height() >= 37);
        }
    }

    /// The vertical coordinate grows to the right and metric-only defaults retain their origins.
    @Test void columnsAndFallback() {
        var col = layout("\u4e2d",mixed(),TextBaseline.CENTRAL,WritingMode.VERTICAL_RL);
        assertEquals(-10,col.positionedGlyphRuns().getFirst().x()-col.firstBaseline(),.001);
        var row = layout("A",style(),TextBaseline.HANGING,WritingMode.HORIZONTAL_TB);
        assertEquals(12.8,row.glyphRuns().getFirst().yOffset(0)-row.firstBaseline(),.001);
    }
}
