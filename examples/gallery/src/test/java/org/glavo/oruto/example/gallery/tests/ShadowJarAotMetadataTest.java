package org.glavo.oruto.example.gallery.tests;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that the packaged shadow JAR preserves every module's GraalVM 25 reachability metadata without overwrites.
@NotNullByDefault
class ShadowJarAotMetadataTest {
    /// Ensures all native backends, resource-bearing libraries, and the demo itself retain unique metadata entries.
    @Test
    void shadowJarPreservesAllReachabilityMetadata() throws IOException {
        Path jar = Path.of(System.getProperty("oruto.galleryJar"));
        List<String> expectedModules = List.of(
                "oruto-font",
                "gallery",
                "oruto-platform-web",
                "oruto-platform-win32",
                "oruto-platform-macos",
                "oruto-platform-xdg", "oruto-platform-sdl3",
                "oruto-platform-kms",
                "oruto-gpu-d3d11",
                "oruto-gpu-vulkan",
                "oruto-gpu-metal",
                "oruto-gpu-gl",
                "oruto-output-spout",
                "oruto-webview-system",
                "oruto-media-mpv",
                "oruto-media-system",
                "oruto-terminal-pty"
        );
        try (var zip = new ZipFile(jar.toFile())) {
            for (String module : expectedModules) {
                String entry = "META-INF/native-image/org.glavo.oruto/" + module + "/reachability-metadata.json";
                assertNotNull(zip.getEntry(entry), "Missing AOT metadata in shadowJar: " + entry);
            }
        }
    }
}
