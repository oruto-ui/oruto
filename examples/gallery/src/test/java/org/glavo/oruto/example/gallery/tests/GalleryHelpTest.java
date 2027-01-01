package org.glavo.oruto.example.gallery.tests;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Checks the packaged demo's command-line help.
@NotNullByDefault
final class GalleryHelpTest {
    /// Help takes precedence over output requests and platform selection.
    @Test void printsUsageWithoutStartingDemo(@TempDir Path dir) throws Exception {
        Path frames = dir.resolve("frames");
        Path stdout = dir.resolve("stdout.txt");
        var process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", System.getProperty("oruto.galleryJar"),
                "--export-frames=" + frames, "--help", "--platform=invalid")
                .redirectOutput(stdout.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Demo help timed out");
            assertEquals(0, process.exitValue());
            assertFalse(Files.exists(frames));
            String help = Files.readString(stdout);
            assertTrue(help.startsWith("Usage: oruto-gallery"));
            assertTrue(help.contains("--help"));
            assertTrue(help.contains("--platform="));
            assertTrue(help.contains("--export-frames="));
            assertTrue(help.contains("--preview-tab="));
            assertTrue(help.contains("--preview-size="));
            assertTrue(help.contains("0 Overview"));
            assertTrue(help.contains("1 Controls & Forms"));
            assertTrue(help.contains("2 Typography & i18n"));
            assertTrue(help.contains("3 Data & Editing"));
            assertTrue(help.contains("4 Graphics & Motion"));
            assertTrue(help.contains("5 Hybrid & Platform"));
            assertTrue(help.contains("6 Widget Catalog"));
            assertTrue(help.contains("--enable-local-terminal"));
        } finally {
            process.destroyForcibly();
        }
    }
}
