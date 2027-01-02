package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.core.widgets.MeshWidget;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.ActionButtonWidget;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the wire independently of a browser's GPU adapter.
@NotNullByDefault
final class WebGPUProtocolEndToEndTest {
    /// Decoded submission facts.
    @NotNullByDefault
    private record Batch(long fence, int size, @Unmodifiable Set<Integer> commands, @Unmodifiable Set<Integer> pipelines) {}

    /// Walks every command and rejects unaccounted payload bytes.
    private static Batch batch(WebProbe client, long surface) {
        var b = ByteBuffer.wrap(client.tile());
        assertEquals(2, b.get());
        assertEquals(surface, b.getLong());
        long fence = b.getLong();
        int count = b.getInt();
        var ops = new HashSet<Integer>();
        var kinds = new HashSet<Integer>();
        for (int i = 0; i < count; i++) {
            int op = b.get();
            ops.add(op);
            if (op == 9) kinds.add((int)b.get(b.position()));
            int length = switch (op) {
                case 1 -> 12;
                case 2 -> 12 + b.getInt(b.position() + 8);
                case 3, 6 -> 4;
                case 4 -> 17;
                case 5 -> 24 + b.getInt(b.position() + 20);
                case 7 -> 37;
                case 8, 11 -> 16;
                case 9 -> 40;
                case 10, 12, 16 -> 0;
                case 13 -> 46;
                case 14 -> 16;
                case 15 -> 44;
                case 41 -> 1;
                default -> throw new AssertionError("Unknown GPU opcode " + op);
            };
            b.position(b.position() + length);
        }
        assertFalse(b.hasRemaining());
        return new Batch(fence, b.capacity(), Set.copyOf(ops), Set.copyOf(kinds));
    }

    /// Session-scoped rendering path for the loopback browser.
    @NotNullByDefault
    private record Stream(GPUDevice device, GPURenderer renderer, GPUSwapchain chain) implements AutoCloseable {
        /// Submits a full frame.
        boolean present(Scene scene) {
            return renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null) != null;
        }

        /// Tears down in reverse dependency order.
        @Override public void close() {
            chain.close();
            renderer.close();
            device.close();
        }
    }

    /// Holds the live device until a viewer renegotiates.
    @NotNullByDefault
    private static final class Viewer {
        /// Currently selected rendering path.
        private @Nullable Stream stream;
        /// Software recovery.
        private final CPUSurfacePresenter cpu = new CPUSurfacePresenter();

        /// Installs the selected backend before the next frame.
        void refresh(WindowSurface window, RemoteGPUCapability capability) {
            if (stream != null && stream.device.isLost()) {
                stream.close();
                stream = null;
            }
            if (stream == null && capability.isRemoteGPUReady()) {
                var device = Objects.requireNonNull(capability.createRemoteGPUBackend()).createDevice();
                stream = new Stream(device, new GPURenderer(device),
                        device.createSwapchain(window, 640, 360, FramePacingConfig.DEFAULT));
            }
        }
    }

    /// The same window switches between PNG and GPU without remounting.
    @Test void interactiveStream() throws Exception {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("GPU", new Size(640, 360), true, true));
             var http = HttpClient.newHttpClient()) {
            var url = Objects.requireNonNull(host.baseURI()).resolve("/webgpu.js");
            var response = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/javascript"));
            var cap = Objects.requireNonNull(window.queryCapability(RemoteGPUCapability.class));
            assertNull(cap.createRemoteGPUBackend());
            var viewer = new Viewer();
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, window, ui, (surface, scene, pose, damage, id) ->
                    viewer.stream == null ? viewer.cpu.present(surface, scene, (Rect) null) : viewer.stream.present(scene),
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                cap.setRemoteGPUStateListener(() -> {
                    viewer.refresh(window, cap);
                    ui.requestCommit(org.glavo.oruto.core.DirtyDomain.PAINT);
                    window.requestWakeup();
                });
                var clicks = new AtomicInteger();
                var button = ActionButtonWidget.of("Run", clicks::incrementAndGet);
                // Include a real corner overlap so mask uploads remain part of the wire fixture.
                session.mount(ColumnWidget.create().children(button,
                        BoxWidget.create().size(32, 32).clipContent(true).style(s -> s.rounded(6))
                                .child(BoxWidget.create().size(32, 32).style(s -> s.bg(Color.WHITE))),
                        BoxWidget.create().height(32)
                        .style(s -> s.bg(Gradient.linearOklab(0, 0, 100, 0, Color.BLACK, Color.WHITE))),
                        new MeshWidget(TriangleMesh.of(new float[]{0,0,48,0,24,20}, null, null, new int[]{0,1,2},
                                null, ImageSampling.LINEAR, BlendMode.SRC_OVER, 1)),
                        BoxWidget.create().size(48, 16).opticalGlass(OpticalGlassSpec.frosted(2, Color.WHITE))));
                var box = Objects.requireNonNull(button.layoutGeometry()).logicalBounds();
                long id = window.surfaceId();
                run(host, () -> {
                    try (var tab = new WebProbe(host)) {
                        assertEquals(1, tab.tile()[0]);
                        tab.send("""
                                {"type":"client_caps","webgpu":true,"preferredFormat":"bgra8unorm"}
                                """);
                        var init = (Map<?, ?>) JSONCodec.parse(tab.await("gpu_init"));
                        assertEquals(20, ((List<?>) init.get("entryNames")).size());
                        assertEquals(6, ((List<?>) init.get("bindings")).size());
                        for (var name : (List<?>) init.get("entryNames")) {
                            assertTrue(init.get("wgsl").toString().contains("fn " + name + "("));
                        }
                        var device = call(host, () -> Objects.requireNonNull(viewer.stream).device);
                        assertTrue(cap.isRemoteGPUReady());
                        var first = batch(tab, id);
                        assertTrue(first.pipelines.contains(GPUPipelineKind.TRIANGLE_MESH.ordinal()));
                        assertTrue(first.pipelines.contains(GPUPipelineKind.OPTICAL_GLASS.ordinal()));
                        assertTrue(first.commands.containsAll(Set.of(1, 2, 4, 5, 7, 8, 9, 10, 11)), first.commands.toString());
                        tab.send("""
                                {"type":"gpu_ack","surfaceId":%d,"fenceId":%d}
                                """.formatted(id, first.fence));
                        until(host, () -> device.completedFence() == first.fence);
                        for (String action : List.of("DOWN", "UP")) {
                            tab.send("""
                                    {"type":"pointer","action":"%s","pointerId":1,"button":1,"x":%s,"y":%s}
                                    """.formatted(action, box.centerX(), box.centerY()));
                        }
                        until(host, () -> clicks.get() == 1);
                        var second = batch(tab, id);
                        assertTrue(second.fence > first.fence);
                        assertTrue(second.size < 16384);
                        assertFalse(second.commands.contains(5));
                        try (var other = new WebProbe(host)) {
                            other.send("""
                                    {"type":"client_caps","webgpu":false}
                                    """);
                            assertEquals(1, other.tile()[0]);
                            assertFalse(cap.isRemoteGPUReady());
                            assertTrue(device.isLost());
                            while (true) {
                                var reset = batch(tab, id);
                                if (reset.commands.contains(12)) break;
                            }
                            assertEquals(1, tab.tile()[0]);
                        }
                        tab.await("gpu_init");
                        var replacement = call(host, () -> Objects.requireNonNull(viewer.stream).device);
                        assertNotSame(device, replacement);
                        assertTrue(batch(tab, id).commands.contains(4));
                        host.eventLoop().post(() -> Objects.requireNonNull(
                                window.queryCapability(HibernationCapability.class)).hibernate());
                        assertTrue(batch(tab, id).commands.contains(12));
                        assertTrue(replacement.isLost());
                    }
                    until(host, () -> host.connectedClientCount() == 0);
                });
            } finally {
                if (viewer.stream != null) viewer.stream.close();
            }
        }
    }
}
