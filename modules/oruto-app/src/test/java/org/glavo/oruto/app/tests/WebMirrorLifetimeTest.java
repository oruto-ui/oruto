package org.glavo.oruto.app.tests;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppLifecycleState;
import org.glavo.oruto.app.DesktopLifetime;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.app.SingleViewLifetime;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebMirrorEndpoint;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.WebSessionMode;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies standalone WebSessionMode.MIRROR_SINGLE_WINDOW and native WebMirrorEndpoint lifetime invariants.
@NotNullByDefault
final class WebMirrorLifetimeTest {
    /// Standalone MIRROR_SINGLE_WINDOW resolves to SingleViewLifetime, survives zero viewers,
    /// and transitions lifecycleState between BACKGROUND and ACTIVE from viewer presence.
    @Test
    void standaloneMirrorSingleViewSurvivesZeroViewersAndTracksVisibility() throws Exception {
        var serverConfig = WebServerConfig.builder()
                .sessionMode(WebSessionMode.MIRROR_SINGLE_WINDOW)
                .build();
        try (var webHost = new WebPlatformHost(serverConfig)) {
            var launchConfig = AppLaunchConfig.builder("Web Mirror", new Size(640, 480))
                    .closePolicy(WindowClosePolicy.EXIT_WHEN_LAST_CLOSED)
                    .build();
            var failure = new AtomicReference<@Nullable Throwable>();
            var started = new CountDownLatch(1);
            var lifetimeRef = new AtomicReference<@Nullable SingleViewLifetime>();
            var stateSnapshot = new AtomicReference<@Nullable AppLifecycleState>();

            Thread driver = Thread.ofVirtual().start(() -> {
                try {
                    assertTrue(started.await(5, TimeUnit.SECONDS));
                    var single = assertNotNullOrThrow(lifetimeRef.get());
                    // Wait briefly to confirm zero-viewer startup stays BACKGROUND and does not exit.
                    assertEquals(AppLifecycleState.BACKGROUND, stateSnapshot.get());
                    assertEquals(0, webHost.connectedClientCount());

                    var wsURI = URI.create("ws://127.0.0.1:" + webHost.port() + "/ws?token=" + webHost.authToken());
                    var client = HttpClient.newHttpClient();
                    WebSocket socket = client.newWebSocketBuilder()
                            .header("Origin", "http://127.0.0.1:" + webHost.port())
                            .buildAsync(wsURI, new WebSocket.Listener() {
                                @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                                    ws.request(1);
                                    return CompletableFuture.completedFuture(null);
                                }
                            }).join();
                    try {
                        awaitCondition(() -> stateSnapshot.get() == AppLifecycleState.ACTIVE);
                        assertEquals(AppLifecycleState.ACTIVE, stateSnapshot.get());

                        socket.sendText("{\"type\":\"visibility\",\"visible\":false}", true).join();
                        awaitCondition(() -> stateSnapshot.get() == AppLifecycleState.BACKGROUND);
                        assertEquals(AppLifecycleState.BACKGROUND, stateSnapshot.get());

                        socket.sendText("{\"type\":\"visibility\",\"visible\":true}", true).join();
                        awaitCondition(() -> stateSnapshot.get() == AppLifecycleState.ACTIVE);
                        assertEquals(AppLifecycleState.ACTIVE, stateSnapshot.get());
                    } finally {
                        socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").join();
                    }

                    awaitCondition(() -> stateSnapshot.get() == AppLifecycleState.BACKGROUND);
                    assertEquals(AppLifecycleState.BACKGROUND, stateSnapshot.get());
                    webHost.eventLoop().post(single::requestFinish);
                } catch (Throwable ex) {
                    failure.set(ex);
                    webHost.eventLoop().requestExit();
                }
            });

            OrutoApp.runLifetimeWithHost(webHost, launchConfig, lifetime -> {
                var single = assertInstanceOf(SingleViewLifetime.class, lifetime);
                single.scope().effect(() -> stateSnapshot.set(single.lifecycleState().get()));
                single.setRoot(_ -> BoxWidget.create().testTag("web-root"));
                lifetimeRef.set(single);
                started.countDown();
            });

            driver.join(5_000);
            if (failure.get() != null) {
                fail("Driver thread failed", failure.get());
            }
            assertNotNull(lifetimeRef.get());
        }
    }

    /// Attaching and disconnecting a WebMirrorEndpoint sidecar never transitions a native DesktopLifetime
    /// to BACKGROUND or STOPPING and never emits AppActivationEvent.Background().
    @Test
    void sidecarMirrorDisconnectDoesNotAffectNativeDesktopLifetime() throws Exception {
        try (var nativeHost = new VirtualOutputHost()) {
            var launchConfig = AppLaunchConfig.builder("Native App", new Size(800, 600))
                    .smoke(true)
                    .build();
            OrutoApp.runLifetimeWithHost(nativeHost, launchConfig, lifetime -> {
                var desktop = assertInstanceOf(DesktopLifetime.class, lifetime);
                var bgCount = new int[1];
                desktop.onActivation(event -> {
                    if (event instanceof AppActivationEvent.Background) bgCount[0]++;
                });

                var win = desktop.windowManager().open(WindowSpec.of(
                        new WindowDescriptor("Native Window", new Size(640, 480), true, true),
                        _ -> BoxWidget.create()).primary(true));
                var mirrorConfig = WebMirrorConfig.defaults();
                SurfaceMetrics initial = win.surface().metrics();
                try (var mirror = new WebMirrorEndpoint(mirrorConfig, nativeHost.eventLoop(), initial,
                        "Mirror View", new SurfaceEventListener() {})) {
                    var observeURI = mirror.observeURI();
                    String query = observeURI.getQuery();
                    assertNotNull(query);
                    String token = query.substring("token=".length());
                    var wsURI = URI.create("ws://127.0.0.1:" + mirror.port() + "/ws?token=" + token);
                    var client = HttpClient.newHttpClient();
                    WebSocket socket = client.newWebSocketBuilder()
                            .header("Origin", "http://127.0.0.1:" + mirror.port())
                            .buildAsync(wsURI, new WebSocket.Listener() {
                                @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                                    ws.request(1);
                                    return CompletableFuture.completedFuture(null);
                                }
                            }).join();
                    try {
                        awaitDrain(nativeHost, mirror::hasViewers);
                        socket.sendText("{\"type\":\"visibility\",\"visible\":false}", true).join();
                        socket.sendClose(WebSocket.NORMAL_CLOSURE, "disconnect").join();
                        awaitDrain(nativeHost, () -> !mirror.hasViewers());
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        fail("Interrupted while waiting for mirror disconnect");
                    }
                }

                assertEquals(AppLifecycleState.ACTIVE, desktop.lifecycleState().peek());
                assertEquals(0, bgCount[0]);
                assertFalse(nativeHost.isExiting());
                assertTrue(win.isOpen());
            });
        }
    }

    /// Asserts {@code value} is non-null and returns it.
    private static <T> T assertNotNullOrThrow(@Nullable T value) {
        assertNotNull(value);
        return value;
    }

    /// Waits until {@code condition} holds or fails after 3 seconds.
    private static void awaitCondition(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "Timed out waiting for expected mirror lifecycle state");
    }

    /// Pumps the virtual host event loop briefly until {@code condition} becomes true.
    private static void awaitDrain(VirtualOutputHost host, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            host.drainPending();
            Thread.sleep(10);
        }
    }
}
