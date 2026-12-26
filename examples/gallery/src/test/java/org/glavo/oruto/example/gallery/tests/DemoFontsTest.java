package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.example.gallery.DemoFonts;
import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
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
        return Files.readAllBytes(Path.of("src/wasm/web/fonts", name + ".ttf"));
    }

    /// Starts with the bundled CJK face as the only available font.
    private static DemoFonts bundled() throws IOException {
        var face = FontFace.parse(MemorySegment.ofArray(subset("GallerySansCJK-Regular")));
        return new DemoFonts(List.of(face), new ResourceLifecycleTracker());
    }

    /// Directory entries describe families without replacing the bundled default.
    @Test void localCatalog() throws IOException {
        try (var fonts = bundled()) {
            var bundled = fonts.chain(Locale.ROOT).entries().getFirst();
            assertEquals("Gallery Sans CJK", bundled.face().familyName());
            assertTrue(fonts.catalog().isEmpty());
            fonts.installLocalFamilies(List.of("Zeta", "  ", "LastResort", "Last Resort", " Segoe UI ", "segoe ui"));
            var catalog = fonts.catalog();
            assertEquals(List.of("Segoe UI", "Zeta"), catalog.stream().map(DemoFonts.FontFamilyEntry::name).toList());
            assertEquals(2, catalog.getFirst().faceCount());
            assertEquals(1, catalog.getLast().faceCount());
            assertFalse(catalog.getFirst().custom());
            assertEquals(bundled.id(), fonts.chain(Locale.ROOT).entries().getFirst().id());
        }
    }

    /// A failed read can be retried, and the browser's family alias takes priority for system-ui.
    @Test void localFaceRetainsBundledFallback() throws IOException {
        try (var fonts = bundled()) {
            fonts.installLocalFamilies(List.of("Segoe UI"));
            var bundled = fonts.chain(Locale.ROOT).entries().getFirst();
            String name = "GallerySansArabic-Regular";
            assertThrows(FontException.class, () -> fonts.registerLocalFace("Segoe UI", name, new byte[0]));
            assertEquals(bundled.id(), fonts.chain(Locale.ROOT).entries().getFirst().id());

            fonts.registerLocalFace("Segoe UI", name, subset(name));
            var chain = fonts.chain(Locale.ROOT);
            assertEquals(name, chain.entries().getFirst().face().postScriptName());
            assertEquals(bundled.id(), chain.resolve(0x4e2d).id());
            assertFalse(fonts.catalog().getFirst().custom());
        }
    }

    /// A later directory snapshot cannot shadow a user-supplied font of the same family.
    @Test void manualImportShadowsLocalFamily() throws IOException {
        try (var fonts = bundled()) {
            fonts.loadFontBytes(subset("GallerySansArabic-Regular"), "Arabic.ttf");
            var imported = fonts.catalog().getFirst();
            assertTrue(imported.custom());
            fonts.installLocalFamilies(List.of("Other", "gallery sans arabic"));
            var catalog = fonts.catalog();
            assertEquals(2, catalog.size());
            assertEquals(imported, catalog.getFirst());
            assertEquals("Other", catalog.getLast().name());
        }
    }
}
