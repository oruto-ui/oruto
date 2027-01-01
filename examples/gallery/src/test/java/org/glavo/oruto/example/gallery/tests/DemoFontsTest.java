package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.example.gallery.DemoFonts;
import org.glavo.oruto.font.BaselineTag;
import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextBaseline;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Browser font selection without access to the machine's installed fonts.
@NotNullByDefault
final class DemoFontsTest {
    /// Reads a gallery subset by its PostScript name.
    private static byte[] subset(String name) throws IOException {
        return Files.readAllBytes(Path.of("src/wasm/fonts", name + ".ttf"));
    }

    /// Starts with the initial CJK face as the only available font.
    private static DemoFonts initial() throws IOException {
        var face = FontFace.parse(MemorySegment.ofArray(subset("GallerySansCJK-Regular")));
        return new DemoFonts(List.of(face), new ResourceLifecycleTracker());
    }

    /// The browser's name remains the default even if an unrelated face is loaded later.
    @Test void localStartupFamily() throws IOException {
        var face = FontFace.parse(MemorySegment.ofArray(subset("GallerySansCJK-Regular")));
        try (var fonts = new DemoFonts("Browser UI", face, new ResourceLifecycleTracker())) {
            assertTrue(fonts.catalog().isEmpty());
            fonts.registerLocalFace("Sample", "GallerySansArabic-Regular", subset("GallerySansArabic-Regular"));
            assertSame(face, fonts.chain(Locale.ENGLISH).entries().getFirst().face());
        }
    }

    /// Keycaps need a single face covering both the digit and the enclosing mark.
    @Test void bundledEmojiClusters() throws IOException {
        try (var fonts = initial()) {
            fonts.registerLocalFace("Gallery Emoji", "GalleryEmoji-Regular", subset("GalleryEmoji-Regular"));
            var chain = fonts.chain(Locale.SIMPLIFIED_CHINESE);
            var emoji = chain.entries().stream().filter(entry -> entry.face().glyphId(0x20e3) != 0)
                    .findFirst().orElseThrow();
            assertNotEquals(0, emoji.face().glyphId('1'));
            var style = TextStyle.builder(chain, 16).build();
            var engine = new TextLayoutEngine();
            var constraints = new TextLayoutConstraints(500, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                    TextAlign.START, 0, 64);
            for (String cluster : List.of("1\ufe0f\u20e3", "\ud83d\udc4d\ud83c\udffd", "\u2764\ufe0f",
                    "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66")) {
                var runs = engine.layout(TextParagraph.of(cluster, style), constraints).glyphRuns();
                assertEquals(1, runs.size(), cluster);
                var run = runs.getFirst();
                assertEquals(emoji.id(), run.fontId(), cluster);
                assertEquals(1, run.glyphCount(), cluster);
                assertNotEquals(0, run.glyphId(0), cluster);
            }
            assertNotEquals(emoji.id(), chain.resolve('1').id());
        }
    }

    /// A fallback emoji face can assign a whole emoji cell to a regular ASCII space.
    @Test void emojiSpacingUsesTextMetrics() throws IOException {
        try (var fonts = initial()) {
            fonts.registerLocalFace("Gallery Emoji", "GalleryEmoji-Regular", subset("GalleryEmoji-Regular"));
            var style = TextStyle.builder(fonts.chain(Locale.SIMPLIFIED_CHINESE), 16).build();
            var engine = new TextLayoutEngine();
            var constraints = new TextLayoutConstraints(500, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                    TextAlign.START, 0, 64);
            java.util.function.ToDoubleFunction<String> width = text -> engine
                    .layout(TextParagraph.of(text, style), constraints).lines().getFirst().bounds().width();
            String heart = "\u2764\ufe0f";
            double spaces = width.applyAsDouble("0   0") - width.applyAsDouble("00");
            assertEquals(spaces, width.applyAsDouble(heart + "   " + heart) - width.applyAsDouble(heart + heart),
                    0.01);
        }
    }

    /// Bundled names are selectable without reading deferred assets or exposing them as user imports.
    @Test void bundledCatalog() throws IOException {
        try (var fonts = initial()) {
            var initial = fonts.catalog().getFirst();
            assertEquals("Gallery Sans CJK", initial.name());
            assertTrue(initial.bundled());
            assertFalse(initial.custom());
            fonts.installBundledFamilies(List.of("Gallery Sans Arabic", "gallery sans arabic", "gallery sans cjk",
                    "  ", "Last Resort"));
            var catalog = fonts.catalog();
            assertEquals(2, catalog.size());
            assertEquals("Gallery Sans Arabic", catalog.getFirst().name());
            assertEquals(2, catalog.getFirst().faceCount());
            assertTrue(catalog.getFirst().bundled());
            assertEquals(initial, catalog.getLast());
            assertEquals(1, fonts.manager().loadedFaceCount());
        }
    }

    /// Directory entries describe families without replacing the initial default.
    @Test void localCatalog() throws IOException {
        try (var fonts = initial()) {
            var initial = fonts.chain(Locale.ROOT).entries().getFirst();
            assertEquals("Gallery Sans CJK", initial.face().familyName());
            fonts.installLocalFamilies(List.of("Zeta", "  ", "LastResort", "Last Resort", " Segoe UI ", "segoe ui"));
            var catalog = fonts.catalog();
            assertEquals(List.of("Segoe UI", "Zeta", "Gallery Sans CJK"),
                    catalog.stream().map(DemoFonts.FontFamilyEntry::name).toList());
            assertEquals(2, catalog.getFirst().faceCount());
            assertEquals(1, catalog.get(1).faceCount());
            assertFalse(catalog.getFirst().custom());
            assertFalse(catalog.getFirst().bundled());
            assertTrue(catalog.getLast().bundled());
            assertEquals(initial.id(), fonts.chain(Locale.ROOT).entries().getFirst().id());
        }
    }

    /// Refreshing a system catalog hides and restores the same bundled row.
    @Test void localFamilyShadowsBundle() throws IOException {
        try (var fonts = initial()) {
            var bundled = fonts.catalog();
            fonts.installLocalFamilies(List.of(" gallery sans cjk "));
            var local = fonts.catalog();
            assertEquals(1, local.size());
            assertEquals(DemoFonts.FontOrigin.SYSTEM, local.getFirst().origin());
            fonts.installLocalFamilies(List.of());
            assertEquals(bundled, fonts.catalog());
        }
    }

    /// A failed read can be retried, and the browser's family alias takes priority for system-ui.
    @Test void localFaceRetainsInitialFallback() throws IOException {
        try (var fonts = initial()) {
            fonts.installLocalFamilies(List.of("Segoe UI"));
            var initial = fonts.chain(Locale.ROOT).entries().getFirst();
            String name = "GallerySansArabic-Regular";
            assertThrows(FontException.class, () -> fonts.registerLocalFace("Segoe UI", name, new byte[0]));
            assertEquals(initial.id(), fonts.chain(Locale.ROOT).entries().getFirst().id());

            fonts.registerLocalFace("Segoe UI", name, subset(name));
            var chain = fonts.chain(Locale.ROOT);
            assertEquals(name, chain.entries().getFirst().face().postScriptName());
            assertEquals(initial.id(), chain.resolve(0x4e2d).id());
            assertFalse(fonts.catalog().getFirst().custom());
        }
    }

    /// A later directory snapshot cannot shadow a user-supplied font of the same family.
    @Test void manualImportShadowsLocalFamily() throws IOException {
        try (var fonts = initial()) {
            fonts.installBundledFamilies(List.of("Gallery Sans Arabic"));
            fonts.loadFontBytes(subset("GallerySansArabic-Regular"), "Arabic.ttf");
            var imported = fonts.catalog().getFirst();
            assertTrue(imported.custom());
            fonts.installLocalFamilies(List.of("Other", "gallery sans arabic"));
            var catalog = fonts.catalog();
            assertEquals(3, catalog.size());
            assertEquals(imported, catalog.getFirst());
            assertEquals("Other", catalog.get(1).name());
            assertEquals("Gallery Sans CJK", catalog.getLast().name());
        }
    }

    /// Mixed Latin, punctuation, and CJK runs using GallerySansCJK-Regular's BASE table stay aligned.
    @Test void cjkBaseTableAlignsWithLatinBaseline() throws IOException {
        var cjkFace = FontFace.parse(MemorySegment.ofArray(subset("GallerySansCJK-Regular")));
        assertTrue(cjkFace.hasBaselineTable());
        assertEquals(BaselineTag.IDEOGRAPHIC, cjkFace.defaultBaseline("hani", false));

        byte[] mongolianBytes = Files.readAllBytes(Path.of(
                "../../modules/oruto-font/src/test/resources/org/glavo/oruto/font/tests/fonts/NotoSansMongolian-Regular.ttf"));
        var mongolianFace = FontFace.parse(MemorySegment.ofArray(mongolianBytes));

        var engine = new TextLayoutEngine();
        var horiz = new TextLayoutConstraints(800f, WritingMode.HORIZONTAL_TB, TextDirection.LTR,
                TextAlign.START, 0, 64).withBaseline(TextBaseline.AUTO);
        var vert = new TextLayoutConstraints(800f, WritingMode.VERTICAL_RL, TextDirection.LTR,
                TextAlign.START, 0, 64).withBaseline(TextBaseline.AUTO);

        try (var cjkOnly = initial()) {
            var chain = cjkOnly.chain(Locale.SIMPLIFIED_CHINESE);
            for (var sample : List.of(
                    new java.util.AbstractMap.SimpleEntry<>("Oruto \u5c55\u5385", 28f),
                    new java.util.AbstractMap.SimpleEntry<>("WEBGL2 \u00b7 \u7a7a\u95f2 \u00b7 \u96f6\u5524\u9192", 11f))) {
                var style = TextStyle.builder(chain, sample.getValue()).build();
                var result = engine.layout(TextParagraph.of(sample.getKey(), style), horiz);
                assertFalse(result.positionedGlyphRuns().isEmpty());
                for (var run : result.positionedGlyphRuns()) {
                    assertEquals(result.firstBaseline(), run.y(), 1e-4f, sample.getKey());
                }
            }

            var vStyle = TextStyle.builder(chain, 24f).build();
            var vResult = engine.layout(TextParagraph.of("Oruto \u5c55\u5385", vStyle), vert);
            var uprightRun = vResult.positionedGlyphRuns().stream()
                    .filter(r -> r.glyphRun().orientation() == org.glavo.oruto.base.resource.GlyphOrientation.HORIZONTAL_0)
                    .findFirst().orElseThrow();
            assertEquals(vResult.firstBaseline(), uprightRun.x(), 1e-4f);
        }

        try (var mixed = new DemoFonts(List.of(mongolianFace, cjkFace), new ResourceLifecycleTracker())) {
            var chain = mixed.chain(Locale.SIMPLIFIED_CHINESE);
            for (var sample : List.of(
                    new java.util.AbstractMap.SimpleEntry<>("Oruto \u5c55\u5385", 28f),
                    new java.util.AbstractMap.SimpleEntry<>("WEBGL2 \u00b7 \u7a7a\u95f2 \u00b7 \u96f6\u5524\u9192", 11f))) {
                var style = TextStyle.builder(chain, sample.getValue()).build();
                var result = engine.layout(TextParagraph.of(sample.getKey(), style), horiz);
                assertFalse(result.positionedGlyphRuns().isEmpty());
                for (var run : result.positionedGlyphRuns()) {
                    assertEquals(result.firstBaseline(), run.y(), 1e-4f, sample.getKey());
                }
            }
        }
    }
}
