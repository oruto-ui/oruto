package org.glavo.oruto.platform.web.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies native scene replication independently of OS-specific graphics.
@NotNullByDefault
final class WebMirrorEndpointTest {
    /// Logical viewport shared by owner and mirror.
    private static final Size SIZE = new Size(320, 200);

    /// Verifies token separation and upgrades with real HTTP cookies.
    @Test void credentialsAndOrigin() throws Exception {
        assertThrows(IllegalArgumentException.class, () ->
                WebMirrorConfig.builder().observeToken("duplicate").controlToken("duplicate").build());
        var config = WebMirrorConfig.builder().allowInteractive(false).build();
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Owner", SIZE, true, true));
             var endpoint = new WebMirrorEndpoint(config, host.eventLoop(), window.metrics(), "Test", new SurfaceEventListener() {});
             var http = HttpClient.newHttpClient()) {
            assertNull(endpoint.controlURI());
            var url = endpoint.observeURI();
            for (String path : List.of("/", "/?token=wrong")) {
                assertEquals(401, http.send(HttpRequest.newBuilder(url.resolve(path)).build(),
                        HttpResponse.BodyHandlers.discarding()).statusCode());
            }
            var response = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.discarding());
            String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
            assertTrue(cookie.contains("HttpOnly; SameSite=Strict"));
            assertFalse(cookie.contains(config.observeToken()));
            for (String path : List.of("/ws?role=control", "/ws?role=control&mode=raster")) {
                var ws = URI.create("ws://" + url.getAuthority() + path);
                for (boolean forged : List.of(true, false)) {
                    var failure = assertThrows(CompletionException.class, () -> http.newWebSocketBuilder()
                            .header("Origin", forged ? "https://invalid.example" : "http://" + url.getAuthority())
                            .header("Cookie", cookie.split(";")[0]).buildAsync(ws, new WebSocket.Listener() {}).join());
                    assertEquals(forged ? 403 : 401, ((WebSocketHandshakeException) failure.getCause()).getResponse().statusCode());
                }
            }
            run(host, () -> {
                try (var peer = new WebProbe(url.resolve("/?role=observe"), cookie.split(";")[0])) {
                    assertTrue(peer.await("hello").contains("\"interactive\":false"));
                }
                until(host, () -> !endpoint.hasViewers());
            });
        }
    }

    /// Clicks the native widget using its committed geometry.
    private static void click(WebProbe tab, Rect box) {
        for (String action : List.of("DOWN", "UP")) {
            tab.send("""
                    {"type":"pointer","action":"%s","pointerId":3,"button":1,"x":%s,"y":%s}
                    """.formatted(action, box.centerX(), box.centerY()));
        }
    }

    /// Acknowledges a complete raster packet (Opcode 1 or Opcode 3).
    private static boolean ack(WebProbe tab) {
        var frame = ByteBuffer.wrap(tab.tile());
        byte op = frame.get();
        assertTrue(op == 1 || op == 3, "Expected raster opcode 1 or 3, got " + op);
        tab.send("{\"type\":\"frame_ack\",\"frameId\":" + frame.getLong(9) + "}");
        return (frame.get(op == 1 ? 41 : 25) & 1) == 0;
    }

    /// Exercises both roles, popup routing and geometry authority.
    @Test void liveOwner() {
        var config = WebMirrorConfig.defaults();
        assertNotEquals(config.observeToken(), config.controlToken());
        var tracker = new ResourceLifecycleTracker();
        var clicks = new AtomicInteger();
        var pointer = new AtomicInteger();
        var sample = new AtomicReference<HostPointerEvent>();
        var owner = new AtomicReference<WindowHostSession>();
        var target = new SurfaceEventListener() {
            @Override public void onPointerEvent(HostPointerEvent event) {
                pointer.set(event.pointerId());
                sample.set(event);
                owner.get().onPointerEvent(event);
            }
            @Override public void onCloseRequested() { throw new AssertionError("Observer closed the owner"); }
        };
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Owner", SIZE, true, true));
             var ui = HeadlessTestPlatform.create(SIZE, 1, Color.WHITE);
             var endpoint = new WebMirrorEndpoint(config, host.eventLoop(), window.metrics(), "Mirror", target);
             var presenter = new MirroringSurfacePresenter(window, new CPUSurfacePresenter()::present, endpoint.mirrorSurface(),
                     new CPUSurfacePresenter()::present, tracker, endpoint::hasViewers);
             var session = new WindowHostSession(host, window, ui.runtime(), presenter, tracker, RenderThreadingMode.INLINE)) {
            owner.set(session);
            endpoint.setViewerListener(presenter::requestMirrorRefresh);
            var button = ActionButtonWidget.of("Test", () -> {
                clicks.incrementAndGet();
                session.setBackgroundColor(Color.BLACK);
            });
            session.mount(ColumnWidget.create().children(button));
            var box = Objects.requireNonNull(button.layoutGeometry()).logicalBounds();
            run(host, () -> {
                try (var view = new WebProbe(endpoint.observeURI(), null)) {
                    var hello = view.await("hello");
                    assertTrue(hello.contains("\"mirror\":true") && hello.contains("\"interactive\":false"));
                    until(host, () -> endpoint.observerCount() == 1);
                    ack(view);
                    click(view, box);
                    view.send("{\"type\":\"close_request\"}");
                    try (var control = new WebProbe(Objects.requireNonNull(endpoint.controlURI()), null)) {
                        assertTrue(control.await("hello").contains("\"interactive\":true"));
                        until(host, () -> endpoint.controllerCount() == 1);
                        ack(control);
                        assertEquals(0, clicks.get());
                        control.send("{\"type\":\"metrics\",\"width\":200,\"height\":20}");
                        click(control, box);
                        until(host, () -> clicks.get() == 1);
                        assertTrue(pointer.get() >= 0x40000000);
                        assertEquals(HostScrollSource.UNKNOWN, sample.get().scrollSource());
                        assertFalse(sample.get().preciseScroll());
                        control.send("""
                                {"type":"pointer","action":"SCROLL","pointerId":3,"x":20,"y":20,"scrollDeltaY":1,
                                 "scrollSource":"TRACKPAD","scrollPhase":"CHANGED","preciseScroll":true,"momentumScroll":true}
                                """);
                        until(host, () -> sample.get().action() == HostPointerAction.SCROLL);
                        assertEquals(HostScrollSource.TRACKPAD, sample.get().scrollSource());
                        assertEquals(HostScrollPhase.CHANGED, sample.get().scrollPhase());
                        assertTrue(sample.get().preciseScroll());
                        assertTrue(sample.get().momentumScroll());
                        control.send("""
                                {"type":"pointer","action":"MAGNIFY","pointerId":3,"x":20,"y":20,
                                 "scrollSource":"TRACKPAD","scrollPhase":"CHANGED","preciseScroll":true,"gestureScale":1.5}
                                """);
                        until(host, () -> sample.get().action() == HostPointerAction.MAGNIFY);
                        assertEquals(HostScrollSource.TRACKPAD, sample.get().scrollSource());
                        assertEquals(HostScrollPhase.CHANGED, sample.get().scrollPhase());
                        assertEquals(1.5f, sample.get().gestureScale());
                        assertEquals(0, sample.get().gestureRotationRadians());
                        control.send("""
                                {"type":"pointer","action":"ROTATE","pointerId":3,"x":20,"y":20,"gestureRotationRadians":-0.25}
                                """);
                        until(host, () -> sample.get().action() == HostPointerAction.ROTATE);
                        assertEquals(1, sample.get().gestureScale());
                        assertEquals(-0.25f, sample.get().gestureRotationRadians());
                        assertEquals(SIZE, endpoint.mirrorSurface().metrics().logicalSize());
                        // A second viewer can force an additional full baseline before the click.
                        if (!ack(view)) assertTrue(ack(view));
                        if (!ack(control)) assertTrue(ack(control));
                        call(host, () -> {
                            endpoint.syncMetrics(new SurfaceMetrics(new Size(500, 250), new IntSize(500, 250), 1, Rect.EMPTY));
                            var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
                            endpoint.openMirrorPopup(42, anchor, new Size(50, 20));
                            endpoint.repositionMirrorPopup(42, anchor, new Size(60, 20));
                            endpoint.closeMirrorPopup(42);
                            return true;
                        });
                        assertTrue(view.await("mirror_metrics").contains("500"));
                        control.await("mirror_metrics");
                        view.await("popup_open");
                        view.await("popup_reposition");
                        view.await("popup_close");
                        assertEquals(1, clicks.get());
                    }
                }
                until(host, () -> !endpoint.hasViewers());
                assertEquals(0, endpoint.controllerCount());
                assertEquals(0, endpoint.observerCount());
            });
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Transport negotiation never requires interaction privileges.
    @Test void observerGPUPromotion() {
        var tracker = new ResourceLifecycleTracker();
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Owner", SIZE, true, true));
             var endpoint = new WebMirrorEndpoint(WebMirrorConfig.defaults(), host.eventLoop(), window.metrics(),
                     "GPU", new SurfaceEventListener() {})) {
            var cap = Objects.requireNonNull(endpoint.mirrorSurface().queryCapability(RemoteGPUCapability.class));
            var primary = new AtomicInteger();
            SurfacePresenter gpu = (surface, scene, pose, damage, id) -> {
                if (!cap.isRemoteGPUReady()) return false;
                try (var device = Objects.requireNonNull(cap.createRemoteGPUBackend()).createDevice();
                     var renderer = new GPURenderer(device);
                     var chain = device.createSwapchain(surface, 320, 200, FramePacingConfig.DEFAULT)) {
                    return renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null) != null;
                }
            };
            try (var presenter = new MirroringSurfacePresenter(window, (_, _, _, _, _) -> primary.incrementAndGet() > 0,
                    endpoint.mirrorSurface(), gpu, tracker, endpoint::hasViewers);
                 var session = new WindowHostSession(host, window, new org.glavo.oruto.core.UIRuntime(),
                         presenter, tracker, RenderThreadingMode.INLINE)) {
                endpoint.setViewerListener(presenter::requestMirrorRefresh);
                cap.setRemoteGPUStateListener(presenter::requestMirrorRefresh);
                session.mount(ActionButtonWidget.of("Test", () -> {}));
                run(host, () -> {
                    try (var tab = new WebProbe(endpoint.observeURI(), null)) {
                        tab.await("hello");
                        tab.send("{\"type\":\"client_caps\",\"webgpu\":true}");
                        assertTrue(tab.await("gpu_init").contains("wgsl"));
                        var batch = ByteBuffer.wrap(tab.tile());
                        assertEquals(2, batch.get());
                        assertTrue(batch.getLong(9) > 0);
                        assertEquals(1, primary.get());
                    }
                    until(host, () -> !endpoint.hasViewers());
                });
            }
        }
    }
}
