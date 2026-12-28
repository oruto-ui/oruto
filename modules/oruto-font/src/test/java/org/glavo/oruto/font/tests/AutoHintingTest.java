package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;

/// Script reference calibration and curve-preserving light grid fitting.
@NotNullByDefault
final class AutoHintingTest {
    /// One horizontal stroke with an arbitrary top edge.
    private static byte[] bar(int height) {
        return cat(words(1, 0, 0, 500, height, 3, 0), bytes(1, 1, 1, 1),
                words(0, 500, 0, -500, 0, 0, height, 0));
    }

    /// Maps H, O, x and a Han character onto distinct synthetic outlines.
    private static FontFace sample() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(64, 0, 4,
                72, 72, 1, 79, 79, 2, 120, 120, 3, 0x4e09, 0x4e09, 4));
        return FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(714), bar(485),
                composite(35, 5, 0, 0, 35, 5, 0, 100, 3, 5, 0, 200), bar(60))
                .put(TableTag.CMAP, cmap).build());
    }

    /// Default GSUB alternates select the stacked bars for x-height calibration.
    @Test void calibrated() {
        var face = sample();
        var sink = new OutlineProbe();
        var scratch = new GlyphOutlineScratch();
        for (int i = 1; i <= 3; i++) {
            sink.reset();
            face.emitOutline(i, 12, false, OutlineHinting.AUTO_LIGHT, sink, scratch);
            assertEquals(i == 3 ? 358 : 512, sink.coords[5] * 64);
            assertEquals(i == 1 ? 393 : i == 2 ? 379 : 384, sink.coords[4] * 64);
        }
    }

    /// A measured lowercase top raises the vertical scale without moving horizontal coordinates.
    @Test void latinScale() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3,
                'H', 'H', 1, 'o', 'o', 2, 'x', 'x', 3));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(533), bar(533))
                .put(TableTag.CMAP, cmap);
        var out = new OutlineProbe();
        var scratch = new GlyphOutlineScratch();
        // All reference substitutions point outside this four-glyph font.
        var missing = FontFace.parse(builder.build());
        missing.emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out, scratch);
        assertEquals(538, out.coords[5] * 64);
        builder.tables.remove("GSUB");
        var face = FontFace.parse(builder.build());
        for (int id : new int[]{1, 2, 3}) {
            out.reset();
            face.emitOutline(id, 12, false, OutlineHinting.AUTO_LIGHT, out, scratch);
            assertEquals(id == 1 ? 9 : 7, out.coords[5]);
            assertEquals(id == 1 ? 393 : id == 2 ? 379 : 384, out.coords[4] * 64);
        }
        out.reset();
        face.emitOutline(1, 12, false, OutlineHinting.NONE, out, scratch);
        assertEquals(8.4f, out.coords[5], 1e-5);
    }

    /// The default alternate for o changes the lowercase scale by two device units.
    @Test void stableLatinRows() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(64, 0, 4,
                'A', 'A', 1, 'H', 'H', 2, 'o', 'o', 3, 'x', 'x', 4));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(310), bar(700),
                bar(515), bar(510)).put(TableTag.CMAP, cmap);
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 14, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(272, out.coords[5] * 64);
        builder.tables.remove("GSUB");
        out.reset();
        FontFace.parse(builder.build()).emitOutline(1, 14, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(270, out.coords[5] * 64);
    }

    /// Unmapped forms remain on the device grid even when default substitutions have no valid references.
    @Test void missingScriptReferences() {
        byte[] stroke = bar(714);
        for (int latin : new int[]{1, 2}) {
            int symbol = 3 - latin;
            var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                    72, 72, latin, 0x1f600, 0x1f600, symbol));
            var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), stroke, stroke, stroke)
                    .put(TableTag.CMAP, cmap).build());
            var sink = new OutlineProbe();
            face.emitOutline(symbol, 12, false, OutlineHinting.AUTO_LIGHT, sink);
            assertEquals(548, sink.coords[5] * 64);
            sink.reset();
            face.emitOutline(latin, 12, false, OutlineHinting.AUTO_LIGHT, sink);
            assertEquals(548, sink.coords[5] * 64);
            sink.reset();
            face.emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, sink);
            assertEquals(548, sink.coords[5] * 64);
        }
    }

    /// A lookup reachable only through a contextual rule assigns its outputs to the same profile.
    @Test void contextualSubstitutionProfile() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 'x', 'x', 2));
        var scripts = cat(words(1), ints(TableTag.of("latn").value()), words(8, 4, 0, 0, 65535, 1, 0));
        var features = cat(words(1), ints(TableTag.of("calt").value()), words(8, 0, 1, 0));
        var context = words(5, 0, 1, 8, 3, 1, 1, 12, 0, 1, 1, 1, 1);
        var single = words(1, 0, 1, 8, 1, 6, 2, 1, 1, 1);
        var gsub = cat(words(1, 0, 10, 10 + scripts.length, 10 + scripts.length + features.length),
                scripts, features, words(2, 6, 6 + context.length), context, single);
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500), bar(700), bar(700))
                .put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub).build());
        var out = new OutlineProbe();
        face.emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(512, out.coords[5] * 64);
        out.reset();
        face.emitOutline(4, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(538, out.coords[5] * 64);
    }

    /// A variable font's alternate feature extends script coverage even at the default instance.
    @Test void conditionalSubstitutionProfile() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 'x', 'x', 2));
        var scripts = cat(words(1), ints(TableTag.of("latn").value()), words(8, 4, 0, 0, 65535, 1, 0));
        var features = cat(words(1), ints(TableTag.of("rvrn").value()), words(8, 0, 0));
        var lookups = words(1, 4, 1, 0, 1, 8, 1, 6, 2, 1, 1, 1);
        var variations = cat(words(1, 0), ints(1, 16, 18), words(0, 1, 0, 1, 0), ints(12), words(0, 1, 0));
        int offset = 14 + scripts.length + features.length;
        var gsub = cat(words(1, 1, 14, 14 + scripts.length, offset), ints(offset + lookups.length),
                scripts, features, lookups, variations);
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500), bar(700), bar(700))
                .put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub).build());
        var out = new OutlineProbe();
        face.emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(512, out.coords[5] * 64);
        out.reset();
        face.emitOutline(4, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(538, out.coords[5] * 64);
    }

    /// Small capitals calibrate against their own substituted reference height.
    @Test void smallCapitalProfile() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 'x', 'x', 2));
        var scripts = cat(words(1), ints(TableTag.of("latn").value()), words(8, 4, 0, 0, 65535, 1, 0));
        var features = cat(words(1), ints(TableTag.of("c2sc").value()), words(8, 0, 1, 0));
        var single = words(1, 0, 1, 8, 1, 6, 2, 1, 1, 1);
        var gsub = cat(words(1, 0, 10, 10 + scripts.length, 10 + scripts.length + features.length),
                scripts, features, words(1, 4), single);
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500), bar(535))
                .put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub).build());
        var out = new OutlineProbe();
        face.emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(384, out.coords[5] * 64);
        out.reset();
        face.emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(512, out.coords[5] * 64);
    }

    /// Isolated vowel signs contribute a dotted base only when the script has a shaping system.
    @Test void isolatedVowelSign() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                0x966, 0x966, 1, 0x25cc, 0x25cc, 2));
        var scripts = cat(words(1), ints(TableTag.of("dev2").value()), words(8, 4, 0, 0, 65535, 0));
        var gsub = cat(words(1, 0, 10, 10 + scripts.length, 12 + scripts.length), scripts, words(0, 0));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(700))
                .put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub);
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(512, out.coords[5] * 64);
        builder.tables.remove("GSUB");
        out.reset();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(538, out.coords[5] * 64);
    }

    /// Khmer currency symbols inherit the dotted circle height even without a GSUB table.
    @Test void khmerSymbolHeight() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                0x17db, 0x17db, 1, 0x25cc, 0x25cc, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(700)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(576, out.coords[5] * 64);
    }

    /// A Kannada base and its vowel sign contribute a single joined height.
    @Test void joinedReference() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(88, 0, 6,
                0xc85, 0xc85, 1, 0xca6, 0xca6, 2, 0xca8, 0xca8, 2,
                0xcb0, 0xcb0, 2, 0xcb8, 0xcb8, 2, 0xcbe, 0xcbe, 3));
        var scripts = cat(words(1), ints(TableTag.of("knd2").value()), words(8, 4, 0, 0, 65535, 1, 0));
        var features = cat(words(1), ints(TableTag.of("pres").value()), words(8, 0, 1, 0));
        var ligature = words(4, 0, 1, 8, 1, 18, 1, 8, 1, 4, 4, 2, 3, 1, 1, 2);
        var gsub = cat(words(1, 0, 10, 10 + scripts.length, 10 + scripts.length + features.length),
                scripts, features, words(1, 4), ligature);
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500), bar(300), bar(700))
                .put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub);
        var sink = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, sink);
        assertEquals(512, sink.coords[5] * 64);
        builder.tables.remove("GSUB");
        sink.reset();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, sink);
        assertEquals(538, sink.coords[5] * 64);
    }

    /// Isolated vertices follow a nearby edge but do not establish a new stem.
    @Test void isolatedVertex() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 'x', 'x', 2));
        var point = cat(words(2, 0, 0, 500, 700, 3, 4, 0), bytes(1, 1, 1, 1, 1),
                words(0, 500, 0, -500, 250, 0, 0, 700, 0, -2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), point, bar(500)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(512, out.coords[5] * 64);
        assertEquals(512, out.coords[9] * 64);
    }

    /// A longer return stroke replaces the outgoing run without snapping its first point.
    @Test void reversingRun() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(28, 0, 1, 0x4e00, 0x4e00, 1));
        var glyph = cat(words(1, 0, 0, 74, 720, 5, 0), bytes(1, 1, 1, 1, 1, 1),
                words(0, 0, 70, 0, 4, -74, 0, 700, 0, -400, 420, -720));
        var out = new OutlineProbe();
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), glyph)
                .put(TableTag.HMTX, words(500, 0, 600, 0)).put(TableTag.CMAP, cmap).build());
        face.emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(53, out.coords[4] * 64);
        assertEquals(54, out.coords[6] * 64);
        assertEquals(57, out.coords[8] * 64);
    }

    /// A two-point contour pairs with the outer stroke in its original traversal order.
    @Test void axialContourStart() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(28, 0, 1, 0x4e00, 0x4e00, 1));
        var glyph = cat(words(2, 60, 0, 667, 700, 3, 5, 0), bytes(1, 1, 1, 1, 1, 1),
                words(60, 0, 607, 0, -532, 0, 0, 700, 0, -700, 100, 400));
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), glyph)
                .put(TableTag.CMAP, cmap).put(TableTag.HMTX, words(500, 0, 750, 60)).build());
        var out = new OutlineProbe();
        face.emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(60, out.coords[0] * 64);
        assertEquals(526, out.coords[4] * 64);
        assertEquals(118, out.coords[8] * 64);
    }

    /// Three closely spaced bars retain their ink and counters after reflection.
    @Test void denseStems() {
        var sink = new OutlineProbe();
        sample().emitOutline(4, 10, true, OutlineHinting.AUTO_LIGHT, sink);
        assertEquals(3, sink.contours);
        for (int i = 5; i < sink.used; i += 4) assertTrue(sink.coords[i] < sink.coords[i - 4]);
    }

    /// A composite inherits the left phantom point before scaling or rounding.
    @Test void inheritedLightOrigin() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(28, 0, 1, 'A', 'B', 1));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(500), composite(0x203, 1, 35, 0))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var face = FontFace.parse(builder.build());
        var out = new OutlineProbe();
        face.emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(36, out.coords[0] * 64);
        assertEquals(420, out.coords[4] * 64);
        out.reset();
        face.emitOutline(2, 12, false, OutlineHinting.NONE, out);
        assertEquals(.42f, out.coords[0], 1e-6f);
    }

    /// A stem split over two pixels shifts by the light displacement limit without changing width.
    @Test void ideographicStem() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(28, 0, 1, 0x4e28, 0x4e28, 1));
        var stroke = cat(words(1, 60, 0, 135, 700, 3, 0), bytes(1, 1, 1, 1),
                words(60, 75, 0, -75, 0, 0, 700, 0));
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), stroke)
                .put(TableTag.HMTX, words(500, 0, 600, 60)).put(TableTag.CMAP, cmap).build());
        var scratch = new GlyphOutlineScratch();
        var sink = new OutlineProbe();
        for (boolean flip : new boolean[]{false, true}) {
            sink.reset();
            assertTrue(face.emitOutline(1, 12, flip, OutlineHinting.AUTO_LIGHT, sink, scratch));
            assertEquals(60, sink.coords[0] * 64);
            assertEquals(104 + 14, sink.coords[2] * 64);
            assertEquals(flip ? -538 : 538, sink.coords[5] * 64);
        }
        sink.reset();
        face.emitOutline(1, 12, false, OutlineHinting.NONE, sink, scratch);
        assertEquals(.72f, sink.coords[0], 1e-6f);
    }

    /// A later stroke can overtake the far edge of the first stem during centering.
    @Test void interleavedStems() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'A', 'A', 1, 'H', 'H', 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(),
                composite(35, 3, 0, 160, 3, 3, 600, 212), bar(700), bar(70)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(197, out.coords[9] * 64);
        assertEquals(out.coords[9], out.coords[5]);
    }

    /// The tail of Q aligns to the same descender zone as p in FreeType LIGHT.
    @Test void capitalTail() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3,
                'H', 'H', 1, 'Q', 'Q', 2, 'p', 'p', 3));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700),
                composite(35, 4, 0, -250, 3, 1, 0, 0), composite(3, 4, 0, -250), bar(60))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(-192, out.coords[1] * 64);
    }

    /// Greek mu takes priority over its lower-valued micro sign alias for alignment.
    @Test void scriptPriorityAcrossAliases() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(64, 0, 4,
                0xb5, 0xb5, 1, 0x398, 0x398, 2, 0x3b1, 0x3b1, 3, 0x3bc, 0x3bc, 1));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(700), bar(533))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var face = FontFace.parse(builder.build());
        var out = new OutlineProbe();
        face.emitOutline(1, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(576, out.coords[5] * 64);
        assertEquals(0xb5, face.unicodeMappingsForGlyphs(java.util.List.of(1)).get(1));
    }

    /// A descending script can follow a serif base across an intermediate edge.
    @Test void descendingSerif() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3,
                0x915, 0x915, 1, 0x920, 0x920, 2, 0x932, 0x932, 3));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(155), bar(80),
                composite(35, 4, 0, 0, 35, 2, 240, 40, 3, 5, 120, 100), bar(95), bar(55))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(107, out.coords[5] * 64);
        assertEquals(128, out.coords[13] * 64);
    }

    /// Glyphs mapped to U+058B and U+058C share the capital alignment zones.
    @Test void armenianSymbols() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                0x531, 0x531, 1, 0x58b, 0x58c, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(700), bar(700))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var face = FontFace.parse(builder.build());
        for (int id : new int[]{2, 3}) {
            var out = new OutlineProbe();
            face.emitOutline(id, 12, false, OutlineHinting.AUTO_LIGHT, out);
            assertEquals(512, out.coords[5] * 64);
        }
    }

    /// Greek descenders remain eligible for alignment without a designated small-letter baseline.
    @Test void greekDescender() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3,
                0x398, 0x398, 1, 0x3b1, 0x3b2, 2, 0x3e3, 0x3e3, 3));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500),
                composite(3, 4, 0, -270), bar(90)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(-192, out.coords[1] * 64);
    }

    /// Adlam's non-base range must not suppress the Latin Extended-G baseline.
    @Test void supplementaryLatinBaseline() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 0x1df00, 0x1df00, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(700)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(0, out.coords[1] * 64);
        assertEquals(512, out.coords[5] * 64);
    }

    /// The dot takes precedence over both a plain input and a competing cedilla rule.
    @Test void sharedAccentAlternate() {
        var plain = ints('A', 'A', 1, 'i', 'i', 2, 'x', 'x', 3);
        var listed = words(1, 2, 1, 2);
        checkSharedAccent(plain, listed, 448);
        checkSharedAccent(ints('i', 'i', 2, 'x', 'x', 3, 0xc7, 0xc7, 1), listed, 448);
        // In the final coverage range only the first input contributes an accent rule.
        checkSharedAccent(plain, words(2, 1, 1, 2, 0), 436);
    }

    /// Both glyphs substitute to the same dotted form, with the i second in coverage order.
    private static void checkSharedAccent(byte[] groups, byte[] coverage, int bottom) {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3), groups);
        var scripts = cat(words(1), ints(TableTag.of("latn").value()), words(8, 4, 0, 0, 65535, 1, 0));
        var features = cat(words(1), ints(TableTag.of("salt").value()), words(8, 0, 1, 0));
        var single = cat(words(1, 0, 1, 8, 2, 10, 2, 4, 4), coverage);
        var gsub = cat(words(1, 0, 10, 10 + scripts.length, 10 + scripts.length + features.length),
                scripts, features, words(1, 4), single);
        var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), bar(700), bar(500), bar(500),
                composite(35, 3, 0, 0, 3, 5, 0, 550), bar(100)).put(TableTag.CMAP, cmap).put(TableTag.GSUB, gsub).build());
        var out = new OutlineProbe();
        face.emitOutline(4, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(6, out.coords[5]);
        assertEquals(bottom, out.coords[9] * 64);
    }

    /// Inner contours within a top wave retain their scaled coordinates.
    @Test void waveWithInnerContour() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 0xc3, 0xc3, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700),
                composite(35, 3, 0, 375, 3, 4, 0, 280), bar(55), bar(230)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(288, out.coords[1] * 64);
        assertEquals(330, out.coords[5] * 64);
        assertEquals(199, out.coords[9] * 64);
    }

    /// Centering a short wave can bring its required separation back inside the movement limit.
    @Test void centeredWaveClearance() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 0xc3, 0xc3, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(833),
                composite(35, 1, 0, 0, 3, 3, 0, 833), bar(100)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(10, out.coords[5]);
        assertEquals(11, out.coords[9]);
    }

    /// Only the upper wave is re-centered after separating a stacked accent from its base.
    @Test void stackedWaveCentering() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 0x1eaa, 0x1eaa, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(833),
                composite(35, 1, 0, 0, 35, 3, 0, 850, 3, 4, 0, 990), bar(83), bar(120))
                .put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(768, out.coords[13] * 64);
        assertEquals(804, out.coords[17] * 64);
        assertEquals(896, out.coords[21] * 64);
    }

    /// Centering a wave below the baseline can cancel the downward clearance adjustment.
    @Test void bottomWaveClearance() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2,
                'H', 'H', 1, 0x1e1a, 0x1e1a, 2));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700),
                composite(35, 1, 0, 0, 3, 3, 0, -155), bar(120)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var out = new OutlineProbe();
        FontFace.parse(builder.build()).emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out);
        assertEquals(-148, out.coords[9] * 64);
        assertEquals(-56, out.coords[13] * 64);
    }

    /// A detached dot retains one pixel of clearance above the fitted lowercase stem.
    @Test void dotClearance() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(52, 0, 3,
                'H', 'H', 1, 'i', 'i', 2, 'x', 'x', 3));
        var builder = new TestFontBuilder().glyphs(false, bytes(), bar(700),
                composite(35, 3, 0, 0, 3, 4, 0, 550), bar(500), bar(100)).put(TableTag.CMAP, cmap);
        builder.tables.remove("GSUB");
        var face = FontFace.parse(builder.build());
        var out = new OutlineProbe();
        var scratch = new GlyphOutlineScratch();
        face.emitOutline(2, 12, false, OutlineHinting.AUTO_LIGHT, out, scratch);
        assertEquals(6, out.coords[5]);
        assertEquals(7, out.coords[9]);
        out.reset();
        face.emitOutline(3, 12, false, OutlineHinting.AUTO_LIGHT, out, scratch);
        assertEquals(6, out.coords[5]);
    }

    /// Missing Mongolian zones leave mapped forms scaled. An unassigned glyph uses the fallback stem fitter.
    @Test void mongolianJoins() {
        var cmap = cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(40, 0, 2, 65, 69, 6, 0x1820, 0x1823, 1));
        for (int base : new int[]{275, 460}) {
            var letter = composite(3, 5, 0, base);
            var face = FontFace.parse(new TestFontBuilder().glyphs(false, bytes(), letter, letter, letter,
                    composite(35, 5, 0, base, 3, 5, 0, 700), bar(85), bar(600), bar(610), bar(620),
                    bar(630), bar(640), letter).put(TableTag.CMAP, cmap)
                    .put(TableTag.HMTX, words(500, 0, 600, -400, -400, -400, -400, 0, 0, 0, 0, 0, 0, -400)).build());
            int bottom = base == 275 ? 176 : 294;
            int top = base == 275 ? 230 : 349;
            for (int id : new int[]{1, 4, 11}) {
                var sink = new OutlineProbe();
                face.emitOutline(id, 10, false, OutlineHinting.AUTO_LIGHT, sink);
                int displacement = id == 11 ? 14 : 0;
                assertEquals(bottom + displacement, sink.coords[1] * 64);
                assertEquals(top + displacement, sink.coords[5] * 64);
                assertEquals(5, sink.coords[4]);
            }
        }
    }

    /// Light fitting shares the native CFF grid for endpoints and controls in either orientation.
    @Test void cubic() {
        var face = CffOutlineTest.classic(false);
        var scratch = new GlyphOutlineScratch();
        var smooth = new OutlineProbe();
        var light = new OutlineProbe();
        for (boolean flip : new boolean[]{false, true}) {
            smooth.reset();
            light.reset();
            assertTrue(face.emitOutline(0, 14, flip, OutlineHinting.SMOOTH, smooth, scratch));
            assertTrue(face.emitOutline(0, 14, flip, OutlineHinting.AUTO_LIGHT, light, scratch));
            assertEquals(3, light.curves);
            assertEquals(smooth.used, light.used);
            assertEquals(8, light.coords[0] * 64);
            for (int i = 0; i < light.used; i++) assertEquals(smooth.coords[i], light.coords[i]);
        }
    }
}
