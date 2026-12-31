package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.RenderExecutor;
import org.glavo.oruto.core.host.SharedRenderPool;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.theme.ThemeAppearance;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies the real browser transport and the application lifecycle in one process.
@NotNullByDefault
@Timeout(60)
final class OrutoMultiSessionWebTest {
    /// Receives reassembled raster messages and acknowledges each displayed frame.
    @NotNullByDefault
    private static final class Browser implements WebSocket.Listener {
        /// Fragments of the current frame.
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        /// Delivered frame versions.
        private final BlockingQueue<Long> frames = new LinkedBlockingQueue<>();
        /// Authenticated connection.
        private final CompletableFuture<WebSocket> socket;

        /// Starts the upgrade without waiting for other browser connections.
        Browser(HttpClient client, WebPlatformHost server) {
            var base = Objects.requireNonNull(server.baseURI());
            socket = client.newWebSocketBuilder().header("Origin", "http://" + base.getRawAuthority())
                    .header("Cookie", "oruto_session=" + server.authToken())
                    .buildAsync(URI.create("ws://" + base.getRawAuthority() + "/ws"), this);
        }

        /// Acknowledges the server's surface and frame identifiers.
        @Override public @Nullable CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            var part = new byte[data.remaining()];
            data.get(part);
            bytes.writeBytes(part);
            if (last) {
                var packet = ByteBuffer.wrap(bytes.toByteArray());
                bytes.reset();
                assertEquals(1, packet.get());
                long surface = packet.getLong();
                long version = packet.getLong();
                ws.sendText("""
                        {"type":"frame_ack","surfaceId":%d,"frameId":%d}
                        """.formatted(surface, version), true).thenRun(() -> frames.add(version));
            }
            ws.request(1);
            return null;
        }

        /// Sends a press to the mounted root using its browser-local pointer namespace.
        void press(int id) {
            socket.join().sendText("""
                    {"type":"pointer","action":"DOWN","pointerId":%d,"button":1,"buttonsMask":1,"x":5,"y":5}
                    """.formatted(id), true).join();
        }

        /// Fails a stalled connection within a bounded interval.
        long frame() throws Exception {
            socket.get(10, TimeUnit.SECONDS);
            return Objects.requireNonNull(frames.poll(12, TimeUnit.SECONDS), "No raster frame");
        }
    }

    /// Verifies service discovery and the default isolated Web configuration before the loop starts.
    @Test void automaticProvider() {
        var marker = new IllegalStateException("Reached shared catalog creation");
        var config = AppLaunchConfig.builder("Auto", new Size(200, 120))
                .imageCodecConfigurer(registry -> { throw marker; }).build();
        assertSame(marker, assertThrows(IllegalStateException.class, () -> OrutoApp.runMultiSession(config,
                context -> TextWidget.of("Unused"))));
    }

    /// Four concurrent contexts render over two workers and shut down before the server loop returns.
    @Test void fourBrowsers() throws Exception {
        var contexts = new ConcurrentHashMap<Thread, AppContext>();
        var workers = ConcurrentHashMap.<Thread>newKeySet();
        var blocked = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var exits = new AtomicInteger();
        var failure = new CompletableFuture<Throwable>();
        try (var host = new WebPlatformHostProvider().create(Map.of("web.sessionMode", "per_tab_isolated",
                "web.mode", "raster")); var shared = new SharedAppAssets(null, ImageCodecRegistry.createDefault()); var pool = RenderExecutor.sharedPool(2);
             var client = HttpClient.newHttpClient(); var driver = Executors.newSingleThreadExecutor()) {
            host.setSessionFailureHandler((id, error) -> failure.complete(error));
            var config = AppLaunchConfig.builder("Clients", new Size(200, 120))
                    .renderExecutor(pool).sharedAssets(shared).onShutdown(() -> {
                        assertTrue(contexts.containsKey(Thread.currentThread()));
                        exits.incrementAndGet();
                    }).build();
            var done = driver.submit(() -> {
                var tabs = new ArrayList<Browser>();
                try {
                    for (int i = 0; i < 4; i++) tabs.add(new Browser(client, host));
                    long first = tabs.getFirst().frame();
                    long second = tabs.get(1).frame();
                    for (int i = 2; i < 4; i++) tabs.get(i).frame();
                    assertEquals(4, contexts.size());
                    assertEquals(4, new HashSet<>(contexts.values()).size());
                    assertEquals(4, host.activeSessionCount());
                    tabs.getFirst().socket.join().sendText("""
                            {"type":"appearance","colorScheme":"DARK"}
                            """, true).join();
                    assertTrue(tabs.getFirst().frame() > first);
                    int dark = 0;
                    for (var entry : contexts.entrySet()) {
                        var context = entry.getValue();
                        var theme = CompletableFuture.supplyAsync(() -> {
                            assertSame(entry.getKey(), Thread.currentThread());
                            assertTrue(Thread.currentThread().isVirtual());
                            assertSame(shared.fontManager(), context.assets().fontManager());
                            var session = context.primaryWindow().session();
                            assertSame(pool, session.renderExecutor());
                            session.runOnPresentBarrier(() -> {
                                assertTrue(SharedRenderPool.isWorkerThread());
                                workers.add(Thread.currentThread());
                            });
                            return context.theme().peek().appearance();
                        }, context.platformHost().eventLoop()::post).get(8, TimeUnit.SECONDS);
                        if (theme == ThemeAppearance.DARK) dark++;
                        else assertEquals(ThemeAppearance.LIGHT, theme);
                    }
                    assertEquals(1, dark);
                    assertTrue(workers.size() >= 1 && workers.size() <= 2);
                    tabs.getFirst().press(41);
                    assertTrue(blocked.await(8, TimeUnit.SECONDS));
                    tabs.get(1).press(42);
                    assertTrue(tabs.get(1).frame() > second);
                    assertEquals(1, resume.getCount());
                    return true;
                } finally {
                    resume.countDown();
                    // Keep all sockets connected until the server initiates shutdown.
                    host.eventLoop().requestExit();
                }
            });
            OrutoApp.runMultiSessionWithHost(host, config, context -> {
                contexts.put(Thread.currentThread(), context);
                return TextWidget.of("Independent browser").onPointer(EventPhase.AT_TARGET, input -> {
                    if (input.event().action() != PointerAction.DOWN) return;
                    if (input.event().pointerId() == 41) {
                        blocked.countDown();
                        try {
                            assertTrue(resume.await(20, TimeUnit.SECONDS));
                        } catch (InterruptedException error) {
                            throw new AssertionError(error);
                        }
                    } else {
                        context.themeMode().set(AppThemeMode.DARK);
                    }
                });
            });
            assertTrue(done.get());
            assertEquals(0, host.activeSessionCount());
            assertEquals(4, exits.get());
            assertFalse(failure.isDone(), () -> String.valueOf(failure.join()));
            for (var thread : contexts.keySet()) assertFalse(thread.isAlive());
        }
        for (var worker : workers) assertFalse(worker.isAlive());
    }
}
