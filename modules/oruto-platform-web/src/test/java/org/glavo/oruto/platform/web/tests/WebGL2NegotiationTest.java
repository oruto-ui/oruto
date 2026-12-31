package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebPlatformHostProvider;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies WebGL2 capability negotiation, ESSL 300 `gpu_init`, mixed WebGPU+WebGL2 broadcast, and raster fallback.
@NotNullByDefault
final class WebGL2NegotiationTest {
    /// Holds one active remote GPU generation until renegotiation.
    @NotNullByDefault
    private record Stream(GPUDevice device, GPURenderer renderer, GPUSwapchain chain) implements AutoCloseable {
        boolean present(Scene scene) {
            return renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null) != null;
        }

        @Override public void close() {
            chain.close();
            renderer.close();
            device.close();
        }
    }

    /// Tracks the current remote stream or falls back to CPU PNG tiles.
    @NotNullByDefault
    private static final class ViewerState {
        private @Nullable Stream stream;
        private final CPUSurfacePresenter cpu = new CPUSurfacePresenter();

        void refresh(WindowSurface window, RemoteGPUCapability capability) {
            if (stream != null && stream.device.isLost()) {
                stream.close();
                stream = null;
            }
            if (stream == null && capability.isRemoteGPUReady()) {
                var device = Objects.requireNonNull(capability.createRemoteGPUBackend()).createDevice();
                stream = new Stream(device, new GPURenderer(device),
                        device.createSwapchain(window, 320, 200, FramePacingConfig.DEFAULT));
            }
        }
    }

    /// Reads the fence ID from a binary `gpu_batch` packet header.
    private static long batchFence(byte[] packet) {
        var b = ByteBuffer.wrap(packet);
        assertEquals(2, b.get());
        b.getLong(); // surfaceId
        return b.getLong();
    }

    /// Serves `/webgl2.js` with `text/javascript` and negotiates pure WebGL2 with ESSL 300 shaders.
    @Test void webGL2InitAndRasterFallback() throws Exception {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("GL2", new Size(320, 200), true, true));
             var http = HttpClient.newHttpClient()) {
            var url = Objects.requireNonNull(host.baseURI()).resolve("/webgl2.js");
            var response = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/javascript"));
            assertTrue(response.body().contains("export function probeWebGl2()"));
            assertTrue(response.body().contains("export class WebGl2Renderer"));
            assertTrue(response.body().contains("linearToSrgb(clear[0])"));
            assertTrue(response.body().contains("fragColor = vec4(linearToSrgb(c.rgb), c.a);"));
            assertFalse(response.body().contains("blitFramebuffer("));

            var cap = Objects.requireNonNull(window.queryCapability(RemoteGPUCapability.class));
            var viewer = new ViewerState();
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, window, ui, (surface, scene, pose, damage, id) ->
                    viewer.stream == null ? viewer.cpu.present(surface, scene, (Rect) null) : viewer.stream.present(scene),
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                cap.setRemoteGPUStateListener(() -> {
                    viewer.refresh(window, cap);
                    ui.requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                });
                session.mount(BoxWidget.create().size(64, 64).style(s -> s.bg(Color.WHITE)));
                long surfaceId = window.surfaceId();
                run(host, () -> {
                    try (var tab = new WebProbe(host)) {
                        var hello = (Map<?, ?>) JSONCodec.parse(tab.await("hello"));
                        assertEquals(Boolean.TRUE, hello.get("webgpu"));
                        assertEquals(Boolean.TRUE, hello.get("webgl2"));
                        assertEquals(1, tab.tile()[0]);

                        tab.send("""
                                {"type":"client_caps","webgpu":false,"webgl2":true,"gpuApi":"webgl2","preferredFormat":"rgba8unorm","maxTextureDimension":4096}
                                """);
                        var init = (Map<?, ?>) JSONCodec.parse(tab.await("gpu_init"));
                        assertEquals("webgl2", init.get("api"));
                        assertNull(init.get("wgsl"));
                        var entries = (List<?>) init.get("entryNames");
                        assertEquals(20, entries.size());
                        var essl = (Map<?, ?>) init.get("essl");
                        assertNotNull(essl);
                        assertEquals(20, essl.size());
                        for (var entry : entries) {
                            String name = entry.toString();
                            assertFalse(name.contains("glyph_lcd"));
                            String src = essl.get(name).toString();
                            assertTrue(src.startsWith("#version 300 es\n"), name);
                        }

                        var device = call(host, () -> Objects.requireNonNull(viewer.stream).device);
                        assertTrue(cap.isRemoteGPUReady());
                        assertEquals(GPUBackendKind.GLES3, device.capabilities().backendKind());
                        assertEquals("Browser WebGL2", device.capabilities().adapterName());

                        byte[] packet = tab.tile();
                        long fence = batchFence(packet);
                        tab.send("""
                                {"type":"gpu_ack","surfaceId":%d,"fenceId":%d}
                                """.formatted(surfaceId, fence));
                        until(host, () -> device.completedFence() == fence);

                        // Downgrade back to raster PNG.
                        tab.send("""
                                {"type":"client_caps","webgpu":false,"webgl2":false,"gpuApi":"raster"}
                                """);
                        until(host, () -> !cap.isRemoteGPUReady() && device.isLost());
                        byte[] next;
                        do {
                            next = tab.tile();
                        } while (next[0] == 2);
                        assertEquals(1, next[0]);
                    }
                    until(host, () -> host.connectedClientCount() == 0);
                });
            } finally {
                if (viewer.stream != null) viewer.stream.close();
            }
        }
    }

    /// Mixed WebGPU + WebGL2 viewers negotiate RGBA8_UNORM, receive matching shader dialects, and share fences.
    @Test void mixedWebGPUAndWebGL2Broadcast() throws Exception {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Mixed", new Size(320, 200), true, true))) {
            var cap = Objects.requireNonNull(window.queryCapability(RemoteGPUCapability.class));
            var viewer = new ViewerState();
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, window, ui, (surface, scene, pose, damage, id) ->
                    viewer.stream == null ? viewer.cpu.present(surface, scene, (Rect) null) : viewer.stream.present(scene),
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                cap.setRemoteGPUStateListener(() -> {
                    viewer.refresh(window, cap);
                    ui.requestCommit(DirtyDomain.PAINT);
                    window.requestWakeup();
                });
                session.mount(BoxWidget.create().size(64, 64).style(s -> s.bg(Color.WHITE)));
                long surfaceId = window.surfaceId();
                run(host, () -> {
                    try (var gpuTab = new WebProbe(host);
                         var gl2Tab = new WebProbe(host)) {
                        gpuTab.send("""
                                {"type":"client_caps","webgpu":true,"webgl2":false,"gpuApi":"webgpu","preferredFormat":"bgra8unorm","maxTextureDimension":8192}
                                """);
                        gl2Tab.send("""
                                {"type":"client_caps","webgpu":false,"webgl2":true,"gpuApi":"webgl2","preferredFormat":"rgba8unorm","maxTextureDimension":4096}
                                """);

                        // Drain until each peer receives its final mixed-mode gpu_init.
                        Map<?, ?> gpuInit;
                        do {
                            gpuInit = (Map<?, ?>) JSONCodec.parse(gpuTab.await("gpu_init"));
                        } while (gpuInit.get("wgsl") == null);
                        assertEquals("webgpu", gpuInit.get("api"));
                        assertNull(gpuInit.get("essl"));

                        Map<?, ?> gl2Init = (Map<?, ?>) JSONCodec.parse(gl2Tab.await("gpu_init"));
                        assertEquals("webgl2", gl2Init.get("api"));
                        assertNotNull(gl2Init.get("essl"));
                        assertNull(gl2Init.get("wgsl"));

                        var device = call(host, () -> Objects.requireNonNull(viewer.stream).device);
                        assertEquals(GPUBackendKind.WEBGPU, device.capabilities().backendKind());
                        assertEquals("Browser WebGPU+WebGL2", device.capabilities().adapterName());
                        assertEquals(4096, device.capabilities().maxTextureDimension());
                        assertEquals(GPUTextureFormat.RGBA8_UNORM, viewer.stream.chain.format());

                        byte[] gpuPacket = nextBatch(gpuTab);
                        byte[] gl2Packet = nextBatch(gl2Tab);
                        assertArrayEquals(gpuPacket, gl2Packet);
                        long fence = batchFence(gpuPacket);
                        assertTrue(fence > 0);

                        // Fence advances only after BOTH viewers acknowledge.
                        gpuTab.send("""
                                {"type":"gpu_ack","surfaceId":%d,"fenceId":%d}
                                """.formatted(surfaceId, fence));
                        assertTrue(device.completedFence() < fence);
                        gl2Tab.send("""
                                {"type":"gpu_ack","surfaceId":%d,"fenceId":%d}
                                """.formatted(surfaceId, fence));
                        until(host, () -> device.completedFence() == fence);
                    }
                    until(host, () -> host.connectedClientCount() == 0);
                });
            } finally {
                if (viewer.stream != null) viewer.stream.close();
            }
        }
    }

    /// Reads binary frames until a real submission packet (`fence > 0`) arrives.
    private static byte[] nextBatch(WebProbe tab) {
        while (true) {
            byte[] packet = tab.tile();
            if (packet[0] == 2 && batchFence(packet) > 0) return packet;
        }
    }

    /// Explicit `web.mode=webgl2` and `web.mode=webgpu` advertise the matching flags in `hello`.
    @Test void providerWebModeFlags() {
        var provider = new WebPlatformHostProvider();
        try (var gl2Only = provider.create(Map.of("web.mode", "webgl2"));
             var gl2Win = gl2Only.createWindow(new WindowDescriptor("GL2Only", new Size(64, 64), true, true))) {
            assertFalse(gl2Win.metrics().logicalSize().isEmpty());
            run(gl2Only, () -> {
                try (var tab = new WebProbe(gl2Only)) {
                    var hello = (Map<?, ?>) JSONCodec.parse(tab.await("hello"));
                    assertEquals(Boolean.FALSE, hello.get("webgpu"));
                    assertEquals(Boolean.TRUE, hello.get("webgl2"));
                }
            });
        }
        try (var gpuOnly = provider.create(Map.of("web.mode", "webgpu"));
             var gpuWin = gpuOnly.createWindow(new WindowDescriptor("GpuOnly", new Size(64, 64), true, true))) {
            assertFalse(gpuWin.metrics().logicalSize().isEmpty());
            run(gpuOnly, () -> {
                try (var tab = new WebProbe(gpuOnly)) {
                    var hello = (Map<?, ?>) JSONCodec.parse(tab.await("hello"));
                    assertEquals(Boolean.TRUE, hello.get("webgpu"));
                    assertEquals(Boolean.FALSE, hello.get("webgl2"));
                }
            });
        }
        assertThrows(IllegalArgumentException.class, () -> provider.create(Map.of("web.mode", "unknown")));
    }
}
