package org.glavo.oruto.text.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.text.*;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.base.resource.GlyphOrientation.*;
import static org.glavo.oruto.text.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises vertical shaping independently of the system font catalog.
@NotNullByDefault
final class VerticalCjkTypesettingTest {
    private static TextLayoutResult layout(String value, TextStyle style) {
        return new TextLayoutEngine().layout(TextParagraph.of(value, style),
                new TextLayoutConstraints(2000, WritingMode.VERTICAL_RL, TextDirection.LTR, TextAlign.START, 0, 64));
    }

    @Test void orientations() {
        var builder = TextStyle.builder(style().fonts(), 20);
        assertEquals(HORIZONTAL_0, layout("A", builder.textOrientation(TextOrientation.UPRIGHT).build())
                .glyphRuns().getFirst().orientation());
        assertEquals(ROTATED_90_CW, layout("中", builder.textOrientation(TextOrientation.SIDEWAYS).build())
                .glyphRuns().getFirst().orientation());
        assertThrows(IllegalArgumentException.class, () -> builder.combineDigits(1).build());
    }

    @Test void uprightUsesVert() {
        var font = new TestFontBuilder().script("中", Map.of(
                "vert", lookup(1, 0, words(1, 6, 1, 1, 1, 10)),
                "vrt2", lookup(1, 0, words(1, 6, 2, 1, 2, 10, 11)))).build();
        var style = TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), font)), 20).build();
        assertEquals(11, layout("中", style).glyphRuns().getFirst().glyphId(0));
    }

    @Test void mixedDateAndPhrases() {
        var style = TextStyle.builder(style().fonts(), 20).textOrientation(TextOrientation.CJK_SMART)
                .combineDigits(2).build();
        String text = "2026年12月25日第3卷A馆Oruto Engine v2.5与Hello, world!";
        var orientations = new GlyphOrientation[text.length()];
        for (var span : layout(text, style).positionedGlyphRuns()) {
            for (int i = 0; i < span.glyphRun().glyphCount(); i++) {
                for (int j = span.cluster(i); j < span.clusterEnd(i); j++)
                    orientations[j] = span.glyphRun().orientation();
            }
        }
        for (String token : new String[]{"2026", "Oruto Engine v2.5", "Hello, world!"}) {
            for (int i = 0; i < token.length(); i++)
                assertEquals(ROTATED_90_CW, orientations[text.indexOf(token) + i], token);
        }
        for (String token : new String[]{"3", "A", "12", "25"})
            assertEquals(HORIZONTAL_0, orientations[text.indexOf(token)], token);
        var pair = layout("12", style);
        assertEquals(20, pair.lines().getFirst().bounds().height());
        var run = pair.glyphRuns().getFirst();
        assertEquals(run.yOffset(0), run.yOffset(1));
        assertTrue(run.xOffset(1) > run.xOffset(0));
    }

    @Test void nativeDigitWidthFeatures() {
        for (String feature : new String[]{"hwid", "twid", "qwid"}) {
            String digits = switch (feature) {
                case "hwid" -> "12";
                case "twid" -> "123";
                default -> "1234";
            };
            var font = new TestFontBuilder().script(digits, Map.of(feature,
                    lookup(1, 0, words(1, 6, 5, 1, 1, 10)))).build();
            var chain = FontFallbackChain.of(new FontEntry(new FontResourceId(1), font));
            var style = TextStyle.builder(chain, 20).combineDigits(digits.length()).build();
            var result = layout(digits, style);
            assertEquals(15, result.glyphRuns().getFirst().glyphId(0), feature);
            assertEquals(20, result.lines().getFirst().bounds().height());
        }
    }

    @Test void phraseWrapsAsAUnitWithBreathingSpace() {
        var style = TextStyle.builder(style().fonts(), 20).textOrientation(TextOrientation.CJK_SMART).build();
        String phrase = "Oruto Engine";
        float advance = layout(phrase, style).lines().getFirst().bounds().height();
        float ideograph = layout("中", style).lines().getFirst().bounds().height();
        assertEquals(advance + 2 * ideograph + 6, layout("中" + phrase + "中", style).lines().getFirst().bounds().height(), .01);
        var wrapped = new TextLayoutEngine().layout(TextParagraph.of("中" + phrase, style),
                new TextLayoutConstraints(advance + 1, WritingMode.VERTICAL_RL, TextDirection.LTR, TextAlign.START, 0, 64));
        assertEquals(2, wrapped.lines().size());
        assertEquals(1, wrapped.lines().getFirst().endUtf16());
    }

    @Test void regionalLanguages() {
        Map.of("zh-CN", "ZHS ", "zh-TW", "ZHT ", "zh-HK", "ZHH ", "ja", "JAN ", "ko", "KOR ")
                .forEach((tag, expected) -> assertEquals(expected,
                        TextStyle.openTypeLanguage(Locale.forLanguageTag(tag)).toAscii()));
        assertNull(TextStyle.openTypeLanguage(Locale.ENGLISH));
    }

    @Test void rubyAndTateChuYoko() {
        var paragraph = TextParagraph.builder().appendRuby("a", style(), new RubyAnnotation("abcd")).build();
        var result = new TextLayoutEngine().layout(paragraph,
                new TextLayoutConstraints(100, WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0, 64));
        var spans = result.positionedGlyphRuns();
        assertEquals(24, result.lines().getFirst().bounds().width());
        assertEquals(6, spans.getFirst().x());
        assertTrue(spans.getLast().y() < spans.getFirst().y());
        var vertical = layout(paragraph.text(), style());
        assertNotNull(vertical);
        var verticalRuby = new TextLayoutEngine().layout(paragraph,
                new TextLayoutConstraints(100, WritingMode.VERTICAL_RL, TextDirection.LTR, TextAlign.START, 0, 64))
                .positionedGlyphRuns();
        assertTrue(verticalRuby.getLast().x() > verticalRuby.getFirst().x());
        assertEquals(1, verticalRuby.getLast().clusterEnd(0));

        var combinedStyle = TextStyle.builder(style().fonts(), 20).combineUpright(true).build();
        var digits = layout("2026", combinedStyle);
        assertEquals(20, digits.lines().getFirst().bounds().height());
        var span = digits.positionedGlyphRuns().getFirst();
        assertTrue(span.glyphRun().verticalLayout());
        assertEquals(20, span.horizontalScale() * 48, .001);
        assertEquals(span.glyphRun().yOffset(0), span.glyphRun().yOffset(3));

        var under = TextParagraph.builder().append("xy", style())
                .appendRuby("ab", style(), new RubyAnnotation("reading", .5f, RubyPosition.UNDER)).build();
        var wrapped = new TextLayoutEngine().layout(under, new TextLayoutConstraints(45,
                WritingMode.HORIZONTAL_TB, TextDirection.LTR, TextAlign.START, 0, 64));
        assertEquals(2, wrapped.lines().getFirst().endUtf16());
        assertEquals(42, wrapped.lines().getLast().bounds().width());
        assertTrue(wrapped.positionedGlyphRuns().getLast().y() > wrapped.lastBaseline());

        // Reject all mandatory break characters (BK, CR, LF, NL) in ruby base and annotation text.
        for (String sep : new String[]{"\u2028", "\u2029", "\u0085", "\n", "\r"}) {
            assertThrows(IllegalArgumentException.class, () -> new RubyAnnotation("a" + sep + "b"));
            assertThrows(IllegalArgumentException.class,
                    () -> TextParagraph.builder().appendRuby("a" + sep + "b", style(), new RubyAnnotation("r")));
        }
    }
}
