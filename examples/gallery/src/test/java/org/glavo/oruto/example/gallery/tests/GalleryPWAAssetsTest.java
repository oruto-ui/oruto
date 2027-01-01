package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies generated gallery PWA icons, manifest metadata, and offline service worker fixtures.
@NotNullByDefault
final class GalleryPWAAssetsTest {
    /// Extracts the 12-character hex revision assigned to `CACHE_NAME`.
    private static final Pattern CACHE_REVISION = Pattern.compile("CACHE_PREFIX\\s*\\+\\s*\"([0-9a-f]{12})\"");

    /// All expected PNG icons exist with exact pixel dimensions and appropriate corner opacity.
    @Test void generatedPWAIconsHaveExpectedDimensionsAndSafeZoneBackground() throws IOException {
        Path iconsDir = Path.of(System.getProperty("oruto.galleryIconsDir"));
        assertTrue(Files.isRegularFile(iconsDir.resolve("oruto-icon.rgba")));
        assertTrue(Files.isRegularFile(iconsDir.resolve("favicon.ico")));

        var codecs = ImageCodecRegistry.createDefault();
        for (int size : List.of(180, 192, 512)) {
            Path pngPath = iconsDir.resolve("icon-" + size + ".png");
            assertTrue(Files.isRegularFile(pngPath), "Missing " + pngPath);
            try (var buffer = codecs.decode(MemorySegment.ofArray(Files.readAllBytes(pngPath)))) {
                assertEquals(size, buffer.width(), pngPath.toString());
                assertEquals(size, buffer.height(), pngPath.toString());
                int[] corner = pixelRGBA(buffer, 0, 0);
                assertEquals(0, corner[3], "Expected transparent corner in " + pngPath);
            }
        }

        Path maskablePath = iconsDir.resolve("icon-maskable-512.png");
        assertTrue(Files.isRegularFile(maskablePath), "Missing " + maskablePath);
        try (var buffer = codecs.decode(MemorySegment.ofArray(Files.readAllBytes(maskablePath)))) {
            assertEquals(512, buffer.width());
            assertEquals(512, buffer.height());
            for (int[] point : new int[][]{{0, 0}, {511, 0}, {0, 511}, {511, 511}}) {
                assertArrayEquals(new int[]{0x14, 0x20, 0x45, 0xFF}, pixelRGBA(buffer, point[0], point[1]),
                        "Expected opaque #142045 corner at " + point[0] + "," + point[1]);
            }
            boolean hasArtwork = false;
            for (int y = 82; y < 430 && !hasArtwork; y += 4) {
                for (int x = 82; x < 430; x += 4) {
                    int[] px = pixelRGBA(buffer, x, y);
                    if (px[0] != 0x14 || px[1] != 0x20 || px[2] != 0x45) {
                        hasArtwork = true;
                        break;
                    }
                }
            }
            assertTrue(hasArtwork, "Expected rendered logomark inside maskable safe zone");
        }
    }

    /// Reads one pixel as straight 8-bit `[r, g, b, a]` from a decoded PNG buffer.
    private static int[] pixelRGBA(PixelBuffer buffer, int x, int y) {
        long offset = buffer.rowOffset(y) + (long) x * buffer.pixelFormat().bytesPerPixel();
        var seg = buffer.segment();
        int r = seg.get(ValueLayout.JAVA_BYTE, offset) & 0xFF;
        int g = seg.get(ValueLayout.JAVA_BYTE, offset + 1) & 0xFF;
        int b = seg.get(ValueLayout.JAVA_BYTE, offset + 2) & 0xFF;
        int a = buffer.pixelFormat() == PixelFormat.RGBA8_UNORM
                ? seg.get(ValueLayout.JAVA_BYTE, offset + 3) & 0xFF
                : 0xFF;
        return new int[]{r, g, b, a};
    }

    /// `GenerateWasmPwaTask` emits deterministic manifests, revisioned caches, and font-policy-scoped precache lists.
    @Test void generatedPWAManifestAndServiceWorkerMatchFontPolicy() throws IOException {
        Path systemDir = Path.of(System.getProperty("oruto.pwaFixtureDir"));
        Path bundledDir = Path.of(System.getProperty("oruto.pwaFixtureBundledDir"));

        String systemManifest = Files.readString(systemDir.resolve("manifest.webmanifest"), StandardCharsets.UTF_8);
        assertTrue(systemManifest.contains("\"id\": \"./\""));
        assertTrue(systemManifest.contains("\"name\": \"Oruto Gallery\""));
        assertTrue(systemManifest.contains("\"short_name\": \"Oruto\""));
        assertTrue(systemManifest.contains("\"display\": \"standalone\""));
        assertTrue(systemManifest.contains("\"icon-192.png\""));
        assertTrue(systemManifest.contains("\"icon-512.png\""));
        assertTrue(systemManifest.contains("\"icon-maskable-512.png\""));
        assertTrue(systemManifest.contains("\"purpose\": \"maskable\""));
        assertTrue(systemManifest.contains("\"oruto-logomark.svg\""));
        assertFalse(systemManifest.contains("\r"));

        String systemSw = Files.readString(systemDir.resolve("sw.js"), StandardCharsets.UTF_8);
        String bundledSw = Files.readString(bundledDir.resolve("sw.js"), StandardCharsets.UTF_8);
        assertFalse(systemSw.contains("\r"));
        assertFalse(bundledSw.contains("\r"));

        String systemRevision = extractRevision(systemSw);
        String bundledRevision = extractRevision(bundledSw);
        assertNotEquals(systemRevision, bundledRevision, "Content revision must change when bundled fonts are added");

        String systemPrecache = extractPrecache(systemSw);
        String bundledPrecache = extractPrecache(bundledSw);
        assertTrue(systemPrecache.contains("\"./\""));
        assertTrue(systemPrecache.contains("\"./index.html\""));
        assertTrue(systemPrecache.contains("\"./manifest.webmanifest\""));
        assertTrue(systemPrecache.contains("\"./icon-180.png\""));
        assertTrue(systemPrecache.contains("\"./icon-192.png\""));
        assertTrue(systemPrecache.contains("\"./icon-512.png\""));
        assertTrue(systemPrecache.contains("\"./icon-maskable-512.png\""));
        assertTrue(systemPrecache.contains("\"./oruto-shaders.json\""));
        assertFalse(systemPrecache.contains("\"./sw.js\""));
        assertFalse(systemPrecache.contains(".ttf\""));
        assertTrue(systemSw.contains("SKIP_WAITING"));

        assertTrue(bundledPrecache.contains("\"./fonts/NotoSansMongolian-Regular.ttf\""));
        assertTrue(bundledPrecache.contains("\"./fonts/NotoSansMongolian-OFL.txt\""));
        assertTrue(bundledPrecache.contains("\"./fonts/GallerySansCJK-Regular.ttf\""));
    }

    /// Extracts the `PRECACHE = [...]` block from generated `sw.js`.
    private static String extractPrecache(String sw) {
        int start = sw.indexOf("const PRECACHE = [");
        int end = sw.indexOf("];", start);
        assertTrue(start >= 0 && end > start, "Missing PRECACHE array in sw.js");
        return sw.substring(start, end + 1);
    }

    /// Extracts the 12-hex revision from generated `sw.js`.
    private static String extractRevision(String sw) {
        var matcher = CACHE_REVISION.matcher(sw);
        assertTrue(matcher.find(), "Missing 12-char SHA-256 revision in sw.js");
        return matcher.group(1);
    }

    /// The gallery HTML shell supports responsive mobile PWAs and captures early lifecycle events.
    @Test void galleryIndexHTMLDeclaresPWAMetadataAndBootstrap() throws IOException {
        String html = Files.readString(Path.of("src/wasm/web/index.html"), StandardCharsets.UTF_8);
        assertTrue(html.contains("viewport-fit=cover"));
        assertTrue(html.contains("rel=\"manifest\" href=\"manifest.webmanifest\""));
        assertTrue(html.contains("rel=\"apple-touch-icon\" href=\"icon-180.png\""));
        assertTrue(html.contains("name=\"theme-color\" content=\"#f3f5fa\" media=\"(prefers-color-scheme: light)\""));
        assertTrue(html.contains("name=\"theme-color\" content=\"#171a22\" media=\"(prefers-color-scheme: dark)\""));
        assertFalse(html.contains("min-width: 980px"));
        assertFalse(html.contains("min-height: 600px"));
        assertTrue(html.contains("window.__orutoPwa"));
    }
}
