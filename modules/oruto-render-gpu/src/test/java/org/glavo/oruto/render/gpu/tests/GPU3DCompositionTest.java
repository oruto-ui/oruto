package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests verifying same-frame offscreen 3D composition, revision caching, resize retirement, and hibernation purge.
@NotNullByDefault
final class GPU3DCompositionTest {
    /// Verifies 3D pass ordering, matching RGBA8+DEPTH32F textures, revision caching, resize, and hibernate purge.
    @Test void sameFrame3DCompositionLifecycle() {
        var dev = new Mock3DDevice();
        var id = new ExternalSurfaceId(1L);
        var rect = new Rect(0, 0, 128, 128);
        var rev = new AtomicLong(1);
        var width = new AtomicInteger(64);
        var height = new AtomicInteger(64);
        var producerCalls = new AtomicInteger();

        GPU3DSurfaceProducer producer = (device, encoder, color, depth) -> {
            var gpu3d = encoder.queryCapability(GPU3DCapability.class);
            assertNotNull(gpu3d);
            assertEquals(GPUTextureFormat.RGBA8_UNORM, color.format());
            assertEquals(GPUTextureFormat.DEPTH32_FLOAT, depth.format());
            assertEquals(color.width(), depth.width());
            assertEquals(color.height(), depth.height());
            gpu3d.begin3DPass(color, depth, GPULoadOp.clear(Color.BLACK), true, 1f,
                    new GPUViewport(0, 0, color.width(), color.height()));
            gpu3d.end3DPass();
            producerCalls.incrementAndGet();
        };

        try (var renderer = new GPURenderer(dev);
             var output = new MockTex(dev, new GPUTextureDescriptor(128, 128, GPUTextureFormat.RGBA8_UNORM,
                     GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), "Out"), false)) {
            var empty = GPURenderResources.EMPTY;
            var resources = new GPURenderResources(empty.images(), empty.glyphs(), empty.colors(),
                    _ -> new GPUExternalSurface.Rendered3D(width.get(), height.get(), rev.get(), producer));
            Runnable render = () -> {
                var list = DisplayList.record(c -> c.drawExternalSurface(id, rev.get(), rect));
                var scene = Scene.of(rev.get(), new Size(128, 128), 1, Color.TRANSPARENT,
                        new DisplayListNode(1, Point.ZERO, list));
                renderer.renderToTexture(scene, output, resources, null);
            };

            // Frame 1: allocates color + depth, runs 3D pass BEFORE 2D pass.
            render.run();
            assertEquals(1, producerCalls.get());
            assertEquals(2, dev.liveTextures, "Expected 1 color + 1 depth texture");
            assertEquals(List.of("begin3d", "end3d", "begin2d", "end2d"), dev.order);

            // Frame 2: unchanged revision skips redundant 3D render and reuses textures.
            dev.order.clear();
            render.run();
            assertEquals(1, producerCalls.get());
            assertEquals(2, dev.liveTextures);
            assertEquals(List.of("begin2d", "end2d"), dev.order);

            // Frame 3: bumped revision re-runs 3D pass reusing existing allocations.
            rev.incrementAndGet();
            dev.order.clear();
            render.run();
            assertEquals(2, producerCalls.get());
            assertEquals(2, dev.liveTextures);
            assertEquals(List.of("begin3d", "end3d", "begin2d", "end2d"), dev.order);

            // Frame 4: resize allocates new pair and queues old pair for fence-deferred retirement.
            width.set(96);
            height.set(80);
            rev.incrementAndGet();
            dev.order.clear();
            render.run();
            assertEquals(3, producerCalls.get());
            // Frame 5: completed fence reaps the retired color + depth pair without re-running the 3D pass.
            render.run();
            assertEquals(3, producerCalls.get());
            assertEquals(2, dev.liveTextures, "Old color+depth pair must retire after resize fence completes");

            // Hibernate purges all cached offscreen textures to zero VRAM.
            renderer.hibernate();
            assertEquals(0, dev.liveTextures);
        }
        assertEquals(0, dev.liveTextures);
        assertEquals(0, dev.liveBuffers);
    }

    /// Minimal mock device advertising {@code supports3DDepthPass = true}.
    @NotNullByDefault
    private static final class Mock3DDevice implements GPUDevice {
        final QueueKey queue = new QueueKey(99, 0);
        final GPUCapabilities caps = new GPUCapabilities(GPUBackendKind.MOCK, 8192, false, true, "Mock3D", true);
        final List<String> order = new ArrayList<>();
        int liveTextures, liveBuffers;
        long fence;

        @Override public long deviceGeneration() { return queue.deviceGeneration(); }
        @Override public QueueKey primaryQueue() { return queue; }
        @Override public GPUCapabilities capabilities() { return caps; }
        @Override public GPUBuffer createBuffer(GPUBufferDescriptor d) { liveBuffers++; return new MockBuf(this, d); }
        @Override public GPUTexture createTexture(GPUTextureDescriptor d) { liveTextures++; return new MockTex(this, d, true); }
        @Override public GPUSwapchain createSwapchain(Surface s, int w, int h, FramePacingConfig p) { throw new UnsupportedOperationException(); }
        @Override public GPUCommandEncoder beginFrame() { return new MockEnc(this); }
        @Override public long submit(GPUCommandEncoder e) { return ++fence; }
        @Override public long completedFence() { return fence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}
    }

    @NotNullByDefault
    private static final class MockEnc implements GPUCommandEncoder, GPU3DCapability {
        final Mock3DDevice dev;
        MockEnc(Mock3DDevice dev) { this.dev = dev; }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == GPU3DCapability.class ? type.cast(this) : null;
        }
        @Override public void beginRenderPass(GPUTexture t, GPULoadOp l, GPUViewport v) { dev.order.add("begin2d"); }
        @Override public void setScissor(int x, int y, int w, int h) {}
        @Override public void drawInstanced(GPUPipelineKind p, GPUBlendState b, GPUBuffer buf, int off, int n, int st,
                @Nullable GPUTexture t0, GPUFilterMode f0, @Nullable GPUTexture t1, GPUFilterMode f1,
                float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() { dev.order.add("end2d"); }
        @Override public void begin3DPass(GPUTexture c, GPUTexture d, GPULoadOp l, boolean cd, float cv, GPUViewport v) { dev.order.add("begin3d"); }
        @Override public void set3DScissor(int x, int y, int w, int h) {}
        @Override public void drawMesh3D(GPU3DPipelineKind p, GPUBlendState b, GPUDepthState ds, GPUCullMode cm, GPUTopology tp,
                GPUBuffer vb, int vo, int vc, @Nullable GPUBuffer ib, int io, int ic, GPUBuffer ub, int uo,
                @Nullable GPUTexture tex, GPUFilterMode f) {}
        @Override public void end3DPass() { dev.order.add("end3d"); }
        @Override public void close() {}
    }

    @NotNullByDefault
    private static final class MockTex implements GPUTexture {
        final Mock3DDevice dev;
        final GPUTextureDescriptor d;
        final boolean tracked;
        boolean closed;
        MockTex(Mock3DDevice dev, GPUTextureDescriptor d, boolean tracked) { this.dev = dev; this.d = d; this.tracked = tracked; }
        @Override public int width() { return d.width(); }
        @Override public int height() { return d.height(); }
        @Override public GPUTextureFormat format() { return d.format(); }
        @Override public int usageMask() { return d.usageMask(); }
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment p, int s) {}
        @Override public void close() { if (!closed) { closed = true; if (tracked) dev.liveTextures--; } }
    }

    @NotNullByDefault
    private static final class MockBuf implements GPUBuffer {
        final Mock3DDevice dev;
        final GPUBufferDescriptor d;
        boolean closed;
        MockBuf(Mock3DDevice dev, GPUBufferDescriptor d) { this.dev = dev; this.d = d; }
        @Override public long byteSize() { return d.byteSize(); }
        @Override public int usageMask() { return d.usageMask(); }
        @Override public void upload(MemorySegment s, long f, long t, long l) {}
        @Override public void close() { if (!closed) { closed = true; dev.liveBuffers--; } }
    }
}
