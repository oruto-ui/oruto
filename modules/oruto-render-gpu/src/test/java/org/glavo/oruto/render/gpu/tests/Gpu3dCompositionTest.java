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
final class Gpu3dCompositionTest {
    /// Verifies 3D pass ordering, matching RGBA8+DEPTH32F textures, revision caching, resize, and hibernate purge.
    @Test void sameFrame3dCompositionLifecycle() {
        var dev = new Mock3dDevice();
        var id = new ExternalSurfaceId(1L);
        var rect = new Rect(0, 0, 128, 128);
        var rev = new AtomicLong(1);
        var width = new AtomicInteger(64);
        var height = new AtomicInteger(64);
        var producerCalls = new AtomicInteger();

        Gpu3dSurfaceProducer producer = (device, encoder, color, depth) -> {
            var gpu3d = encoder.queryCapability(Gpu3dCapability.class);
            assertNotNull(gpu3d);
            assertEquals(GpuTextureFormat.RGBA8_UNORM, color.format());
            assertEquals(GpuTextureFormat.DEPTH32_FLOAT, depth.format());
            assertEquals(color.width(), depth.width());
            assertEquals(color.height(), depth.height());
            gpu3d.begin3dPass(color, depth, GpuLoadOp.clear(Color.BLACK), true, 1f,
                    new GpuViewport(0, 0, color.width(), color.height()));
            gpu3d.end3dPass();
            producerCalls.incrementAndGet();
        };

        try (var renderer = new GpuRenderer(dev);
             var output = new MockTex(dev, new GpuTextureDescriptor(128, 128, GpuTextureFormat.RGBA8_UNORM,
                     GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask(), "Out"), false)) {
            var empty = GpuRenderResources.EMPTY;
            var resources = new GpuRenderResources(empty.images(), empty.glyphs(), empty.colors(),
                    _ -> new GpuExternalSurface.Rendered3d(width.get(), height.get(), rev.get(), producer));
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

    /// Minimal mock device advertising {@code supports3dDepthPass = true}.
    @NotNullByDefault
    private static final class Mock3dDevice implements GpuDevice {
        final QueueKey queue = new QueueKey(99, 0);
        final GpuCapabilities caps = new GpuCapabilities(GpuBackendKind.MOCK, 8192, false, true, "Mock3D", true);
        final List<String> order = new ArrayList<>();
        int liveTextures, liveBuffers;
        long fence;

        @Override public long deviceGeneration() { return queue.deviceGeneration(); }
        @Override public QueueKey primaryQueue() { return queue; }
        @Override public GpuCapabilities capabilities() { return caps; }
        @Override public GpuBuffer createBuffer(GpuBufferDescriptor d) { liveBuffers++; return new MockBuf(this, d); }
        @Override public GpuTexture createTexture(GpuTextureDescriptor d) { liveTextures++; return new MockTex(this, d, true); }
        @Override public GpuSwapchain createSwapchain(Surface s, int w, int h, FramePacingConfig p) { throw new UnsupportedOperationException(); }
        @Override public GpuCommandEncoder beginFrame() { return new MockEnc(this); }
        @Override public long submit(GpuCommandEncoder e) { return ++fence; }
        @Override public long completedFence() { return fence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}
    }

    @NotNullByDefault
    private static final class MockEnc implements GpuCommandEncoder, Gpu3dCapability {
        final Mock3dDevice dev;
        MockEnc(Mock3dDevice dev) { this.dev = dev; }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == Gpu3dCapability.class ? type.cast(this) : null;
        }
        @Override public void beginRenderPass(GpuTexture t, GpuLoadOp l, GpuViewport v) { dev.order.add("begin2d"); }
        @Override public void setScissor(int x, int y, int w, int h) {}
        @Override public void drawInstanced(GpuPipelineKind p, GpuBlendState b, GpuBuffer buf, int off, int n, int st,
                @Nullable GpuTexture t0, GpuFilterMode f0, @Nullable GpuTexture t1, GpuFilterMode f1,
                float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() { dev.order.add("end2d"); }
        @Override public void begin3dPass(GpuTexture c, GpuTexture d, GpuLoadOp l, boolean cd, float cv, GpuViewport v) { dev.order.add("begin3d"); }
        @Override public void set3dScissor(int x, int y, int w, int h) {}
        @Override public void drawMesh3d(Gpu3dPipelineKind p, GpuBlendState b, GpuDepthState ds, GpuCullMode cm, GpuTopology tp,
                GpuBuffer vb, int vo, int vc, @Nullable GpuBuffer ib, int io, int ic, GpuBuffer ub, int uo,
                @Nullable GpuTexture tex, GpuFilterMode f) {}
        @Override public void end3dPass() { dev.order.add("end3d"); }
        @Override public void close() {}
    }

    @NotNullByDefault
    private static final class MockTex implements GpuTexture {
        final Mock3dDevice dev;
        final GpuTextureDescriptor d;
        final boolean tracked;
        boolean closed;
        MockTex(Mock3dDevice dev, GpuTextureDescriptor d, boolean tracked) { this.dev = dev; this.d = d; this.tracked = tracked; }
        @Override public int width() { return d.width(); }
        @Override public int height() { return d.height(); }
        @Override public GpuTextureFormat format() { return d.format(); }
        @Override public int usageMask() { return d.usageMask(); }
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment p, int s) {}
        @Override public void close() { if (!closed) { closed = true; if (tracked) dev.liveTextures--; } }
    }

    @NotNullByDefault
    private static final class MockBuf implements GpuBuffer {
        final Mock3dDevice dev;
        final GpuBufferDescriptor d;
        boolean closed;
        MockBuf(Mock3dDevice dev, GpuBufferDescriptor d) { this.dev = dev; this.d = d; }
        @Override public long byteSize() { return d.byteSize(); }
        @Override public int usageMask() { return d.usageMask(); }
        @Override public void upload(MemorySegment s, long f, long t, long l) {}
        @Override public void close() { if (!closed) { closed = true; dev.liveBuffers--; } }
    }
}
