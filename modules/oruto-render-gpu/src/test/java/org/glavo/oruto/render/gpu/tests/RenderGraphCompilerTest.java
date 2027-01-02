package org.glavo.oruto.render.gpu.tests;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.render.gpu.graph.RGBufferDesc;
import org.glavo.oruto.render.gpu.graph.RGBufferHandle;
import org.glavo.oruto.render.gpu.graph.RGPassBuilder;
import org.glavo.oruto.render.gpu.graph.RGPassContext;
import org.glavo.oruto.render.gpu.graph.RGResourceState;
import org.glavo.oruto.render.gpu.graph.RGTextureDesc;
import org.glavo.oruto.render.gpu.graph.RGTextureHandle;
import org.glavo.oruto.render.gpu.graph.RGTransientPool;
import org.glavo.oruto.render.gpu.graph.RenderGraph;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUProgrammableEncoder;
import org.glavo.oruto.spi.gpu.GPURenderPassDescriptor;
import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.gpu.GPUViewport;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies dead-pass culling, transient VRAM aliasing, automatic barrier insertion,
/// zero steady-state allocations, and hibernation cleanup in {@link RenderGraph}.
@NotNullByDefault
class RenderGraphCompilerTest {
    /// Usage flags for color render target textures that are also sampled.
    private static final int RT_SAMPLED =
            GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask();
    /// Usage flags for depth attachment textures that are also sampled.
    private static final int DEPTH_SAMPLED =
            GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask();

    /// Test command encoder recording emitted {@link GPUBarrierScope} transitions in order.
    @NotNullByDefault
    private static final class BarrierRecordingEncoder implements GPUCommandEncoder, GPUProgrammableEncoder {
        /// Ordered barrier scopes emitted during graph execution.
        final List<GPUBarrierScope> barriers = new ArrayList<>();

        @Override
        public <C> @Nullable C queryCapability(Class<C> type) {
            return type == GPUProgrammableEncoder.class ? type.cast(this) : null;
        }

        @Override
        public void memoryBarrier(GPUBarrierScope scope) {
            barriers.add(scope);
        }

        @Override public void beginRenderPass(GPUTexture target, GPULoadOp loadOp, GPUViewport viewport) {}
        @Override public void setScissor(int x, int y, int width, int height) {}
        @Override public void drawInstanced(org.glavo.oruto.spi.gpu.GPUPipelineKind pipeline,
                org.glavo.oruto.spi.gpu.GPUBlendState blendState, GPUBuffer instanceBuffer,
                int instanceOffsetBytes, int instanceCount, int instanceStrideBytes,
                @Nullable GPUTexture texture0, org.glavo.oruto.spi.gpu.GPUFilterMode filter0,
                @Nullable GPUTexture texture1, org.glavo.oruto.spi.gpu.GPUFilterMode filter1,
                float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() {}
        @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {}
        @Override public void setPipeline(GPURenderPipeline pipeline) {}
        @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {}
        @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {}
        @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {}
        @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {}
        @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {}
        @Override public void endProgrammableRenderPass() {}
        @Override public void close() {}
    }

    /// Unreachable passes and their transient textures are pruned before allocation or execution.
    @Test
    void cullsDeadPassesAndSkipsUnusedTransients() {
        try (var device = new RecordingGPUDevice(); var graph = new RenderGraph(device)) {
            var backbuffer = device.target(256, 256);
            var deadCount = new AtomicInteger();
            var liveCount = new AtomicInteger();
            var desc = new RGTextureDesc(128, 128, GPUTextureFormat.RGBA8_UNORM, RT_SAMPLED, "Scratch");

            var deadTex = graph.createTransientTexture(desc);
            var bb = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);

            graph.addRasterPass("DeadShadow",
                    b -> b.writeColorTarget(deadTex, GPULoadOp.clear(Color.BLACK)),
                    (_, _) -> deadCount.incrementAndGet());
            graph.addRasterPass("MainComposite",
                    b -> b.writeColorTarget(bb, GPULoadOp.clear(Color.WHITE)),
                    (_, _) -> liveCount.incrementAndGet());

            graph.compileAndExecute(device, new BarrierRecordingEncoder());

            assertEquals(0, deadCount.get());
            assertEquals(1, liveCount.get());
            assertEquals(0, device.textures);
            assertEquals(0, graph.transientPool().liveTextureCount());

            RenderGraphStats stats = graph.lastStats();
            assertEquals(2, stats.totalPasses());
            assertEquals(1, stats.culledPasses());
            assertEquals(1, stats.executedPasses());
            assertEquals(0, stats.transientTexturesRequested());
            assertEquals(0, stats.physicalTexturesAllocated());
            assertEquals(List.of("MainComposite"), stats.passNames());
        }
    }

    /// Three sequential non-overlapping transient lifetimes alias onto a single physical texture.
    @Test
    void aliasesNonOverlappingTransientTexturesToOnePhysicalAllocation() {
        try (var device = new RecordingGPUDevice(); var graph = new RenderGraph(device)) {
            var backbuffer = device.target(256, 256);
            var desc = new RGTextureDesc(256, 256, GPUTextureFormat.RGBA8_UNORM, RT_SAMPLED, "BlurScratch");
            var t0 = graph.createTransientTexture(desc);
            var t1 = graph.createTransientTexture(desc);
            var t2 = graph.createTransientTexture(desc);
            var bb = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);

            var resolved = new GPUTexture[3];
            graph.addRasterPass("Blur0Write",
                    b -> b.writeColorTarget(t0, GPULoadOp.clear(Color.TRANSPARENT)),
                    (ctx, _) -> resolved[0] = ctx.texture(t0));
            graph.addRasterPass("Blur0Read",
                    b -> b.readTexture(t0).writeColorTarget(bb, GPULoadOp.clear(Color.BLACK)),
                    (_, _) -> {});
            graph.addRasterPass("Blur1Write",
                    b -> b.writeColorTarget(t1, GPULoadOp.clear(Color.TRANSPARENT)),
                    (ctx, _) -> resolved[1] = ctx.texture(t1));
            graph.addRasterPass("Blur1Read",
                    b -> b.readTexture(t1).writeColorTarget(bb, GPULoadOp.load()),
                    (_, _) -> {});
            graph.addRasterPass("Blur2Write",
                    b -> b.writeColorTarget(t2, GPULoadOp.clear(Color.TRANSPARENT)),
                    (ctx, _) -> resolved[2] = ctx.texture(t2));
            graph.addRasterPass("Blur2Read",
                    b -> b.readTexture(t2).writeColorTarget(bb, GPULoadOp.load()),
                    (_, _) -> {});

            graph.compileAndExecute(device, new BarrierRecordingEncoder());

            assertNotNull(resolved[0]);
            assertSame(resolved[0], resolved[1]);
            assertSame(resolved[0], resolved[2]);
            assertEquals(1, device.textures);

            RenderGraphStats stats = graph.lastStats();
            assertEquals(6, stats.totalPasses());
            assertEquals(0, stats.culledPasses());
            assertEquals(3, stats.transientTexturesRequested());
            assertEquals(1, stats.physicalTexturesAllocated());
            assertEquals(2L * desc.estimatedByteSize(), stats.vramSavedBytes());
            assertTrue(stats.vramSavedBytes() > 0L);

            graph.hibernate();
            assertEquals(0L, graph.transientPool().allocatedBytes());
            assertEquals(0, graph.transientPool().liveTextureCount());
            assertEquals(0, device.textures);
        }
    }

    /// Overlapping transient lifetimes require distinct physical allocations.
    @Test
    void allocatesDistinctTexturesForOverlappingLifetimes() {
        try (var device = new RecordingGPUDevice(); var graph = new RenderGraph(device)) {
            var backbuffer = device.target(256, 256);
            var desc = new RGTextureDesc(256, 256, GPUTextureFormat.RGBA8_UNORM, RT_SAMPLED, "Overlap");
            var t0 = graph.createTransientTexture(desc);
            var t1 = graph.createTransientTexture(desc);
            var bb = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);

            var resolved = new GPUTexture[2];
            graph.addRasterPass("WriteA",
                    b -> b.writeColorTarget(t0, GPULoadOp.clear(Color.BLACK)),
                    (ctx, _) -> resolved[0] = ctx.texture(t0));
            graph.addRasterPass("WriteB",
                    b -> b.writeColorTarget(t1, GPULoadOp.clear(Color.BLACK)),
                    (ctx, _) -> resolved[1] = ctx.texture(t1));
            graph.addRasterPass("Combine",
                    b -> b.readTexture(t0).readTexture(t1).writeColorTarget(bb, GPULoadOp.clear(Color.WHITE)),
                    (_, _) -> {});

            graph.compileAndExecute(device, new BarrierRecordingEncoder());

            assertNotSame(resolved[0], resolved[1]);
            assertEquals(2, device.textures);
            assertEquals(2, graph.lastStats().transientTexturesRequested());
            assertEquals(2, graph.lastStats().physicalTexturesAllocated());
            assertEquals(0L, graph.lastStats().vramSavedBytes());
        }
    }

    /// Derives compute, depth, and render-target memory barriers automatically between passes.
    @Test
    void emitsAutomaticResourceBarriers() {
        try (var device = new RecordingGPUDevice(); var graph = new RenderGraph(device)) {
            var backbuffer = device.target(128, 128);
            var ssboDesc = new RGBufferDesc(256, GPUBufferUsage.STORAGE.mask(), false, "Particles");
            var depthDesc = new RGTextureDesc(128, 128, GPUTextureFormat.DEPTH32_FLOAT, DEPTH_SAMPLED, "Depth");
            var colorDesc = new RGTextureDesc(128, 128, GPUTextureFormat.RGBA8_UNORM, RT_SAMPLED, "SceneColor");

            var ssbo = graph.createTransientBuffer(ssboDesc);
            var depth = graph.createTransientTexture(depthDesc);
            var color = graph.createTransientTexture(colorDesc);
            var bb = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);

            graph.addComputePass("ComputeInit",
                    b -> b.writeStorageBuffer(ssbo),
                    (_, _) -> {});
            graph.addComputePass("ComputeStep",
                    b -> b.readBuffer(ssbo).writeStorageBuffer(ssbo),
                    (_, _) -> {});
            graph.addRasterPass("DepthPrepass",
                    b -> b.writeDepthTarget(depth, GPULoadOp.clear(Color.BLACK), 1.0f),
                    (_, _) -> {});
            graph.addRasterPass("ScenePass",
                    b -> b.readBuffer(ssbo).readTexture(depth)
                            .writeColorTarget(color, GPULoadOp.clear(Color.BLACK)),
                    (_, _) -> {});
            graph.addRasterPass("Composite",
                    b -> b.readTexture(color).writeColorTarget(bb, GPULoadOp.clear(Color.BLACK)),
                    (_, _) -> {});

            var encoder = new BarrierRecordingEncoder();
            graph.compileAndExecute(device, encoder);

            assertEquals(List.of(
                    GPUBarrierScope.COMPUTE_TO_COMPUTE,
                    GPUBarrierScope.COMPUTE_TO_GRAPHICS,
                    GPUBarrierScope.DEPTH_WRITE_TO_SHADER_READ,
                    GPUBarrierScope.RENDER_TARGET_TO_SHADER_READ
            ), encoder.barriers);
        }
    }

    /// Steady-state frames allocate zero bytes across 100 repeated resets, compiles, executions, and stats reads.
    @Test
    void steadyStateZeroAllocations() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }

        try (var device = new RecordingGPUDevice(); var graph = new RenderGraph(device)) {
            var backbuffer = device.target(256, 256);
            var desc = new RGTextureDesc(256, 256, GPUTextureFormat.RGBA8_UNORM, RT_SAMPLED, "Scratch");
            var encoder = new BarrierRecordingEncoder();

            // Pre-allocated reusable handles holder, load ops, and callbacks matching real frame-loop usage.
            var clearBlack = GPULoadOp.clear(Color.BLACK);
            var clearWhite = GPULoadOp.clear(Color.WHITE);
            var frameState = new Object() {
                @Nullable RGTextureHandle scratch;
                @Nullable RGTextureHandle target;
            };
            Consumer<RGPassBuilder> writeScratch = b -> b.writeColorTarget(frameState.scratch, clearBlack);
            Consumer<RGPassBuilder> compose = b -> b.readTexture(frameState.scratch)
                    .writeColorTarget(frameState.target, clearWhite);
            BiConsumer<RGPassContext, GPUCommandEncoder> noop = (_, _) -> {};

            // Warm up graph arrays, pool entries, cached handles, and cached stats snapshot.
            for (int i = 0; i < 1200; i++) {
                encoder.barriers.clear();
                graph.reset();
                frameState.scratch = graph.createTransientTexture(desc);
                frameState.target = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);
                graph.addRasterPass("Scratch", writeScratch, noop);
                graph.addRasterPass("Compose", compose, noop);
                graph.compileAndExecute(device, encoder);
                graph.endFrame(i + 1L);
                assertNotNull(graph.lastStats());
            }

            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < 100; i++) {
                encoder.barriers.clear();
                graph.reset();
                frameState.scratch = graph.createTransientTexture(desc);
                frameState.target = graph.importTexture(backbuffer, RGResourceState.UNDEFINED, RGResourceState.PRESENT);
                graph.addRasterPass("Scratch", writeScratch, noop);
                graph.addRasterPass("Compose", compose, noop);
                graph.compileAndExecute(device, encoder);
                graph.endFrame(1201L + i);
                var stats = graph.lastStats();
                assertEquals(2, stats.executedPasses());
            }
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            assertEquals(0L, allocated);
        }
    }

    /// Verifies {@link RGTransientPool#hibernate()} frees all pooled resources and {@link GPURenderer}
    /// exposes live render-graph statistics for 2D scenes with optical glass blur passes.
    @Test
    void gpuRendererReportsRenderGraphStatsAndHibernatesPool() {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 200, 150), Brush.solid(Color.srgb8(30, 60, 120, 255)));
            c.drawOpticalGlass(RoundedRect.of(20, 20, 120, 80, 12),
                    OpticalGlassSpec.liquid(4, 2, 1, 0.2f, Color.WHITE));
        });
        var scene = Scene.of(1, new Size(256, 256), 1, Color.BLACK, new DisplayListNode(1, org.glavo.oruto.base.geometry.Point.ZERO, list));
        try (var device = new RecordingGPUDevice(); var renderer = new GPURenderer(device)) {
            var target = device.target(256, 256);
            renderer.renderToTexture(scene, target, GPURenderResources.EMPTY, null);

            RenderGraphStats stats = renderer.lastRenderGraphStats();
            assertTrue(stats.totalPasses() >= 2);
            assertEquals(stats.totalPasses(), stats.executedPasses());
            assertEquals(0, stats.culledPasses());
            assertTrue(stats.transientTexturesRequested() >= 1);
            assertTrue(stats.physicalTexturesAllocated() >= 1);
            assertTrue(stats.passNames().contains("MainScene"));
            assertNotNull(renderer.frameRenderGraph());
            assertSame(renderer.frameRenderGraph().transientPool(), renderer.transientPool());

            renderer.hibernate();
            assertEquals(0L, renderer.transientPool().allocatedBytes());
            assertEquals(0, renderer.transientPool().liveTextureCount());
            assertEquals(0, device.textures);
            assertEquals(0, device.buffers);
        }
    }
}
