package org.glavo.oruto.example.chat.tests;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.example.chat.ChatAppMain;
import org.glavo.oruto.example.chat.ChatAssets;
import org.glavo.oruto.example.chat.ChatMessages;
import org.glavo.oruto.example.chat.ChatModels;
import org.glavo.oruto.example.chat.ChatStore;
import org.glavo.oruto.example.chat.ScreenshotCompositor;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Unit, localization, shadow-JAR, and headless integration tests for Oruto Chat.
@NotNullByDefault
class ChatExampleTest {
    /// Exercises conversation filtering, unread tracking, sending, reply/recall, and group announcement updates.
    @Test
    void storeOperations() {
        var tracker = new ResourceLifecycleTracker();
        try (var registry = new ExampleImageRegistry(tracker)) {
            var assets = ChatAssets.create(registry);
            var store = new ChatStore(assets);
            assertEquals(3, store.totalUnreadCount().get());

            store.navFilter().set(ChatModels.NavFilter.GROUPS);
            assertEquals(3, store.filteredConversations().get().size());
            store.navFilter().set(ChatModels.NavFilter.DIRECT);
            assertEquals(3, store.filteredConversations().get().size());
            store.navFilter().set(ChatModels.NavFilter.ALL);

            store.selectConversation("maya");
            assertEquals(1, store.totalUnreadCount().get());

            var scheduled = new AtomicReference<ChatStore.ReplyPlan>();
            assertTrue(store.sendMessage("Hello Maya!", scheduled::set));
            assertNotNull(scheduled.get());
            assertEquals("maya", scheduled.get().conversationId());

            var last = store.activeConversation().get().messages().getLast();
            store.setReplyTarget(last);
            store.addAttachment(assets.frameGraph(), "shot.png");
            assertTrue(store.sendMessage("With image", ignored -> {}));
            assertEquals(ChatModels.MessageKind.IMAGE, store.activeConversation().get().messages().getLast().kind());
            assertNotNull(store.activeConversation().get().messages().getLast().replyTo());

            long outgoingId = store.activeConversation().get().messages().getLast().id();
            store.recallMessage(outgoingId);
            assertEquals(ChatModels.MessageKind.SYSTEM, store.activeConversation().get().messages().getLast().kind());

            store.sendSticker(assets.stickers().getFirst(), ignored -> {});
            assertEquals(ChatModels.MessageKind.STICKER, store.activeConversation().get().messages().getLast().kind());

            store.selectConversation("core-eng");
            store.togglePin("core-eng");
            assertFalse(store.activeConversation().get().pinned());
            store.toggleMute("core-eng");
            assertTrue(store.activeConversation().get().muted());
            store.markUnread("core-eng");
            assertEquals(1, store.activeConversation().get().unreadCount());

            store.updateAnnouncement("New release announcement");
            assertEquals("New release announcement", store.activeConversation().get().announcement().text());
            assertEquals(ChatModels.MessageKind.SYSTEM, store.activeConversation().get().messages().getLast().kind());
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Ensures live locale switching translates seeded text while keeping user messages and custom notices intact.
    @Test
    void storeLocaleSwitchingPreservesUserState() {
        var tracker = new ResourceLifecycleTracker();
        try (var registry = new ExampleImageRegistry(tracker)) {
            var assets = ChatAssets.create(registry);
            var store = new ChatStore(assets, ChatMessages.forLocale(Locale.ENGLISH));
            store.sendMessage("Keep me across locales", ignored -> {});
            store.updateAnnouncement("Custom team notice");
            store.selectConversation("design-studio");
            String englishTitle = store.activeConversation().get().title();

            for (String tag : List.of("zh-CN", "ja", "ar", "mn-Mong", "en")) {
                var bundle = ChatMessages.forLocale(Locale.forLanguageTag(tag));
                store.applyLocale(bundle);
                assertEquals(bundle.convDesignTitle(), store.activeConversation().get().title());
                assertEquals(bundle.annDesign(), store.activeConversation().get().announcement().text());
            }
            assertEquals(englishTitle, store.activeConversation().get().title());
            store.selectConversation("core-eng");
            assertEquals("Custom team notice", store.activeConversation().get().announcement().text());
            assertTrue(store.activeConversation().get().messages().stream()
                    .anyMatch(msg -> msg.text().equals("Keep me across locales")));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Verifies crop dimensions, mosaic block averaging, vector annotations, and PNG round-trip for RGBA8 and BGRA8.
    @Test
    void screenshotCompositor() {
        var tracker = new ResourceLifecycleTracker();
        try (var registry = new ExampleImageRegistry(tracker)) {
            int w = 80;
            int h = 60;
            for (boolean bgra : new boolean[]{false, true}) {
                byte[] src = new byte[w * h * 4];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int off = (y * w + x) * 4;
                        boolean hi = ((x / 2 + y / 2) & 1) == 0;
                        int v = hi ? 240 : 40;
                        src[off] = (byte) v;
                        src[off + 1] = (byte) v;
                        src[off + 2] = (byte) v;
                        src[off + 3] = (byte) 255;
                    }
                }
                var annotations = List.<ScreenshotCompositor.Annotation>of(
                        new ScreenshotCompositor.MosaicAnnotation(List.of(new Point(20f, 20f)), 12f, 8),
                        new ScreenshotCompositor.RectAnnotation(new Rect(30f, 20f, 30f, 24f), 0xffff3b30, 3f),
                        new ScreenshotCompositor.EllipseAnnotation(new Rect(34f, 24f, 20f, 16f), 0xff34c759, 2f),
                        new ScreenshotCompositor.ArrowAnnotation(new Point(12f, 48f), new Point(56f, 46f), 0xff1e88ff, 3f),
                        new ScreenshotCompositor.BrushAnnotation(
                                List.of(new Point(15f, 15f), new Point(25f, 16f)), 0xffffcc00, 2f));
                var result = ScreenshotCompositor.cropAndComposite(
                        src, w, h, w * 4, bgra, 1f, 1f, new Rect(10f, 10f, 60f, 44f), annotations);
                assertEquals(60, result.width());
                assertEquals(44, result.height());
                int mosaicRgb = ScreenshotCompositor.sampleColor(
                        result.pixels(), result.width(), result.height(), result.strideBytes(), bgra, 8, 8);
                int r = (mosaicRgb >>> 16) & 255;
                assertTrue(r > 80 && r < 200, "Expected averaged mosaic channel, got " + r);
                int rectRgb = ScreenshotCompositor.sampleColor(
                        result.pixels(), result.width(), result.height(), result.strideBytes(), bgra, 35, 10);
                assertTrue(((rectRgb >>> 16) & 255) > 200);
                assertTrue((rectRgb & 255) < 100);

                var registered = registry.registerPixels(result.width(), result.height(), result.strideBytes(),
                        bgra ? ScenePixelFormat.BGRA8_UNORM : ScenePixelFormat.RGBA8_UNORM,
                        SceneAlphaMode.STRAIGHT, result.pixels());
                var decoded = registry.registerEncodedImage(registered.pngBytes());
                assertEquals(60, decoded.width());
                assertEquals(44, decoded.height());
            }
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Launches the full Chat app headlessly, exercises conversation switches and popovers, and verifies PNG export.
    @Test
    void headlessLaunchSmokeAndPreview(@TempDir Path dir) throws Exception {
        ChatAppMain.main(new String[]{"--platform=headless", "--backend=cpu", "--smoke"});
        Path preview = dir.resolve("chat.png");
        ChatAppMain.main(new String[]{
                "--platform=headless", "--backend=cpu", "--theme=dark", "--preview=" + preview
        });
        assertTrue(Files.isRegularFile(preview));
        assertTrue(Files.size(preview) > 2_000, "Expected detailed rendered PNG preview");
    }

    /// Launches the executable shadow JAR under different display locales and verifies full LTR/RTL/vertical-LR switches.
    @Test
    void shadowJarLocaleAutoDetectAndSmoke(@TempDir Path dir) throws Exception {
        String jarPath = System.getProperty("oruto.exampleJar");
        assertNotNull(jarPath, "Missing -Doruto.exampleJar system property");
        assertTrue(Files.isRegularFile(Path.of(jarPath)), "Missing shadow JAR: " + jarPath);
        verifyJarLocale(dir, jarPath, "zh", "CN", "zh-CN");
        verifyJarLocale(dir, jarPath, "ar", "EG", "ar");
        verifyJarLocale(dir, jarPath, "mn", "CN", "mn-Mong");
        verifyJarLocale(dir, jarPath, "de", "DE", "en");
    }

    /// Spawns the packaged shadow JAR with a deterministic JVM display locale.
    private static void verifyJarLocale(Path dir, String jarPath, String language, String region, String expected)
            throws Exception {
        var log = dir.resolve(language + ".log");
        var process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.language.display=" + language,
                "-Duser.country.display=" + region,
                "--illegal-native-access=deny",
                "-jar", jarPath,
                "--platform=headless", "--backend=cpu", "--smoke")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Shadow JAR timed out for " + language);
            String output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.contains("Automatic language " + expected), output);
            assertEquals(List.of(
                    "en LTR HORIZONTAL_TB",
                    "zh-CN LTR HORIZONTAL_TB",
                    "ja LTR HORIZONTAL_TB",
                    "ar RTL HORIZONTAL_TB",
                    "mn-Mong LTR VERTICAL_LR",
                    "en LTR HORIZONTAL_TB"),
                    output.lines()
                            .filter(line -> line.startsWith("Verified language "))
                            .map(line -> line.substring("Verified language ".length()))
                            .toList(),
                    output);
        } finally {
            process.destroyForcibly();
        }
    }
}
