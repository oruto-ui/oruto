package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises isolated clients without pumping the coordinator queue.
@NotNullByDefault
@Timeout(40)
final class WebMultiSessionIsolationTest {
    /// Press left open so disconnect also exercises capture cancellation.
    private static final String DOWN = """
            {"type":"pointer","action":"DOWN","pointerId":1,"button":1,"x":10,"y":10}
            """;

    /// Creates an isolated listener with deterministic clipboard fallback.
    private static WebServerConfig.Builder isolated() {
        return WebServerConfig.builder().sessionMode(WebSessionMode.PER_TAB_INDEPENDENT)
                .sessionThreading(WebSessionThreading.PER_SESSION_THREAD).clipboardReadTimeoutMillis(50);
    }

    /// Performs host operations from the session thread outside any input callback.
    private static <T> T call(PlatformHost host, Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, host.eventLoop()::post).orTimeout(8, TimeUnit.SECONDS).join();
    }

    /// Delivers a real software frame on demand.
    private static void paint(WindowSurface window) {
        var software = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
        try (var frame = Objects.requireNonNull(software.acquireFrame(16, 16))) {
            frame.pixels().fill((byte) 127);
            frame.present();
        }
    }

    /// A blocked UI writer cannot delay a sibling's input, paint or disconnect.
    @Test void blockedWriter() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var disposed = new AtomicInteger();
        var cancelled = new AtomicInteger();
        try (var server = new WebPlatformHost(isolated().build())) {
            var sessions = Objects.requireNonNull(server.queryCapability(MultiSessionHostCapability.class));
            sessions.setSessionHandler((host, window) -> {
                var thread = Thread.currentThread();
                assertTrue(thread.isVirtual());
                assertTrue(host.eventLoop().isPlatformThread());
                window.setEventListener(new SurfaceEventListener() {
                    /// The first client blocks until the second client has drawn.
                    @Override public void onPointerEvent(HostPointerEvent event) {
                        assertSame(thread, Thread.currentThread());
                        if (event.action() == HostPointerAction.CANCEL) {
                            cancelled.incrementAndGet();
                        } else if (((WebSessionHost) host).sessionId() == 1) {
                            entered.countDown();
                            try {
                                assertTrue(release.await(15, TimeUnit.SECONDS));
                            } catch (InterruptedException error) {
                                throw new AssertionError(error);
                            }
                        }
                    }

                    /// Input schedules work on the same browser's UI loop.
                    @Override public void onKeyEvent(HostKeyEvent event) { window.requestWakeup(); }

                    /// A scheduled wakeup must never run on the server thread.
                    @Override public void onPaintRequested() {
                        assertSame(thread, Thread.currentThread());
                        paint(window);
                    }
                });
                return () -> {
                    assertSame(thread, Thread.currentThread());
                    disposed.incrementAndGet();
                };
            });
            try (var first = new WebProbe(server)) {
                first.await("hello");
                first.send(DOWN);
                assertTrue(entered.await(8, TimeUnit.SECONDS));
                try (var second = new WebProbe(server)) {
                    second.send(DOWN);
                    second.send("""
                            {"type":"key","action":"DOWN","virtualKeyCode":65}
                            """);
                    assertEquals(1, second.tile()[0]);
                    assertEquals(1, release.getCount());
                } finally {
                    release.countDown();
                }
            }
            WebProbe.until(server, () -> sessions.activeSessionCount() == 0);
            assertEquals(2, disposed.get());
            assertEquals(2, cancelled.get());
        }
    }

    /// Each tab retains its own preferences, clipboard, hardware and file routing.
    @Test void capabilities() throws Exception {
        var hosts = new LinkedBlockingQueue<PlatformHost>();
        try (var server = new WebPlatformHost(isolated().useVirtualSessionThreads(false).build())) {
            server.setSessionHandler((host, window) -> {
                assertFalse(Thread.currentThread().isVirtual());
                window.setEventListener(new SurfaceEventListener() {
                    /// Provides an ordered marker after appearance messages.
                    @Override public void onPointerEvent(HostPointerEvent event) { window.setTitle("Processed"); }
                });
                hosts.add(host);
                return () -> {};
            });
            try (var first = new WebProbe(server)) {
                var a = Objects.requireNonNull(hosts.poll(8, TimeUnit.SECONDS));
                try (var second = new WebProbe(server)) {
                    var b = Objects.requireNonNull(hosts.poll(8, TimeUnit.SECONDS));
                    first.send("""
                            {"type":"appearance","colorScheme":"DARK"}
                            """);
                    first.send(DOWN);
                    first.await("window_title");
                    second.send("""
                            {"type":"appearance","colorScheme":"LIGHT"}
                            """);
                    second.send(DOWN);
                    second.await("window_title");
                    assertEquals(ColorScheme.DARK, call(a, () -> ((SystemAppearanceCapability) a).currentAppearance())
                            .colorScheme());
                    assertEquals(ColorScheme.LIGHT, call(b, () -> ((SystemAppearanceCapability) b).currentAppearance())
                            .colorScheme());
                    assertNotSame(a.queryCapability(ControllerCapability.class), b.queryCapability(ControllerCapability.class));
                    assertNotSame(a.queryCapability(FileDialogCapability.class), b.queryCapability(FileDialogCapability.class));
                    var alpha = write(a, "alpha");
                    var beta = write(b, "beta");
                    assertEquals("alpha", alpha.get(4, TimeUnit.SECONDS).getText());
                    assertEquals("beta", beta.get(4, TimeUnit.SECONDS).getText());
                    assertTrue(call(a, () -> ((DesktopLaunchCapability) a).openURI(URI.create("https://example.org/a")).join()));
                    assertTrue(first.await("open_uri").contains("example.org/a"));
                    assertTrue(call(b, () -> ((DesktopLaunchCapability) b).openURI(URI.create("https://example.org/b")).join()));
                    assertTrue(second.await("open_uri").contains("example.org/b"));
                }
            }
        }
    }

    /// Reads back the host's last local write when the browser supplies no clipboard reply.
    private static CompletableFuture<DataTransfer> write(PlatformHost host, String value) {
        return call(host, () -> {
            var clipboard = Objects.requireNonNull(host.queryCapability(ClipboardCapability.class));
            clipboard.write(DataTransfer.builder().putText(value).build());
            return clipboard.readAsync();
        });
    }

    /// A failed callback retires one scope and socket while the other tab keeps drawing.
    @Test void failedClient() throws Exception {
        var failure = new CompletableFuture<Throwable>();
        var closed = new AtomicInteger();
        try (var server = new WebPlatformHost(isolated().build())) {
            server.setSessionFailureHandler((id, cause) -> failure.complete(cause));
            server.setSessionHandler((host, window) -> {
                window.setEventListener(new SurfaceEventListener() {
                    /// Fails only the first client on a press.
                    @Override public void onPointerEvent(HostPointerEvent event) {
                        if (event.action() != HostPointerAction.DOWN) return;
                        if (((WebSessionHost) host).sessionId() == 1) throw new IllegalStateException("Failed click");
                        paint(window);
                    }
                });
                return closed::incrementAndGet;
            });
            try (var first = new WebProbe(server)) {
                first.await("hello");
                try (var second = new WebProbe(server)) {
                    second.await("hello");
                    first.send(DOWN);
                    assertEquals(1011, first.closeStatus());
                    assertEquals("Failed click", failure.get(8, TimeUnit.SECONDS).getMessage());
                    WebProbe.until(server, () -> server.activeSessionCount() == 1);
                    assertEquals(1, closed.get());
                    second.send(DOWN);
                    assertEquals(1, second.tile()[0]);
                }
            }
        }
        assertEquals(2, closed.get());
    }

    /// Failed startup frees capacity before the next connection.
    @Test void failedStartup() {
        var attempts = new AtomicInteger();
        var failures = new AtomicInteger();
        try (var server = new WebPlatformHost(isolated().maxConcurrentSessions(1).build())) {
            server.setSessionFailureHandler((id, cause) -> failures.incrementAndGet());
            server.setSessionHandler((host, window) -> {
                if (attempts.incrementAndGet() == 1) throw new IllegalStateException("Failed startup");
                window.setTitle("Mounted");
                return () -> {};
            });
            try (var failed = new WebProbe(server)) {
                assertEquals(1011, failed.closeStatus());
            }
            WebProbe.until(server, () -> server.activeSessionCount() == 0);
            assertEquals(1, failures.get());
            try (var next = new WebProbe(server)) {
                assertTrue(next.await("window_title").contains("Mounted"));
            }
        }
        assertEquals(2, attempts.get());
    }

    /// The third socket receives Try Again Later until a previous scope finishes.
    @Test void admissionLimit() {
        assertThrows(IllegalArgumentException.class, () -> isolated().maxConcurrentSessions(0).build());
        var provider = new WebPlatformHostProvider();
        try (var server = provider.create(Map.of("web.sessionMode", "per_tab_isolated", "web.maxConcurrentSessions", "2"))) {
            server.setSessionHandler((host, window) -> () -> {});
            try (var first = new WebProbe(server); var second = new WebProbe(server)) {
                first.await("hello");
                second.await("hello");
                try (var third = new WebProbe(server)) {
                    assertEquals(1013, third.closeStatus());
                    assertEquals(2, server.activeSessionCount());
                }
                first.abort();
                WebProbe.until(server, () -> server.activeSessionCount() == 1);
                try (var retry = new WebProbe(server)) {
                    retry.await("hello");
                    assertEquals(2, server.activeSessionCount());
                }
            }
        }
    }
}
