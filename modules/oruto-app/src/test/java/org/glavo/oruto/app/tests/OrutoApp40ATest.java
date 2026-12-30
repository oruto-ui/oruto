package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.AppAssets;
import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppThemeMode;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.svg.SVGDocument;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.theme.ThemeAppearance;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and headless integration tests covering Slice 40A (`:oruto-app`).
@NotNullByDefault
class OrutoApp40ATest {
    /// Minimal 5-line app mounts cleanly, exposes AppContext.CURRENT, and presents a frame.
    @Test
    void minimalHeadlessLaunch() throws Exception {
        var captured = new AtomicReference<@Nullable AppContext>();
        var widgetRef = new AtomicReference<@Nullable TextWidget>();
        var shutdownRan = new AtomicBoolean();
        var config = AppLaunchConfig.builder("Minimal", new Size(320, 200))
                .platform("headless")
                .backend("cpu")
                .onShutdown(() -> shutdownRan.set(true))
                .build();

        OrutoApp.runHeadless(config, ctx -> {
            var label = TextWidget.of("Hello Oruto");
            widgetRef.set(label);
            return ColumnWidget.create().children(label, ActionButtonWidget.of("Go", () -> {}));
        }, ctx -> {
            captured.set(ctx);
            assertSame(ctx, widgetRef.get().environment().get(AppContext.CURRENT));
            assertTrue(ctx.primaryWindow().session().presentedCommitVersion() > 0);
            assertNull(ctx.primaryWindow().runtime().lastFailure());
            assertFalse(ctx.isInteractive());
            assertEquals("CPU", ctx.activeBackendLabel().get());
        });

        assertNotNull(captured.get());
        assertTrue(shutdownRan.get());
    }

    /// Application transactions drive mounted visual bindings and can interrupt them immediately.
    @Test
    void animationTransactions() throws Exception {
        var config = AppLaunchConfig.builder("Transactions", new Size(160, 80)).build();
        var opacity = Signal.of(1f);
        OrutoApp.runHeadless(config, ctx -> BoxWidget.create().style(s -> s.opacity(opacity::get)), ctx -> {
            var window = ctx.primaryWindow();
            ctx.withAnimation(SpringSpec.SNAPPY, () -> opacity.set(.4f));
            window.session().commit();
            assertTrue(window.runtime().lastScene().hasCompositionTracks());
            ctx.withoutAnimation(() -> opacity.set(.9f));
            window.session().commit();
            assertFalse(window.runtime().lastScene().hasCompositionTracks());
            assertNull(window.runtime().lastFailure());
        });
    }

    /// Switching theme mode updates theme() reactively and synchronizes primary window clear color.
    @Test
    void themeModeSynchronization() throws Exception {
        var config = AppLaunchConfig.builder("Themes", new Size(320, 200))
                .themeMode(AppThemeMode.LIGHT)
                .build();

        OrutoApp.runHeadless(config, ctx -> TextWidget.of("Theme test"), ctx -> {
            var session = ctx.primaryWindow().session();
            assertEquals(ThemeAppearance.LIGHT, ctx.theme().get().appearance());

            ctx.themeMode().set(AppThemeMode.DARK);
            session.commit();
            assertEquals(ThemeAppearance.DARK, ctx.theme().get().appearance());
            assertEquals(ctx.theme().peek().palette().canvas(), session.runtime().lastScene().backgroundColor());

            ctx.themeMode().set(AppThemeMode.HIGH_CONTRAST);
            session.commit();
            assertEquals(ThemeAppearance.HIGH_CONTRAST, ctx.theme().get().appearance());
            assertEquals(ctx.theme().peek().palette().canvas(), session.runtime().lastScene().backgroundColor());

            ctx.themeMode().set(AppThemeMode.LIGHT);
            session.commit();
            assertEquals(ThemeAppearance.LIGHT, ctx.theme().get().appearance());
            assertEquals(ctx.theme().peek().palette().canvas(), session.runtime().lastScene().backgroundColor());
            assertFalse(ctx.windows().baseEnvironment().get(Environment.HIGH_CONTRAST));
        });
    }

    /// Secondary singleton windows share reactive state and receive broadcast locale/direction updates.
    @Test
    void multiWindowSingletonAndLocaleBroadcast() throws Exception {
        var config = AppLaunchConfig.builder("MultiWindow", new Size(400, 300))
                .initialLocale(Locale.ENGLISH)
                .build();

        OrutoApp.runHeadless(config, ctx -> TextWidget.of("Primary"), ctx -> {
            var sharedText = Signal.of("Initial");
            var secondaryLabel = new AtomicReference<@Nullable TextWidget>();
            var desc = new WindowDescriptor("Tools", new Size(240, 180), true, true);

            var first = ctx.openOrFocusWindow("tools", desc, win -> {
                var text = TextWidget.bind(sharedText::get);
                secondaryLabel.set(text);
                return text;
            });
            var second = ctx.openOrFocusWindow("tools", desc, win -> TextWidget.of("Duplicate"));
            assertSame(first, second);
            assertEquals(2, ctx.windows().windowCount());

            first.session().commit();
            assertSame(ctx, secondaryLabel.get().environment().get(AppContext.CURRENT));

            sharedText.set("Updated from primary");
            first.session().commit();
            assertEquals("Updated from primary", sharedText.peek());
            assertTrue(first.session().presentedCommitVersion() > 0);

            ctx.setLocale(Locale.forLanguageTag("ar"));
            ctx.primaryWindow().session().commit();
            first.session().commit();

            assertEquals("ar", ctx.primaryWindow().session().runtime().root().environment()
                    .get(Environment.LOCALE).getLanguage());
            assertEquals(TextDirection.RTL, ctx.primaryWindow().session().runtime().root().environment()
                    .get(Environment.TEXT_DIRECTION));
            assertEquals("ar", secondaryLabel.get().environment().get(Environment.LOCALE).getLanguage());
            assertEquals(TextDirection.RTL, secondaryLabel.get().environment().get(Environment.TEXT_DIRECTION));
            assertEquals(WritingMode.HORIZONTAL_TB, secondaryLabel.get().environment().get(Environment.WRITING_MODE));

            ctx.setLocale(Locale.forLanguageTag("mn-Mong"));
            first.session().commit();
            assertEquals(WritingMode.VERTICAL_LR, secondaryLabel.get().environment().get(Environment.WRITING_MODE));
            assertEquals(TextDirection.LTR, secondaryLabel.get().environment().get(Environment.TEXT_DIRECTION));
        });
    }

    /// Loads encoded PNG images, SVG documents, and custom SFNT fonts, verifying cleanup on close.
    @Test
    void assetLifecycle() {
        var tracker = new ResourceLifecycleTracker();
        byte[] png = samplePNGBytes();
        byte[] fontBytes = minimalSFNTBytes();
        String svgXml = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"24\" height=\"24\">"
                + "<rect x=\"2\" y=\"2\" width=\"20\" height=\"20\" fill=\"#2266cc\"/></svg>";

        try (var assets = new AppAssets(tracker, null)) {
            var imageId = assets.loadImage(png);
            assertNotNull(assets.resolveImage(imageId));
            assertEquals(2, assets.resolveImage(imageId).width());

            var svg = SVGDocument.parse(svgXml);
            assertEquals(24f, svg.intrinsicSize().width());
            assertEquals(24f, svg.intrinsicSize().height());

            FontFace face = assets.registerFont(fontBytes);
            assertNotNull(face);
            assertNotNull(assets.renderResources());

            assets.releaseImage(imageId);
            assertNull(assets.resolveImage(imageId));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Verifies CLI argument parsing accepts standard flags and rejects invalid values cleanly.
    @Test
    void cliArgumentParsing(@TempDir Path dir) {
        Path preview = dir.resolve("out.png");
        var cfg = AppLaunchConfig.builder("CLI", new Size(640, 480))
                .parseArgs(new String[]{
                        "--platform=headless",
                        "--backend=cpu",
                        "--theme=dark",
                        "--locale=zh-CN",
                        "--web-port=9090",
                        "--web-mode=webgl2",
                        "--smoke",
                        "--preview=" + preview
                })
                .build();

        assertEquals("headless", cfg.platform());
        assertEquals("cpu", cfg.backend());
        assertEquals(AppThemeMode.DARK, cfg.themeMode());
        assertEquals(Locale.forLanguageTag("zh-CN"), cfg.initialLocale());
        assertFalse(cfg.followSystemLocale());
        assertEquals("9090", cfg.webOptions().get("web.port"));
        assertEquals("webgl2", cfg.webOptions().get("web.mode"));
        assertTrue(cfg.smoke());
        assertEquals(preview, cfg.previewOutput());

        assertThrows(IllegalArgumentException.class, () ->
                AppLaunchConfig.builder("Bad", new Size(100, 100)).parseArgs(new String[]{"--theme=sepia"}));
        assertThrows(IllegalArgumentException.class, () ->
                AppLaunchConfig.builder("Bad", new Size(100, 100)).parseArgs(new String[]{"--web-port=99999"}));
        assertThrows(IllegalArgumentException.class, () ->
                AppLaunchConfig.builder("Bad", new Size(100, 100)).parseArgs(new String[]{"--unknown-flag"}));
    }

    /// Exports a valid non-empty PNG preview during a headless run.
    @Test
    void previewPNGExport(@TempDir Path dir) throws Exception {
        Path png = dir.resolve("preview.png");
        var config = AppLaunchConfig.builder("Preview", new Size(240, 160))
                .previewOutput(png)
                .build();

        OrutoApp.runHeadless(config, ctx -> ColumnWidget.create()
                .children(TextWidget.of("Preview Frame"), ActionButtonWidget.of("OK", () -> {})), ctx -> {});

        assertTrue(Files.isRegularFile(png));
        byte[] bytes = Files.readAllBytes(png);
        assertTrue(bytes.length > 100);
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals((byte) 'P', bytes[1]);
        assertEquals((byte) 'N', bytes[2]);
        assertEquals((byte) 'G', bytes[3]);
    }

    /// Generates a valid 2x2 RGBA8 PNG payload without relying on `java.desktop`.
    private static byte[] samplePNGBytes() {
        byte[] rgba = new byte[]{
                (byte) 255, 0, 0, (byte) 255,   0, (byte) 255, 0, (byte) 255,
                0, 0, (byte) 255, (byte) 255,   (byte) 255, (byte) 255, 0, (byte) 255
        };
        try (var buffer = PixelBuffer.wrapBorrowed(MemorySegment.ofArray(rgba), 2, 2, 8,
                PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
            return ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG, buffer, EncodeOptions.defaults());
        }
    }

    /// Builds a tiny valid OpenType CFF font byte array for registration tests.
    private static byte[] minimalSFNTBytes() {
        var cmap = ByteBuffer.allocate(274).putInt(1).putInt(0x10000).putInt(12).putInt(262);
        cmap.put(18 + 'A', (byte) 1);
        var cff = ByteBuffer.allocate(128);
        cff.put(new byte[]{1, 0, 4, 1, 0, 1, 1, 1, 2, 65, 0, 1, 1, 1, 3, (byte) 160, 17, 0, 0, 0, 0});
        cff.putShort((short) 2).put((byte) 2);
        int offsets = cff.position();
        int start = offsets + 6;
        cff.position(start);
        cff.putShort(offsets, (short) 1).put((byte) 14);
        cff.putShort(offsets + 2, (short) (cff.position() - start + 1)).put((byte) 14);
        cff.putShort(offsets + 4, (short) (cff.position() - start + 1));

        var tables = new TreeMap<String, byte[]>();
        tables.put("CFF ", Arrays.copyOf(cff.array(), cff.position()));
        tables.put("cmap", cmap.array());
        tables.put("head", ByteBuffer.allocate(54).putShort(18, (short) 1000).putInt(40, 500 << 16 | 750).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(4, 800 << 16 | 0xff38).putShort(34, (short) 1).array());
        tables.put("hmtx", ByteBuffer.allocate(6).putInt(600 << 16).array());
        tables.put("maxp", ByteBuffer.allocate(6).putInt(0x5000).putShort((short) 2).array());

        var out = ByteBuffer.allocate(1024).putInt(0x4f54544f).putShort((short) 6).position(12);
        int offset = 108;
        for (var entry : tables.entrySet()) {
            out.putInt(TableTag.of(entry.getKey()).value()).putInt(0).putInt(offset).putInt(entry.getValue().length);
            out.put(offset, entry.getValue());
            offset += (entry.getValue().length + 3) & ~3;
        }
        return Arrays.copyOf(out.array(), offset);
    }
}
