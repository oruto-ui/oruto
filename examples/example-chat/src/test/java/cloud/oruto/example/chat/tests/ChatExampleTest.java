package cloud.oruto.example.chat.tests;

import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.example.chat.ChatAppMain;
import cloud.oruto.example.chat.ChatAssets;
import cloud.oruto.example.chat.ChatModels;
import cloud.oruto.example.chat.ChatStore;
import cloud.oruto.example.chat.ScreenshotCompositor;
import cloud.oruto.example.common.ExampleImageRegistry;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Unit and headless integration tests covering `ChatStore`, `ScreenshotCompositor`, and full UI commits.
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
                        // Checkerboard inside top-left region so mosaic averaging changes pixel values.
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
                // Mosaic cell inside (10,10) local coordinates should average dark/light squares cleanly.
                int mosaicRgb = ScreenshotCompositor.sampleColor(
                        result.pixels(), result.width(), result.height(), result.strideBytes(), bgra, 8, 8);
                int r = (mosaicRgb >>> 16) & 255;
                assertTrue(r > 80 && r < 200, "Expected averaged mosaic channel, got " + r);
                // Top border of red rectangle at local (35, 10) should be dominated by red.
                int rectRgb = ScreenshotCompositor.sampleColor(
                        result.pixels(), result.width(), result.height(), result.strideBytes(), bgra, 35, 10);
                assertTrue(((rectRgb >>> 16) & 255) > 200);
                assertTrue((rectRgb & 255) < 100);

                var registered = registry.registerPixels(result.width(), result.height(), result.strideBytes(),
                        bgra ? CpuPixelFormat.BGRA8_UNORM : CpuPixelFormat.RGBA8_UNORM,
                        CpuAlphaMode.STRAIGHT, result.pixels());
                var decoded = registry.registerEncodedImage(registered.pngBytes());
                assertEquals(60, decoded.width());
                assertEquals(44, decoded.height());
            }
            assertNotNull(new Size(60, 44));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Launches the full Chat app headlessly, exercises smoke flows, and verifies non-empty PNG export.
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
}
