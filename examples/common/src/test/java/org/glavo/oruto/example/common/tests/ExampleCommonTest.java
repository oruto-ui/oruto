package org.glavo.oruto.example.common.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.common.ExampleAppHost;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.example.common.ExampleLaunchOptions;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies argument parsing, PNG round-trip pinning, and headless execution in `examples/common`.
@NotNullByDefault
class ExampleCommonTest {
    /// Parses standard CLI options including theme, locale, web overrides, and smoke flag.
    @Test
    void parsesLaunchOptions() {
        var defaults = ExampleLaunchOptions.parse(new String[]{});
        assertNull(defaults.locale());
        var options = ExampleLaunchOptions.parse(new String[]{
                "--platform=headless", "--backend=cpu", "--theme=dark", "--locale=ar", "--smoke",
                "--web-host=0.0.0.0", "--web-port=9090", "--web-no-auth"
        });
        assertEquals("headless", options.platform());
        assertEquals("cpu", options.backend());
        assertEquals("dark", options.theme());
        assertEquals("ar", options.locale());
        assertTrue(options.smoke());
        assertEquals("0.0.0.0", options.webOptions().get("web.host"));
        assertEquals("9090", options.webOptions().get("web.port"));
        assertEquals("false", options.webOptions().get("web.requireAuth"));
        assertThrows(IllegalArgumentException.class, () -> ExampleLaunchOptions.parse(new String[]{"--theme=sepia"}));
    }

    /// Verifies locale matching, RTL detection, and Mongolian vertical writing mode mapping.
    @Test
    void localeResolutionAndModes() {
        assertEquals(Locale.ENGLISH, ExampleLocales.resolveTag("en"));
        assertEquals(Locale.SIMPLIFIED_CHINESE, ExampleLocales.resolveTag("zh-CN"));
        assertEquals(Locale.JAPANESE, ExampleLocales.resolveTag("ja"));
        assertEquals("ar", ExampleLocales.resolveTag("ar").toLanguageTag());
        assertEquals("ar", ExampleLocales.resolveTag("ar-EG").toLanguageTag());
        assertEquals("mn-Mong", ExampleLocales.resolveTag("mn-Mong").toLanguageTag());
        assertEquals("mn-Mong", ExampleLocales.resolveTag("mn-CN").toLanguageTag());
        assertEquals(Locale.ENGLISH, ExampleLocales.resolveTag("de-DE"));

        assertEquals(TextDirection.RTL, ExampleLocales.textDirectionFor(Locale.forLanguageTag("ar")));
        assertEquals(WritingMode.HORIZONTAL_TB, ExampleLocales.writingModeFor(Locale.forLanguageTag("ar")));
        assertEquals(TextDirection.LTR, ExampleLocales.textDirectionFor(Locale.forLanguageTag("mn-Mong")));
        assertEquals(WritingMode.VERTICAL_LR, ExampleLocales.writingModeFor(Locale.forLanguageTag("mn-Mong")));
        assertTrue(ExampleLocales.isVertical(Locale.forLanguageTag("mn-Mong")));
        assertFalse(ExampleLocales.isVertical(Locale.ENGLISH));
    }

    /// Registers raw pixels, round-trips PNG decoding, and releases tracked resources cleanly.
    @Test
    void imageRegistryRoundTrip() {
        var tracker = new ResourceLifecycleTracker();
        try (var registry = new ExampleImageRegistry(tracker)) {
            byte[] rgba = new byte[4 * 4 * 4];
            for (int i = 0; i < rgba.length; i += 4) {
                rgba[i] = 24;
                rgba[i + 1] = (byte) 128;
                rgba[i + 2] = (byte) 240;
                rgba[i + 3] = (byte) 255;
            }
            var first = registry.registerPixels(4, 4, 16,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, rgba);
            assertNotNull(registry.resolve(first.id()));
            assertTrue(first.pngBytes().length > 0);
            var second = registry.registerEncodedImage(first.pngBytes());
            assertEquals(4, second.width());
            assertEquals(4, second.height());
            registry.release(first.id());
            assertNull(registry.resolve(first.id()));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Launches a headless example window and exports a non-empty PNG preview.
    @Test
    void headlessSmokeAndPreview(@TempDir Path dir) throws Exception {
        Path preview = dir.resolve("sample.png");
        var options = ExampleLaunchOptions.parse(new String[]{
                "--platform=headless", "--backend=cpu", "--theme=light", "--preview=" + preview
        });
        ExampleAppHost.run(options, new WindowDescriptor("Sample", new Size(320, 200), true, true),
                ctx -> new ExampleAppHost.MountedApp(
                        BoxWidget.create().child(TextWidget.of("Hello Oruto Example")),
                        () -> {}, null));
        assertTrue(Files.isRegularFile(preview));
        assertTrue(Files.size(preview) > 100);
    }
}
