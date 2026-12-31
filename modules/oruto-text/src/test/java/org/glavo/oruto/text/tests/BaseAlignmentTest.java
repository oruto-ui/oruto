package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.BaselineTag;
import org.glavo.oruto.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.text.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// OpenType BASE coordinates align scripts and sizes relative to each axis origin.
@NotNullByDefault
final class BaseAlignmentTest {
    /// Builds a BASE v1.0 table containing distinct horizontal and vertical axis directories.
    private static byte[] baseTable(byte[] horizAxis, byte[] vertAxis) {
        int vertOffset = vertAxis.length == 0 ? 0 : 8 + horizAxis.length;
        return cat(words(1, 0, 8, vertOffset), horizAxis, vertAxis);
    }

    /// Builds a horizontal axis with hang=700, ideo=-150, idtp=850, romn=0 and distinct script defaults.
    private static byte[] horizAxis(int hang, int ideo, int idtp, int romn, int devaDef, int haniDef, int latnDef) {
        var scripts = cat(words(3), ints(0x64657661), words(20), ints(0x68616e69), words(54), ints(0x6c61746e), words(88));
        return cat(words(4, 22, 4),
                ints(BaselineTag.HANGING.value(), BaselineTag.IDEOGRAPHIC.value(),
                        BaselineTag.IDEO_TOP.value(), BaselineTag.ROMAN.value()),
                scripts,
                baseValues4(devaDef, hang, ideo, idtp, romn),
                baseValues4(haniDef, hang, ideo, idtp, romn),
                baseValues4(latnDef, hang, ideo, idtp, romn));
    }

    /// Builds a vertical axis with icfb=50, icft=950, ideo=0, idtp=1000, romn=150 for hani and latn.
    private static byte[] vertAxis() {
        var scripts = cat(words(2), ints(0x68616e69), words(14), ints(0x6c61746e), words(54));
        return cat(words(4, 26, 5),
                ints(BaselineTag.IDEO_EM_BOTTOM.value(), BaselineTag.IDEO_EM_TOP.value(),
                        BaselineTag.IDEOGRAPHIC.value(), BaselineTag.IDEO_TOP.value(), BaselineTag.ROMAN.value()),
                scripts,
                baseValues5(2, 50, 950, 0, 1000, 150),
                baseValues5(4, 50, 950, 0, 1000, 150));
    }

    /// Four format-1 design coordinates followed by no language overrides.
    private static byte[] baseValues4(int defaultIndex, int v0, int v1, int v2, int v3) {
        return words(6, 0, 0, defaultIndex, 4, 12, 16, 20, 24, 1, v0, 1, v1, 1, v2, 1, v3);
    }

    /// Five format-1 design coordinates followed by no language overrides.
    private static byte[] baseValues5(int defaultIndex, int v0, int v1, int v2, int v3, int v4) {
        return words(6, 0, 0, defaultIndex, 5, 14, 18, 22, 26, 30, 1, v0, 1, v1, 1, v2, 1, v3, 1, v4);
    }

    /// Builds a style with spec-compliant separate HorizAxis and VertAxis BASE tables.
    private static TextStyle mixed(float fontSize) {
        var base = baseTable(horizAxis(700, -150, 850, 0, 0, 1, 3), vertAxis());
        var face = new TestFontBuilder().table("BASE", base).build();
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), face)), fontSize).build();
    }

    /// Builds a font carrying only a single-script horizontal BASE coordinate set.
    private static TextStyle singleOrigin(long fontId, float fontSize, int scriptTag, int defaultIndex,
                                          int hang, int ideo, int idtp, int romn) {
        var scripts = cat(words(1), ints(scriptTag), words(8));
        var axis = cat(words(4, 22, 4),
                ints(BaselineTag.HANGING.value(), BaselineTag.IDEOGRAPHIC.value(),
                        BaselineTag.IDEO_TOP.value(), BaselineTag.ROMAN.value()),
                scripts,
                baseValues4(defaultIndex, hang, ideo, idtp, romn));
        var face = new TestFontBuilder().table("BASE", baseTable(axis, new byte[0])).build();
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(fontId), face)), fontSize).build();
    }

    /// Builds a Noto Sans SC style BASE table providing icfb/icft/ideo/romn without idtp.
    private static TextStyle icfbIcftOnly(float fontSize) {
        var scripts = cat(words(2), ints(0x68616e69), words(14), ints(0x6c61746e), words(48));
        var axis = cat(words(4, 22, 4),
                ints(BaselineTag.IDEO_EM_BOTTOM.value(), BaselineTag.IDEO_EM_TOP.value(),
                        BaselineTag.IDEOGRAPHIC.value(), BaselineTag.ROMAN.value()),
                scripts,
                baseValues4(2, -78, 838, -120, 0),
                baseValues4(3, -78, 838, -120, 0));
        var face = new TestFontBuilder().table("BASE", baseTable(axis, new byte[0])).build();
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), face)), fontSize).build();
    }

    /// Withers preserve the baseline choice.
    private static TextLayoutResult layout(TextParagraph paragraph, TextBaseline baseline, WritingMode mode) {
        var limits = new TextLayoutConstraints(500, mode, TextDirection.LTR, TextAlign.START, 1, 4)
                .withBaseline(baseline).withMaxLines(2).withHyphens(Hyphens.NONE);
        assertEquals(baseline, limits.baseline());
        return new TextLayoutEngine().layout(paragraph, limits);
    }

    /// Convenience helper for single-style paragraphs.
    private static TextLayoutResult layout(String text, TextStyle style, TextBaseline baseline, WritingMode mode) {
        return layout(TextParagraph.of(text, style), baseline, mode);
    }

    /// Scripts sharing y=0 in HorizAxis produce identical baseline positions regardless of defaultBaselineIndex.
    @Test void scripts() {
        var style = mixed(20f);
        for (var baseline : TextBaseline.values()) {
            var line = layout("A\u4e2d\u0915", style, baseline, WritingMode.HORIZONTAL_TB);
            float expected = switch (baseline) {
                case IDEOGRAPHIC -> -3f;
                case HANGING -> 14f;
                case CENTRAL -> 7f;
                case MATHEMATICAL -> style.fonts().entries().getFirst().face().metrics().xHeight() * 0.01f;
                default -> 0f;
            };
            assertEquals(3, line.positionedGlyphRuns().size());
            float y = line.firstBaseline() + expected;
            for (var run : line.positionedGlyphRuns()) {
                assertEquals(y, run.y(), 0.001f, baseline.name());
            }
            // Default lineHeightMultiplier is 1.2 (20 * 1.2 = 24), with no inflated phantom descent.
            assertEquals(24f, line.extent().height(), 0.001f, baseline.name());
        }
    }

    /// Fonts authored around a non-zero Roman origin align accurately under ALPHABETIC and HANGING.
    @Test void nonZeroRomanOrigin() {
        var latin = singleOrigin(1, 20f, 0x6c61746e, 3, 700, -150, 850, 0);
        var deva = singleOrigin(2, 20f, 0x64657661, 0, 0, -850, 150, -700);
        var paragraph = TextParagraph.builder().append("A", latin).append("\u0915", deva).build();

        for (var mode : new TextBaseline[]{TextBaseline.AUTO, TextBaseline.ALPHABETIC}) {
            var line = layout(paragraph, mode, WritingMode.HORIZONTAL_TB);
            assertEquals(2, line.positionedGlyphRuns().size());
            assertEquals(line.firstBaseline(), line.positionedGlyphRuns().get(0).y(), 0.001f);
            assertEquals(line.firstBaseline() - 14f, line.positionedGlyphRuns().get(1).y(), 0.001f);
        }

        var hanging = layout(paragraph, TextBaseline.HANGING, WritingMode.HORIZONTAL_TB);
        assertEquals(2, hanging.positionedGlyphRuns().size());
        assertEquals(hanging.firstBaseline() + 14f, hanging.positionedGlyphRuns().get(0).y(), 0.001f);
        assertEquals(hanging.firstBaseline(), hanging.positionedGlyphRuns().get(1).y(), 0.001f);
    }

    /// Mixed font sizes place their target baseline coordinate directly onto firstBaseline().
    @Test void mixedSizesAlignOnTargetBaseline() {
        var small = mixed(20f);
        var large = mixed(40f);
        var paragraph = TextParagraph.builder().append("\u4e2d", small).append("\u6587", large).build();

        var ideo = layout(paragraph, TextBaseline.IDEOGRAPHIC, WritingMode.HORIZONTAL_TB);
        assertEquals(2, ideo.positionedGlyphRuns().size());
        assertEquals(ideo.firstBaseline(), ideo.positionedGlyphRuns().get(0).y() - (-150f * 0.02f), 0.001f);
        assertEquals(ideo.firstBaseline(), ideo.positionedGlyphRuns().get(1).y() - (-150f * 0.04f), 0.001f);

        var hang = layout(paragraph, TextBaseline.HANGING, WritingMode.HORIZONTAL_TB);
        assertEquals(2, hang.positionedGlyphRuns().size());
        assertEquals(hang.firstBaseline(), hang.positionedGlyphRuns().get(0).y() - (700f * 0.02f), 0.001f);
        assertEquals(hang.firstBaseline(), hang.positionedGlyphRuns().get(1).y() - (700f * 0.04f), 0.001f);
    }

    /// CENTRAL resolves via icfb/icft midpoint when idtp is absent while AUTO keeps CJK aligned at y=0.
    @Test void centralFallbackUsesIcfbAndIcft() {
        var style = icfbIcftOnly(20f);
        var auto = layout("A\u4e2d", style, TextBaseline.AUTO, WritingMode.HORIZONTAL_TB);
        assertEquals(2, auto.positionedGlyphRuns().size());
        assertEquals(auto.firstBaseline(), auto.positionedGlyphRuns().get(0).y(), 0.001f);
        assertEquals(auto.firstBaseline(), auto.positionedGlyphRuns().get(1).y(), 0.001f);

        var central = layout("A\u4e2d", style, TextBaseline.CENTRAL, WritingMode.HORIZONTAL_TB);
        assertEquals(2, central.positionedGlyphRuns().size());
        float expected = ((-78f + 838f) * 0.5f) * 0.02f;
        assertEquals(central.firstBaseline() + expected, central.positionedGlyphRuns().get(0).y(), 0.001f);
        assertEquals(central.firstBaseline() + expected, central.positionedGlyphRuns().get(1).y(), 0.001f);
    }

    /// Vertical columns align upright runs against VertAxis and sideways rotated runs against HorizAxis.
    @Test void verticalUprightAndRotated() {
        var style = mixed(20f);
        var autoCjk = layout("\u4e2d", style, TextBaseline.AUTO, WritingMode.VERTICAL_RL);
        assertEquals(autoCjk.firstBaseline(), autoCjk.positionedGlyphRuns().getFirst().x(), 0.001f);

        var centralCjk = layout("\u4e2d", style, TextBaseline.CENTRAL, WritingMode.VERTICAL_RL);
        assertEquals(centralCjk.firstBaseline(), centralCjk.positionedGlyphRuns().getFirst().x(), 0.001f);

        // In MIXED vertical mode, 'A' is rotated 90 deg CW (HorizAxis) and '中' stays upright (VertAxis).
        var alphabetic = layout("A\u4e2d", style, TextBaseline.ALPHABETIC, WritingMode.VERTICAL_RL);
        assertEquals(2, alphabetic.positionedGlyphRuns().size());
        // Rotated Latin: shift = (horizCenter - romn) * scale = (300 - 0) * 0.02 = +6
        assertEquals(alphabetic.firstBaseline() + 6f, alphabetic.positionedGlyphRuns().get(0).x(), 0.001f);
        // Upright CJK: shift = (vertCenter - romn) * scale = (500 - 150) * 0.02 = +7
        assertEquals(alphabetic.firstBaseline() + 7f, alphabetic.positionedGlyphRuns().get(1).x(), 0.001f);

        var ideographic = layout("A\u4e2d", style, TextBaseline.IDEOGRAPHIC, WritingMode.VERTICAL_RL);
        assertEquals(2, ideographic.positionedGlyphRuns().size());
        // Rotated Latin: shift = (300 - (-150)) * 0.02 = +9
        assertEquals(ideographic.firstBaseline() + 9f, ideographic.positionedGlyphRuns().get(0).x(), 0.001f);
        // Upright CJK: shift = (500 - 0) * 0.02 = +10
        assertEquals(ideographic.firstBaseline() + 10f, ideographic.positionedGlyphRuns().get(1).x(), 0.001f);
    }

    /// Metric-only fonts without BASE retain their synthetic horizontal and vertical origins.
    @Test void columnsAndFallback() {
        var col = layout("\u4e2d", style(), TextBaseline.CENTRAL, WritingMode.VERTICAL_RL);
        assertEquals(col.firstBaseline(), col.positionedGlyphRuns().getFirst().x(), 0.001f);
        var row = layout("A", style(), TextBaseline.HANGING, WritingMode.HORIZONTAL_TB);
        assertEquals(12.8f, row.positionedGlyphRuns().getFirst().y() - row.firstBaseline(), 0.001f);
        assertEquals(12.8f, row.glyphRuns().getFirst().yOffset(0) - row.firstBaseline(), 0.001f);
    }
}
