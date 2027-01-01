package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.host.DirectorySystemFontProvider;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.FontDirectoryScanner;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.glavo.oruto.text.FontSlant.*;
import static java.util.Locale.*;
import static org.junit.jupiter.api.Assertions.*;

/// Style selection and mapping lifetimes without dependencies on installed fonts.
@NotNullByDefault
final class FontManagerMatchingTest {
    /// Closing a memory-only catalog is idempotent and invalidates later registrations.
    @Test void closeInMemoryCatalog() {
        var manager = new FontManager(new SystemFontCatalog(List.of(), Map.of()));
        var face = TestFonts.face();
        var id = manager.registerFace("Fixture", face);
        assertSame(face, manager.resolveFace(id));
        manager.close();
        manager.close();
        assertNull(manager.resolveFace(id));
        assertThrows(IllegalStateException.class, () -> manager.registerFace("Fixture", face));
        assertThrows(IllegalStateException.class, () -> manager.onMissingGlyph(null));
    }

    /// Repackages the common test outlines with a Han glyph, requested OS/2 style and optional weight axis.
    private static byte[] fixture(int weight, FontSlant slant, boolean variable) {
        return fixture(weight, slant, variable, 5, false);
    }

    /// Synthesizes static width classes or a width and optical-size design space.
    private static byte[] fixture(int weight, FontSlant slant, boolean variable, int width, boolean design) {
        var tables = new TreeMap<String, byte[]>();
        for (String tag : List.of("head", "maxp", "hhea", "hmtx", "glyf", "loca")) {
            var data = Objects.requireNonNull(TestFonts.face().tableData(TableTag.of(tag)));
            tables.put(tag, data.toArray(ValueLayout.JAVA_BYTE));
        }
        tables.put("cmap", ByteBuffer.allocate(40).putInt(1).putInt(0x3000a).putInt(12)
                .putInt(12 << 16).putInt(28).putInt(0).putInt(1).putInt(0x4e2d).putInt(0x4e2e).putInt(65).array());
        int selection = switch (slant) { case NORMAL -> 0; case ITALIC -> 1; case OBLIQUE -> 512; };
        tables.put("OS/2", ByteBuffer.allocate(96).putShort(0, (short) 4).putShort(4, (short) weight)
                .putShort(6, (short) width).putShort(62, (short) selection).array());
        if (variable) {
            tables.put("fvar", ByteBuffer.allocate(36).putInt(0x10000).putInt(0x100002)
                    .putInt(0x10014).putInt(8).putInt(TableTag.of("wght").value())
                    .putInt(100 << 16).putInt(400 << 16).putInt(900 << 16).putInt(256).array());
        }
        if (design) {
            tables.put("fvar", ByteBuffer.allocate(56).putInt(0x10000).putInt(0x100002)
                    .putInt(0x20014).putInt(12).putInt(TableTag.of("wdth").value())
                    .putInt(50 << 16).putInt(100 << 16).putInt(150 << 16).putInt(256)
                    .putInt(TableTag.of("opsz").value()).putInt(8 << 16).putInt(12 << 16)
                    .putInt(32 << 16).putInt(257).array());
        }
        int offset = 12 + 16 * tables.size();
        int size = offset;
        for (var data : tables.values()) size += (data.length + 3) & ~3;
        var file = ByteBuffer.allocate(size).putInt(0x10000).putShort((short) tables.size()).position(12);
        for (var table : tables.entrySet()) {
            var bytes = table.getValue();
            file.putInt(TableTag.of(table.getKey()).value()).putInt(0).putInt(offset).putInt(bytes.length);
            file.put(offset, bytes);
            offset += (bytes.length + 3) & ~3;
        }
        return file.array();
    }

    /// A static face with explicit style fields.
    private static FontFace face(int weight, FontSlant slant) {
        return FontFace.parse(MemorySegment.ofArray(fixture(weight, slant, false)));
    }

    /// Selects a single application family.
    private static FontEntry select(FontManager manager, int weight, FontSlant slant) {
        return manager.resolveChain(List.of("Demo"), weight, slant, FontSynthesis.ALL, US).entries().getFirst();
    }

    /// A private catalog prevents accidental use of machine-specific faces.
    private static FontManager empty() { return new FontManager(new SystemFontCatalog(List.of(), Map.of())); }

    /// Cached misses preserve the primary .notdef until a new chain discovers the registered fallback.
    @Test void missingGlyphNotification() {
        try (var manager = empty()) {
            manager.registerFace("Latin", TestFonts.face());
            var misses = new ArrayList<Integer>();
            manager.onMissingGlyph(misses::add);
            var chain = manager.resolveChain(List.of("Latin"), 400, NORMAL, FontSynthesis.ALL, US);
            assertNotEquals(0, chain.resolve('A').face().glyphId('A'));
            assertTrue(misses.isEmpty());

            var missing = chain.resolve(0x4e2d);
            assertSame(chain.entries().getFirst(), missing);
            assertEquals(0, missing.face().glyphId(0x4e2d));
            assertSame(missing, chain.resolve(0x4e2d));
            assertEquals(List.of(0x4e2d), misses);

            var han = manager.registerFace("Han", face(400, NORMAL));
            var updated = manager.resolveChain(List.of("Latin"), 400, NORMAL, FontSynthesis.ALL, US);
            assertEquals(han, updated.resolve(0x4e2d).id());
            assertEquals(List.of(0x4e2d), misses);
        }
    }

    /// Replacing the listener gives new requests a fresh cache and detaches the previous callback.
    @Test void replaceMissingGlyphListener() {
        try (var manager = empty()) {
            manager.registerFace("Latin", TestFonts.face());
            var first = new ArrayList<Integer>();
            var second = new ArrayList<Integer>();
            manager.onMissingGlyph(first::add);
            manager.resolveChain(List.of("Latin"), 400, NORMAL, FontSynthesis.ALL, US).resolve(0x4e2d);
            manager.onMissingGlyph(second::add);
            var chain = manager.resolveChain(List.of("Latin"), 400, NORMAL, FontSynthesis.ALL, US);
            chain.resolve(0x4e2d);
            manager.onMissingGlyph(null);
            chain.resolve(0x4e2e);
            assertEquals(List.of(0x4e2d), first);
            assertEquals(List.of(0x4e2d), second);
        }
    }

    /// An unsuccessful color probe still has a usable monochrome glyph despite incomplete index data.
    @Test void monochromeGlyphIsNotMissing(@TempDir Path dir) throws IOException {
        var file = Files.write(dir.resolve("han.ttf"), fixture(400, NORMAL, false));
        var descriptor = new SystemFontDescriptor("Han", 400, false, false, file, 0, 1L, 0, 0,
                false, false, false, List.of());
        try (var manager = new FontManager(new SystemFontCatalog(List.of(descriptor), Map.of()))) {
            manager.onMissingGlyph(cp -> fail("Unexpected missing glyph for " + cp));
            var chain = manager.resolveChain(List.of("Han"), 400, NORMAL, FontSynthesis.ALL, US);
            assertNotEquals(0, chain.resolve(0x4e2d, true).face().glyphId(0x4e2d));
        }
    }

    /// CSS searches toward 500 first only for requests inside the 400–500 interval.
    @Test void weightOrder() {
        try (var manager = empty()) {
            var light = manager.registerFace("Demo", face(300, NORMAL));
            var regular = manager.registerFace("Demo", face(400, NORMAL));
            var heavy = manager.registerFace("Demo", face(700, NORMAL));
            assertEquals(light, select(manager, 399, NORMAL).id());
            assertEquals(regular, select(manager, 500, NORMAL).id());
            assertEquals(heavy, select(manager, 501, NORMAL).id());
            var medium = manager.registerFace("Demo", face(500, NORMAL));
            assertEquals(medium, select(manager, 401, NORMAL).id());
            assertEquals(regular, select(manager, 400, NORMAL).id());
        }
    }

    /// Exact slant outranks closer weights and alternate real slants outrank synthesis.
    @Test void slantOrder() {
        try (var manager = empty()) {
            manager.registerFace("Demo", face(400, NORMAL));
            var oblique = manager.registerFace("Demo", face(700, OBLIQUE));
            assertEquals(oblique, select(manager, 400, ITALIC).id());
            var italic = manager.registerFace("Demo", face(300, ITALIC));
            assertEquals(italic, select(manager, 700, ITALIC).id());
            assertEquals(oblique, select(manager, 300, OBLIQUE).id());
        }
    }

    /// The matching variable design wins a tie with a static face.
    @Test void variableAxis() {
        try (var manager = empty()) {
            var variable = manager.registerFace("Demo", FontFace.parse(MemorySegment.ofArray(fixture(400, NORMAL, true))));
            manager.registerFace("Demo", face(650, NORMAL));
            var entry = select(manager, 650, NORMAL);
            assertEquals(variable, entry.id());
            assertEquals(8192, entry.face().variations().coordF2Dot14(0));
            assertFalse(entry.syntheticBold());
        }
    }

    /// A CJK fallback preserves requested weight and uses the locale's glyph variant.
    @Test void regionalHan() {
        try (var manager = empty()) {
            manager.registerFace("Latin", TestFonts.face());
            var cjk = face(700, NORMAL);
            var sc = manager.registerFace("Microsoft YaHei UI", cjk);
            manager.registerFace("Microsoft YaHei UI", face(400, NORMAL));
            var tc = manager.registerFace("Microsoft JhengHei UI", cjk);
            var jp = manager.registerFace("Meiryo", cjk);
            var kr = manager.registerFace("Malgun Gothic", cjk);
            Map.of(CHINA, sc, TAIWAN, tc, JAPAN, jp, KOREA, kr).forEach((locale, expected) -> {
                var chain = manager.resolveChain(List.of("Latin", "system-ui"), 700, NORMAL, FontSynthesis.ALL, locale);
                var actual = chain.resolve(0x4e2d);
                assertEquals(expected, actual.id());
                assertFalse(actual.syntheticBold());
            });
        }
    }

    /// Synthetic styles are opt-out even for faces lacking both axes.
    @Test void synthesis() {
        try (var manager = empty()) {
            manager.registerFace("Demo", TestFonts.face());
            var enabled = select(manager, 700, ITALIC);
            assertTrue(enabled.syntheticBold());
            assertNotEquals(0f, enabled.syntheticObliqueSkew());
            var disabled = manager.resolveChain(List.of("Demo"), 700, ITALIC, FontSynthesis.NONE, US).entries().getFirst();
            assertFalse(disabled.syntheticBold());
            assertEquals(0f, disabled.syntheticObliqueSkew());
        }
    }

    /// An untouched family stays unopened, repeated lookups share the mapping and close invalidates it.
    @Test void lazyMapping(@TempDir Path dir) throws IOException {
        var file = Files.write(dir.resolve("test.ttf"), fixture(400, NORMAL, false));
        var unused = Files.copy(file, dir.resolve("unused.ttf"));
        var provider = new SystemFontCatalog(List.of(
                new SystemFontDescriptor("Demo", 400, false, false, file, 0, 0, 0, 0, false, false, false, List.of()),
                new SystemFontDescriptor("Unused", 400, false, false, unused, 0, 0, 0, 0, false, false, false, List.of())),
                Map.of());
        MemorySegment table;
        try (var manager = new FontManager(provider)) {
            assertEquals(0, manager.loadedFaceCount());
            var first = select(manager, 400, NORMAL);
            assertEquals(first.id(), select(manager, 500, NORMAL).id());
            assertEquals(1, manager.loadedFaceCount());
            table = Objects.requireNonNull(first.face().tableData(TableTag.HEAD));
            assertTrue(table.isMapped());
            assertTrue(table.scope().isAlive());
        }
        assertFalse(table.scope().isAlive());
        assertThrows(IllegalStateException.class, () -> table.get(ValueLayout.JAVA_BYTE, 0));
        Files.delete(file);
    }

    /// Resolving one weight in a multi-weight static family must not open unrelated static faces.
    @Test void singleWeightOpensOnlyMatchingStaticFace(@TempDir Path dir) throws IOException {
        var light = Files.write(dir.resolve("light.ttf"), fixture(300, NORMAL, false));
        var regular = Files.write(dir.resolve("regular.ttf"), fixture(400, NORMAL, false));
        var bold = Files.write(dir.resolve("bold.ttf"), fixture(700, NORMAL, false));
        var provider = new SystemFontCatalog(List.of(
                new SystemFontDescriptor("Family", 300, false, false, light, 0, 0, 0, 0, false, false, false, List.of()),
                new SystemFontDescriptor("Family", 400, false, false, regular, 0, 0, 0, 0, false, false, false, List.of()),
                new SystemFontDescriptor("Family", 700, false, false, bold, 0, 0, 0, 0, false, false, false, List.of())),
                Map.of());
        try (var manager = new FontManager(provider)) {
            var chosen = manager.resolveChain(List.of("Family"), 700, NORMAL, FontSynthesis.ALL, US).entries().getFirst();
            assertEquals(700, chosen.face().style().weightClass());
            assertEquals(1, manager.loadedFaceCount());
        }
    }

    /// Distinct characters discovered in a single face must remain one shaping run.
    @Test void discoveredDesignIsShared(@TempDir Path dir) throws IOException {
        var path = Files.write(dir.resolve("han.ttf"), fixture(700, NORMAL, false));
        var latinOnly = Files.copy(path, dir.resolve("latin.ttf"));
        var provider = new SystemFontCatalog(List.of(
                new SystemFontDescriptor("Latin only", 700, false, false, latinOnly, 0, 1L, 0, 0,
                        false, false, false, List.of()),
                new SystemFontDescriptor("Han", 700, false, false, path, 0, 1L << 59, 0, 0,
                        false, false, false, List.of("Localized"))), Map.of("Alias", List.of("Localized")));
        try (var manager = new FontManager(provider)) {
            manager.registerFace("Demo", TestFonts.face());
            var chain = manager.resolveChain(List.of("Demo"), 700, NORMAL, FontSynthesis.ALL, US);
            assertSame(chain, manager.resolveChain(List.of("Demo"), 700.1f, NORMAL, FontSynthesis.ALL, US));
            assertEquals(1, manager.loadedFaceCount());
            var han = chain.resolve(0x4e2d);
            assertSame(han, chain.resolve(0x4e2e));
            assertFalse(han.syntheticBold());
            assertEquals(2, manager.loadedFaceCount());
            assertEquals(han.id(), manager.resolveChain(List.of("alias"), 700, NORMAL, FontSynthesis.ALL, US)
                    .entries().getFirst().id());
            assertEquals(List.of(han.id()), manager.registerFontFile(path));
            assertEquals(List.of(han.id()), manager.registerFontFile(path));
            assertEquals(2, manager.loadedFaceCount());
        }
    }

    /// Width wins before slant and weight. Automatic optical size clamps to the axis.
    @Test void widthAndOpticalSize() {
        try (var manager = empty()) {
            manager.registerFace("Demo", face(400, NORMAL));
            var narrow = manager.registerFace("Demo", FontFace.parse(MemorySegment.ofArray(
                    fixture(700, ITALIC, false, 3, false))));
            var match = manager.resolveChain(List.of("Demo"), 400, NORMAL, FontSynthesis.ALL, US, 80, 14, true);
            assertEquals(narrow, match.entries().getFirst().id());
            manager.registerFace("Design", FontFace.parse(MemorySegment.ofArray(
                    fixture(400, NORMAL, false, 5, true))));
            var automatic = manager.resolveChain(List.of("Design"), 400, NORMAL, FontSynthesis.ALL, US, 75, 50, true);
            var manual = manager.resolveChain(List.of("Design"), 400, NORMAL, FontSynthesis.ALL, US, 75, 50, false);
            assertEquals(-.5f, automatic.entries().getFirst().face().variations().coordFloat(0));
            assertEquals(1f, automatic.entries().getFirst().face().variations().coordFloat(1));
            assertEquals(0f, manual.entries().getFirst().face().variations().coordFloat(1));
        }
    }

    /// Virtual frame times drive variable font weight transitions through the real layout cache.
    @Test void animatedFontWeight() {
        var variable = FontFace.parse(MemorySegment.ofArray(fixture(400, NORMAL, true)));
        var fonts = FontFallbackChain.of(new FontEntry(new FontResourceId(1), variable));
        var label = TextWidget.of("A").fonts(fonts);
        label.style(s -> s.fontWeight(400));
        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(240, 100), 1, Color.WHITE);
            runtime.mount(label, Environment.empty());
            runtime.commitFrame(0);
            runtime.runEventBatch(() -> label.style(s -> s.fontWeight(800)
                    .transition(StyleKey.FONT_WEIGHT, new TweenTransition(100, Easing.LINEAR))));
            runtime.commitFrame(1);
            runtime.commitFrame(51);
            assertEquals(600, label.presented(StyleKey.FONT_WEIGHT));
            assertEquals(0.4f, Objects.requireNonNull(label.lastLayoutResult()).glyphRuns().getFirst()
                    .variations().coordFloat(0), 0.001f);
            runtime.commitFrame(101);
            assertEquals(800, label.presented(StyleKey.FONT_WEIGHT));
            assertEquals(0.8f, Objects.requireNonNull(label.lastLayoutResult()).glyphRuns().getFirst()
                    .variations().coordFloat(0), 0.001f);
        }
    }

    /// Builds a minimal SFNT byte array with the specified family name, weight, and italic bit.
    private static byte[] namedFont(String name, int weight, boolean italic, int version) {
        var tables = new TreeMap<String, byte[]>();
        for (String tag : List.of("head", "maxp", "hhea", "hmtx", "glyf", "loca")) {
            tables.put(tag, Objects.requireNonNull(TestFonts.face().tableData(TableTag.of(tag)))
                    .toArray(ValueLayout.JAVA_BYTE));
        }
        var text = name.getBytes(StandardCharsets.UTF_16BE);
        tables.put("name", ByteBuffer.allocate(18 + text.length)
                .putShort((short) 0).putShort((short) 1).putShort((short) 18)
                .putShort((short) 3).putShort((short) 1).putShort((short) 0x409)
                .putShort((short) 1).putShort((short) text.length).putShort((short) 0)
                .put(text).array());
        tables.put("OS/2", ByteBuffer.allocate(96).putShort(0, (short) 4)
                .putShort(4, (short) weight).putShort(62, (short) (italic ? 1 : 0)).array());
        int offset = 12 + 16 * tables.size();
        int size = offset;
        for (var data : tables.values()) size += (data.length + 3) & ~3;
        var file = ByteBuffer.allocate(size).putInt(version).putShort((short) tables.size()).position(12);
        for (var table : tables.entrySet()) {
            var bytes = table.getValue();
            file.putInt(TableTag.of(table.getKey()).value()).putInt(0).putInt(offset).putInt(bytes.length);
            file.put(offset, bytes);
            offset += (bytes.length + 3) & ~3;
        }
        return file.array();
    }

    /// Exercises DirectorySystemFontProvider matching, regional fallback, and optional installed Windows fonts.
    @Test void directoryProvider(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("a.ttf"), namedFont("Segoe UI", 400, false, 0x10000));
        Files.write(dir.resolve("b.OTF"), namedFont("Segoe UI", 700, true, 0x4f54544f));
        Files.write(dir.resolve("bad.ttf"), new byte[]{0});
        assertEquals(2, FontDirectoryScanner.scan(dir).size());
        var provider = new DirectorySystemFontProvider(dir);
        assertEquals(700, provider.match(" seGOe UI ", 650, true).weight());
        assertEquals(400, provider.match("Segoe UI", 650, false).weight());
        assertNull(provider.match("Unknown", 400, false));
        assertEquals("Segoe UI", provider.defaultFallbackChain(Locale.US).getFirst().familyName());

        @Nullable String root = System.getenv("SystemRoot");
        Assumptions.assumeTrue(root != null && Files.isDirectory(Path.of(root, "Fonts")));
        var installed = new DirectorySystemFontProvider(Path.of(root, "Fonts"));
        assertFalse(installed.availableFonts().isEmpty());
        assertFalse(installed.defaultFallbackChain(Locale.US).isEmpty());
    }
}
