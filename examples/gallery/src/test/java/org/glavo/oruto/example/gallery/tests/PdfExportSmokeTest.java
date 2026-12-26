package org.glavo.oruto.example.gallery.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Smoke test verifying that exporting a live Oruto Gallery page produces a valid vector PDF 1.7 document.
@NotNullByDefault
class PdfExportSmokeTest {
    /// Exports the Overview gallery page via the packaged CLI --export-pdf path and validates PDF structure.
    @Test void exportsLiveGalleryPageToValidPdf(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("gallery-overview.pdf");
        Path log = dir.resolve("export.log");
        var process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED",
                "-jar", System.getProperty("oruto.galleryJar"),
                "--platform=headless",
                "--backend=cpu",
                "--preview-page=0",
                "--export-pdf=" + out)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "PDF export timed out");
            String output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
        } finally {
            process.destroyForcibly();
        }

        assertTrue(Files.exists(out), "Expected PDF output file");
        byte[] bytes = Files.readAllBytes(out);
        assertTrue(bytes.length > 500, "Exported PDF should be non-trivial");
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.7\n"), "Missing PDF-1.7 header");
        assertTrue(text.contains("/Type /Catalog"), "Missing PDF Catalog");
        assertTrue(text.contains("/Type /Page"), "Missing PDF Page");
        assertTrue(text.contains("xref\n"), "Missing xref table");
        assertTrue(text.endsWith("%%EOF\n"), "Missing %%EOF marker");
        assertTrue(text.contains("/Length1") || text.contains("/FontFile2"),
                "Expected embedded subset font(s) in live Gallery PDF export");
    }
}
