package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphOrientation;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Black-box shaping through the same paragraph entry point used by renderers.
@NotNullByDefault
final class OpenTypeShapingTest {
    /// Reused across fonts and writing modes to catch stale lookup masks.
    private final TextLayoutEngine engine = new TextLayoutEngine();
    /// Face with ligatures, positional forms, kerning and mark anchors.
    private final FontFace face = TestFontBuilder.face();

    /// Selects overrides on a single face at 20 logical units per em.
    private static TextStyle style(FontFace font, FontFeature... features) {
        var builder = TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), font)), 20f);
        for (var feature : features) builder.feature(feature);
        return builder.build();
    }

    /// Lays out a single unwrapped line.
    private TextLayoutResult layout(String text, TextStyle style, WritingMode mode) {
        return engine.layout(TextParagraph.of(text, style), new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                mode, TextDirection.AUTO, TextAlign.START, 0, 64));
    }

    /// Lays out horizontal text on the full fixture.
    private TextLayoutResult shape(String text, FontFeature... features) {
        return layout(text, style(face, features), WritingMode.HORIZONTAL_TB);
    }

    /// Compares glyph IDs in visual order across all emitted runs.
    private static void glyphs(TextLayoutResult result, int... expected) {
        int index = 0;
        for (var run : result.glyphRuns()) {
            for (int i = 0; i < run.glyphCount(); i++) {
                assertTrue(index < expected.length, "Unexpected glyph " + run.glyphId(i));
                assertEquals(expected[index++], run.glyphId(i));
            }
        }
        assertEquals(expected.length, index);
    }

    /// Disabling liga restores individual glyphs. IGNORE_MARKS keeps intervening marks.
    @Test
    void ligatureComponentsAndFiltering() {
        var plain = shape("fi");
        glyphs(plain, 160);
        var span = plain.positionedGlyphRuns().getFirst();
        assertEquals(2, span.ligatureComponentCount(0));
        assertEquals(0, span.cluster(0));
        assertEquals(2, span.clusterEnd(0));
        glyphs(shape("fi", new FontFeature(TableTag.of("liga"), 0)), 'f', 'i');
        var marked = shape("f\u0301i");
        glyphs(marked, 160, 2);
        var joined = marked.positionedGlyphRuns().getFirst();
        assertEquals(0, joined.cluster(1));
        assertEquals(3, joined.clusterEnd(0));
        assertEquals(2, joined.ligatureComponentCount(0));
    }

    /// User-selected features activate single, alternate and multiple substitutions.
    @Test
    void featureOverrides() {
        glyphs(shape("1"), '1');
        glyphs(shape("1", FontFeature.TNUM), 161);
        glyphs(shape("1", FontFeature.TNUM, new FontFeature(TableTag.of("tnum"), 0)), '1');
        glyphs(shape("X", new FontFeature(TableTag.of("salt"), 2)), 163);
        var expanded = shape("X", new FontFeature(TableTag.of("ss01"), 1));
        glyphs(expanded, 'A', 'B');
        assertEquals(0, expanded.positionedGlyphRuns().getFirst().cluster(1));
    }

    /// Language selection and GDEF flags filter lookups independently of feature enablement.
    @Test
    void languageAndLookupFlags() {
        var japanese = TextStyle.builder(style(face).fonts(), 20f).language(TableTag.of("JAN ")).build();
        glyphs(shape("\u65e5"), 182);
        glyphs(layout("\u65e5", japanese, WritingMode.HORIZONTAL_TB), 187);
        glyphs(shape("X", new FontFeature(TableTag.of("ss03"), 1)), 'X');
        glyphs(shape("fi", new FontFeature(TableTag.of("ss04"), 1)), 160);
        for (String tag : List.of("ss05", "ss06")) {
            var feature = new FontFeature(TableTag.of(tag), 1);
            glyphs(shape("B\u0300", feature), 'B', 1);
            glyphs(shape("B\u0301", feature), 'B', 3);
        }
    }

    /// Returns the horizontal spacing of the first two glyphs.
    private static float distance(TextLayoutResult result) {
        var run = result.glyphRuns().getFirst();
        return run.xOffset(1) - run.xOffset(0);
    }

    /// GPOS pair and class kerning take precedence over legacy kern.
    @Test
    void positioning() {
        assertEquals(10f, distance(shape("AV")));
        assertEquals(11f, distance(shape("To")));
        assertEquals(12f, distance(shape("AV", new FontFeature(TableTag.of("kern"), 0))));
        var legacy = style(new TestFontBuilder().legacy().build());
        assertEquals(9f, distance(layout("AV", legacy, WritingMode.HORIZONTAL_TB)));
        var single = shape("X", new FontFeature(TableTag.of("ss02"), 1));
        assertEquals(2f, single.glyphRuns().getFirst().xOffset(0));
        assertEquals(single.firstBaseline() - 1f, single.glyphRuns().getFirst().yOffset(0));
    }

    /// Verifies anchor displacement independently of visual glyph order.
    private static void anchored(GlyphRun run, int base, int mark) {
        assertEquals(2, run.glyphCount());
        int b = run.glyphId(0) == base ? 0 : 1;
        assertEquals(base, run.glyphId(b));
        assertEquals(mark, run.glyphId(1 - b));
        assertEquals(2f, run.xOffset(1 - b) - run.xOffset(b));
        assertEquals(-8f, run.yOffset(1 - b) - run.yOffset(b));
    }

    /// Hebrew uses RTL mark positioning but never activates cursive substitutions.
    @Test
    void marksAndHebrew() {
        anchored(shape("A\u0301").glyphRuns().getFirst(), 'A', 2);
        anchored(shape("\u05d0\u05b0").glyphRuns().getFirst(), 130, 3);
        glyphs(shape("\u05d0\u05d1"), 131, 130);
        glyphs(shape("(\u05d0"), 130, ')');
    }

    /// Transparent marks preserve joining, while a right-joining letter blocks a forward connection.
    @Test
    void arabic() {
        glyphs(shape("\u0628"), 308);
        glyphs(shape("\u0628\u0628\u0628"), 608, 508, 408);
        glyphs(shape("\u0628\u0627\u0628"), 308, 607, 408);
        var marked = shape("\u0628\u064e\u0628\u0628");
        glyphs(marked, 608, 508, 4, 408);
        glyphs(shape("\u0628\u200c\u0628"), 308, 308);
    }

    /// Substituted marks stay on their own base after a non-joiner.
    @Test void nonJoinerExpansion() {
        var expand = TestFontBuilder.lookup(2, 0, TestFontBuilder.words(1, 14, 1, 8, 2, 'A', 2, 1, 1, 'X'));
        var font = new TestFontBuilder().contextual("GSUB", expand, expand).build();
        var run = layout("A\u200cX", style(font), WritingMode.HORIZONTAL_TB).glyphRuns().getLast();
        int mark = run.glyphCount() - 1;
        assertEquals(2, run.glyphId(mark));
        assertEquals(2, run.xOffset(mark) - run.xOffset(mark - 1), .001);
    }

    /// Composition requires a mapped result and retains the decomposed source interval.
    @Test void composedAccent() {
        var font = new TestFontBuilder().script("a\u0301\u00e1", java.util.Map.of());
        var span = font.shape("a\u0301").positionedGlyphRuns().getFirst();
        assertEquals(1, span.glyphRun().glyphCount());
        assertEquals(12, span.glyphRun().glyphId(0));
        assertEquals(2, span.clusterEnd(0));
        var missing = font.shape("a\u0323").glyphRuns().getFirst();
        assertEquals(0, missing.glyphId(1));
    }

    /// Syriac Beth joins on both sides using the positional feature masks.
    @Test void syriacJoining() {
        var features = new java.util.TreeMap<String, byte[]>();
        int delta = 1;
        for (String name : List.of("init", "medi", "fina"))
            features.put(name, TestFontBuilder.lookup(1, 0, TestFontBuilder.words(1, 6, delta++, 1, 1, 10)));
        var font = new TestFontBuilder().script("\u0712", features);
        glyphs(font.shape("\u0712\u0712\u0712"), 13, 12, 11);
    }

    /// Mongolian FVS is applied before contextual substitutions. MVS and NNBSP separate suffixes.
    @Test
    void mongolian() {
        assertEquals(19, face.glyphId(0x180e)); // A visible control glyph must never reach the display list.
        glyphs(shape("\u1820\u1821\u1822"), 460, 561, 662);
        glyphs(shape("\u1820\u180b\u1821"), 560, 661);
        glyphs(shape("\u1820\u180e\u1821"), 360, 361);
        glyphs(shape("\u1820\u202f\u1821"), 360, 32, 361);
        glyphs(shape("\u1820\u180e\u1821\u1822"), 360, 461, 662);
    }

    /// The fixture advertises vrt2 even without vert to expose double rotation.
    @Test
    void verticalAlternates() {
        var upright = layout("\u30fc", style(face, FontFeature.VRT2), WritingMode.VERTICAL_RL);
        glyphs(upright, 171);
        assertEquals(GlyphOrientation.HORIZONTAL_0, upright.glyphRuns().getFirst().orientation());
        var rotated = style(new TestFontBuilder().withoutVert().build(), FontFeature.VRT2);
        var sideways = layout("\u30fc", rotated, WritingMode.VERTICAL_RL);
        glyphs(sideways, 170);
        assertEquals(GlyphOrientation.ROTATED_90_CW, sideways.glyphRuns().getFirst().orientation());
        glyphs(layout("A", rotated, WritingMode.VERTICAL_LR), 'A');
        var punctuation = layout("\u3001", rotated, WritingMode.VERTICAL_RL);
        assertEquals(GlyphOrientation.HORIZONTAL_0, punctuation.glyphRuns().getFirst().orientation());
    }

    /// Fallback returns to the primary monospace grid after a supplementary scalar.
    @Test
    void fallbackRetainsUTF16Clusters() {
        var primary = new FontEntry(new FontResourceId(1), new TestFontBuilder().asciiOnly().build());
        var secondary = new FontEntry(new FontResourceId(2), face);
        var style = TextStyle.builder(FontFallbackChain.of(primary, secondary), 20f).build();
        var result = layout("fi\ud83d\ude00A", style, WritingMode.HORIZONTAL_TB);
        glyphs(result, 'f', 'i', 175, 'A');
        var spans = result.positionedGlyphRuns();
        assertEquals(3, spans.size());
        assertEquals(primary.id(), spans.get(0).glyphRun().fontId());
        assertEquals(secondary.id(), spans.get(1).glyphRun().fontId());
        assertEquals(primary.id(), spans.get(2).glyphRun().fontId());
        assertEquals(2, spans.get(1).cluster(0));
        assertEquals(4, spans.get(1).clusterEnd(0));
        assertEquals(4, spans.get(2).cluster(0));
    }

    /// Compares contextual shaping with the reference font's HarfBuzz glyph sequence.
    @Test void notoMongolian() throws java.io.IOException {
        var font = FontFace.parse(java.lang.foreign.MemorySegment.ofArray(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                System.getProperty("oruto.mongolianFont",
                        "../../examples/gallery/src/main/resources/org/glavo/oruto/example/gallery/fonts/NotoSansMongolian-Regular.ttf")))));
        for (var mode : WritingMode.values()) {
            glyphs(layout("ᠪᠣᠷᠣᠭ᠎ᠠ", style(font), mode), 1305, 1725, 1202, 1548, 1160);
            glyphs(layout("ᠠᠵᠢᠯ ᠤᠨ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1209, 1243);
            glyphs(layout("ᠠᠵᠢᠯ ᠶᠢᠨ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1713, 1194, 1243);
            glyphs(layout("ᠠᠵᠢᠯ ᠳᠤ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1690, 1211);
            glyphs(layout("ᠠᠵᠢᠯ ᠲᠤ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1685, 1211);
            glyphs(layout("ᠠᠵᠢᠯ ᠢ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1193);
            glyphs(layout("ᠠᠵᠢᠯ ᠶᠢ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1713, 1191);
            glyphs(layout("ᠠᠵᠢᠯ ᠪᠠᠷ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1292, 1722);
            glyphs(layout("ᠠᠵᠢᠯ ᠡᠴᠡ", style(font), mode), 1156, 1709, 1194, 1660, 1137, 1135, 1179, 1701, 1178);
            glyphs(layout("ᠠᠦ᠋ᠲ᠋ᠣ᠋", style(font), mode), 1156, 1232, 1687, 1201);
            glyphs(layout("ᠵᠢᠭ᠌ᠰᠠᠭᠠᠯᠲᠠ", style(font), mode), 1705, 1194, 1544, 1671, 1155, 1551, 1155, 1663, 1683, 1152);
            glyphs(layout("ᠨᠡᠷ᠎ᠡ", style(font), mode), 1249, 1181, 1722, 1184);
            for (char selector : new char[]{0x180b, 0x180c, 0x180d, 0x180f}) {
                var run = layout("ᠠ" + selector, style(font), mode).glyphRuns().getFirst();
                assertEquals(1, run.glyphCount());
                assertNotEquals(0, run.glyphId(0));
            }
            if (mode.isVertical()) {
                for (var decoration : List.of(org.glavo.oruto.text.TextDecoration.UNDERLINE, org.glavo.oruto.text.TextDecoration.WAVY_UNDERLINE,
                        org.glavo.oruto.text.TextDecoration.STRIKETHROUGH, org.glavo.oruto.text.TextDecoration.OVERLINE)) {
                    var decorated = layout("ᠮᠣᠩᠭᠣᠯ", style(font).withDecoration(decoration), mode);
                    var mark = decorated.decorations().getFirst();
                    var metrics = font.metrics();
                    float offset = switch (mark.line()) {
                        case UNDERLINE -> metrics.underlinePosition();
                        case OVERLINE -> metrics.ascent();
                        case STRIKETHROUGH -> metrics.strikeoutPosition();
                    };
                    assertEquals(decorated.glyphRuns().getFirst().xOffset(0) + offset * 20f / metrics.unitsPerEm(), mark.x(), .001);
                }
            }
            var wrapped = engine.layout(TextParagraph.of("ᠠᠵᠢᠯ ᠤᠨ᠂ᠨᠡᠷ᠎ᠡ᠃", style(font)),
                    new TextLayoutConstraints(12, mode, TextDirection.AUTO, TextAlign.START, 0, 64));
        assertEquals(2, wrapped.lines().size());
        for (var line : wrapped.lines()) assertFalse(org.glavo.oruto.text.unicode.LineBreaker.protectedBoundary(
                "ᠠᠵᠢᠯ ᠤᠨ᠂ᠨᠡᠷ᠎ᠡ᠃", line.startUTF16()));
        }
    }

    /// Both GSUB and GPOS contextual/chaining formats, including NULL backtrack/lookahead ClassDef offsets.
    @Test void contextualAndChainingFormats() {
        for (boolean chain : new boolean[]{false, true}) {
            for (int format = 1; format <= 3; format++) {
                var rule = TestFontBuilder.contextRule(format, chain);
                var font = new TestFontBuilder().contextual("GSUB",
                        TestFontBuilder.lookup(chain ? 6 : 5, 8, rule),
                        TestFontBuilder.lookup(1, 0, TestFontBuilder.words(1, 6, 100, 1, 1, '>')));
                assertEquals('>' + 100, font.shape("a-\u0301>b").glyphRuns().getFirst().glyphId(3));
                assertEquals('>', font.shape("a-x>b").glyphRuns().getFirst().glyphId(3));
                var pos = new TestFontBuilder().contextual("GPOS",
                        TestFontBuilder.lookup(chain ? 8 : 7, 0, rule),
                        TestFontBuilder.lookup(1, 0, TestFontBuilder.words(1, 8, 1, 100, 1, 1, '>')));
                assertEquals(26, pos.shape("a->b").glyphRuns().getFirst().xOffset(2), .001);
            }
        }
        // Chained contextual format 2 with NULL (0) backtrack and lookahead ClassDef offsets.
        var nullClassDefs = TestFontBuilder.cat(
                TestFontBuilder.words(2, 14, 0, 20, 0, 1, 28, 1, 1, '-'),
                TestFontBuilder.words(1, '>', 1, 1),
                TestFontBuilder.words(1, 4, 1, 0, 2, 1, 1, 0, 1, 1, 1));
        var nullFont = new TestFontBuilder().contextual("GSUB",
                TestFontBuilder.lookup(6, 0, nullClassDefs),
                TestFontBuilder.lookup(1, 0, TestFontBuilder.words(1, 6, 100, 1, 1, '>')));
        assertEquals('>' + 100, nullFont.shape("a->b").glyphRuns().getFirst().glyphId(2));
    }

    @Test void reverseContextAndCycle() {
        var reverse = TestFontBuilder.lookup(8, 0, TestFontBuilder.words(1, 14, 0, 1, 20, 1, 'b', 1, 1, 'a', 1, 1, 'b'));
        var font = new TestFontBuilder().contextual("GSUB", reverse, reverse);
        assertEquals('b', font.shape("aaab").glyphRuns().getFirst().glyphId(0));
        var loop = TestFontBuilder.lookup(5, 0, TestFontBuilder.words(3, 1, 1, 12, 0, 0, 1, 1, 'a'));
        assertEquals('a', new TestFontBuilder().contextual("GSUB", loop, loop)
                .shape("a").glyphRuns().getFirst().glyphId(0));
    }

    @Test void canonicalCursiveAndChainedAnchors() {
        assertEquals(220, org.glavo.oruto.text.unicode.UnicodeProperties.combiningClass(0x323));
        assertEquals(230, org.glavo.oruto.text.unicode.UnicodeProperties.combiningClass(0x301));
        var font = new TestFontBuilder();
        var a = font.shape("e\u0323\u0301").glyphRuns().getFirst();
        var b = font.shape("e\u0301\u0323").glyphRuns().getFirst();
        assertEquals(4, a.glyphId(1));
        assertEquals(a, b);
        for (int flag = 0; flag <= 1; flag++) {
            var cursive = TestFontBuilder.lookup(3, flag, TestFontBuilder.words(1, 14, 2, 0, 22, 28, 0, 1, 2, 'a', 'b',
                    1, 480, 100, 1, 80, 50));
            var run = new TestFontBuilder().contextual("GPOS", cursive, cursive).shape("ab").glyphRuns().getFirst();
            assertEquals(8, run.xOffset(1), .001);
            assertEquals(20, new TestFontBuilder().contextual("GPOS", cursive, cursive).shape("ab")
                    .selectionRects(0, 2).getFirst().width(), .001);
            assertEquals(-1, run.yOffset(1) - run.yOffset(0), .001);
        }
        var ligature = TestFontBuilder.lookup(5, 0, TestFontBuilder.words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 160,
                1, 0, 6, 1, 0, 0, 1, 4, 2, 6, 12, 1, 100, 500, 1, 400, 500));
        var ligFont = new TestFontBuilder().contextual("GPOS", ligature, ligature);
        assertEquals(2, ligFont.shape("f\u0301i").glyphRuns().getFirst().xOffset(1), .001);
        assertEquals(0, ligFont.shape("fi\u0301").positionedGlyphRuns().getFirst().cluster(1));
        assertEquals(8, ligFont.shape("fi\u0301").glyphRuns().getFirst().xOffset(1), .001);
        var stack = TestFontBuilder.lookup(6, 0, TestFontBuilder.words(1, 12, 18, 1, 24, 36, 1, 1, 2, 1, 1, 2,
                1, 0, 6, 1, 0, 0, 1, 4, 1, 50, 100));
        var run = new TestFontBuilder().contextual("GPOS", stack, stack).shape("e\u0301\u0301\u0301").glyphRuns().getFirst();
        assertEquals(-4, run.yOffset(3) - run.yOffset(1), .001);
    }
}
