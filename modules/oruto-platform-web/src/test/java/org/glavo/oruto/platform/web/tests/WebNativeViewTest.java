package org.glavo.oruto.platform.web.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.nativeview.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.webview.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Service discovery and real loopback frame routing.
@NotNullByDefault
class WebNativeViewTest {
    /// Verifies placement, document replay, messages and removal.
    @Test void frame() {
        var controller = new WebViewController(WebViewConfig.builder().initialHTML("hello").build());
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(240,160),false,true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var factory = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class));
            assertEquals(NativeViewContainerKind.WEB_DOM, factory.containerKind());
            var result = new CompletableFuture<String>();
            controller.onMessage("echo", result::complete);
            session.mount(new WebViewWidget(controller));
            assertEquals("web-iframe", controller.activeEngineId());
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    var geometry = (Map<?,?>) JSONCodec.parse(tab.await("native_view_update"));
                    assertEquals(240, ((Number) geometry.get("w")).intValue());
                    String path = (String) ((Map<?,?>) JSONCodec.parse(tab.await("native_view_iframe"))).get("url");
                    try (var client = HttpClient.newHttpClient()) {
                        var uri = Objects.requireNonNull(host.baseURI()).resolve(path);
                        var request = HttpRequest.newBuilder(uri);
                        var body = HttpResponse.BodyHandlers.ofString();
                        assertEquals(401, client.send(request.build(), body).statusCode());
                        var page = client.send(HttpRequest.newBuilder(Objects.requireNonNull(host.authenticatedURI())).build(), body);
                        assertFalse(page.headers().firstValue("Content-Security-Policy").orElseThrow().contains("unsafe-inline"));
                        request.header("Cookie", page.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0]);
                        var frame = client.send(request.build(), body);
                        assertEquals(200, frame.statusCode());
                        assertEquals("hello", frame.body());
                        var csp = frame.headers().firstValue("Content-Security-Policy").orElseThrow();
                        assertTrue(csp.contains("sandbox allow-scripts;"));
                        assertTrue(csp.contains("frame-ancestors 'self'"));
                        host.eventLoop().post(controller::reload);
                        var next = (Map<?,?>) JSONCodec.parse(tab.await("native_view_iframe"));
                        assertNotEquals(path, next.get("url"));
                        assertEquals(404, client.send(request.build(), body).statusCode());
                    } catch (java.io.IOException | InterruptedException error) {
                        throw new AssertionError(error);
                    }
                    tab.send(JSONCodec.stringify(Map.of("type","native_view_message","id",geometry.get("id"),
                            "channel","echo","payload","received")));
                    assertEquals("received", result.orTimeout(5,TimeUnit.SECONDS).join());
                    host.eventLoop().post(() -> {
                        var slot = factory.createNativeViewSlot(new NativeViewSlotConfig("Second",false));
                        slot.close();
                    });
                    tab.await("native_view_remove");
                }
            });
        }
        assertEquals("", controller.activeEngineId());
        controller.close();
    }
}
