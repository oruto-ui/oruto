package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.example.gallery.OrutoGalleryMain;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end checks for the public Oruto Studio launcher.
@NotNullByDefault
final class StudioDemoTest {
    /// Headless export must render transparent PNG frames with non-empty content.
    @Test
    void headlessExportFrames(@TempDir Path dir) throws Exception {
        OrutoGalleryMain.main(new String[]{
                "--export-frames=" + dir,
                "--export-count=2",
                "--export-size=320x200",
                "--transparent",
                "--smoke"
        });
        var first = dir.resolve("frame-0001.png");
        var second = dir.resolve("frame-0002.png");
        assertTrue(Files.isRegularFile(first));
        assertTrue(Files.isRegularFile(second));
        assertTrue(Files.size(first) > 0);
        assertTrue(Files.size(second) > 0);
    }
}
