package org.glavo.oruto.scene3d.tests;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.GPU3DSceneRenderer;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.Thumbnail3DAtlas;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUPipelineKind;
import org.glavo.oruto.spi.gpu.GPUProgrammableDevice;
import org.glavo.oruto.spi.gpu.GPUProgrammableEncoder;
import org.glavo.oruto.spi.gpu.GPURenderPassDescriptor;
import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPURenderPipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUSampler;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.gpu.GPUViewport;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests verifying {@link Thumbnail3DAtlas} packs 16 tiles into one shared color+depth atlas
/// and one {@code RenderGraph} pass, skips static tiles, supports single-tile invalidation,
/// blits software fallback tiles, and frees all VRAM on {@code hibernate()}.
@NotNullByDefault
final class Thumbnail3DAtlasTest {
    /// Creates a distinct colored scene for thumbnail slot {@code index}.
    private static Scene3D createThumbnailScene(int index) {
        Color color = Color.srgb(
                ((index * 53) % 255) / 255f,
                ((index * 97) % 255) / 255f,
                ((index * 151) % 255) / 255f
        );
        Node3D node = Node3D.of(
                "thumb-" + index,
                Primitives3D.box(1f, 1f, 1f, color),
                Material3D.builder().baseColor(color).build(),
                Mat4.rotationY(index * 0.25f)
        );
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0.8f, 3.2f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 30f);
        return new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(node));
    }

    /// Verifies 16 dirty tiles share 1 color + 1 depth texture and execute in 1 single RenderGraph pass,
    /// unchanged frames render 0 tiles, marking 1 tile dirty re-renders only 1 tile, and hibernate() frees to 0 B.
    @Test
    void sharedAtlasSinglePassDirtyTrackingAndHibernate() {
        var device = new MockAtlasDevice();
        try (var renderer = new GPU3DSceneRenderer(device);
             var atlas = new Thumbnail3DAtlas(1024, 1024, 128)) {
            assertEquals(64, atlas.capacity());
            List<Thumbnail3DAtlas.Tile> tiles = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                Thumbnail3DAtlas.Tile tile = atlas.allocateTile();
                tile.setScene(createThumbnailScene(i));
                assertTrue(tile.isDirty());
                tiles.add(tile);
            }
            assertEquals(16, atlas.allocatedTileCount());

            // First pass renders all 16 dirty tiles into 1 shared color + 1 shared depth texture in 1 pass.
            try (var encoder = device.beginFrame()) {
                int rendered = atlas.renderDirtyTiles(device, encoder, renderer);
                assertEquals(16, rendered);
                device.submit(encoder);
            }
            assertEquals(2, atlas.liveAtlasTextureCount(), "Expected 1 shared color + 1 shared depth atlas texture");
            assertEquals(2, device.createdTextures.size());
            assertEquals(1024L * 1024L * 8L, atlas.allocatedVRAMBytes());
            assertEquals(16, device.scissorCallCount);

            RenderGraphStats stats = atlas.lastRenderGraphStats();
            assertEquals(1, stats.executedPasses());
            assertEquals(List.of("Thumbnail3DAtlasPass"), stats.passNames());

            // Second call with unchanged scenes renders 0 tiles and adds 0 passes.
            device.passLabels.clear();
            device.scissorCallCount = 0;
            try (var encoder = device.beginFrame()) {
                assertEquals(0, atlas.renderDirtyTiles(device, encoder, renderer));
                device.submit(encoder);
            }
            assertTrue(device.passLabels.isEmpty());
            assertEquals(0, device.scissorCallCount);

            // Marking exactly 1 tile dirty re-renders strictly that 1 tile.
            tiles.get(7).markDirty();
            try (var encoder = device.beginFrame()) {
                assertEquals(1, atlas.renderDirtyTiles(device, encoder, renderer));
                device.submit(encoder);
            }
            assertEquals(1, device.scissorCallCount);
            assertEquals(List.of("Thumbnail3DAtlasPass"), device.passLabels);

            // hibernate() releases shared GPU atlas textures down to 0 B VRAM and marks live tiles dirty.
            atlas.hibernate();
            assertEquals(0L, atlas.allocatedVRAMBytes());
            assertEquals(0, atlas.liveAtlasTextureCount());
            assertNull(atlas.colorAtlasTexture());
            assertNull(atlas.depthAtlasTexture());
            assertEquals(0, device.liveTextures.get());
            for (Thumbnail3DAtlas.Tile tile : tiles) {
                assertTrue(tile.isDirty(), "Live tiles must re-mark dirty on hibernate()");
            }
        }
        assertEquals(0, device.liveTextures.get());
    }

    /// Verifies software fallback blits only dirty tiles into the shared RGBA8 buffer.
    @Test
    void softwareFallbackBlitsOnlyDirtyTiles() {
        try (var atlas = new Thumbnail3DAtlas(64, 64, 32)) {
            var t0 = atlas.allocateTile();
            var t1 = atlas.allocateTile();
            t0.setScene(createThumbnailScene(1));
            t1.setScene(createThumbnailScene(2));

            var rasterizer = new Software3DRasterizer(1);
            assertEquals(2, atlas.renderDirtyTilesSoftware(rasterizer));
            assertEquals(0, atlas.renderDirtyTilesSoftware(rasterizer));
            assertEquals(64 * 64, atlas.softwareAtlasPixels().length);

            t1.markDirty();
            assertEquals(1, atlas.renderDirtyTilesSoftware(rasterizer));
        }
    }

    /// Minimal programmable mock GPU device recording atlas allocations, passes, and scissor calls.
    @NotNullByDefault
    private static final class MockAtlasDevice implements GPUDevice, GPUProgrammableDevice {
        /// Shared live texture counter.
        final AtomicInteger liveTextures = new AtomicInteger();
        /// All textures created during the test.
        final List<MockTexture> createdTextures = new ArrayList<>();
        /// Pass labels started via programmable encoder.
        final List<String> passLabels = new ArrayList<>();
        /// Count of scissor rectangle updates recorded.
        int scissorCallCount;
        /// Monotonic submitted fence value.
        private long fence;
        /// Mock queue identity.
        private final QueueKey queue = new QueueKey(1L, 0);

        @Override public long deviceGeneration() { return 1L; }
        @Override public QueueKey primaryQueue() { return queue; }

        @Override
        public GPUCapabilities capabilities() {
            return new GPUCapabilities(GPUBackendKind.VULKAN, 4096, false, true, "MockAtlasGPU",
                    true, true, false, false, 256, 4, 4);
        }

        @Override
        public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
            throw new UnsupportedOperationException();
        }

        @Override
        public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
            liveTextures.incrementAndGet();
            var tex = new MockTexture(descriptor.width(), descriptor.height(),
                    descriptor.format(), descriptor.usageMask(), liveTextures);
            createdTextures.add(tex);
            return tex;
        }

        @Override
        public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
            throw new UnsupportedOperationException();
        }

        @Override public GPUCommandEncoder beginFrame() { return new MockEncoder(this); }
        @Override public long submit(GPUCommandEncoder encoder) { return ++fence; }
        @Override public long completedFence() { return fence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            return type == GPUProgrammableDevice.class ? type.cast(this) : null;
        }

        @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) { throw new UnsupportedOperationException(); }
        @Override public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) { throw new UnsupportedOperationException(); }
    }

    /// Minimal programmable command encoder tracking pass labels and scissor updates.
    @NotNullByDefault
    private static final class MockEncoder implements GPUCommandEncoder, GPUProgrammableEncoder {
        /// Owning mock device.
        private final MockAtlasDevice device;

        /// Creates a mock encoder.
        MockEncoder(MockAtlasDevice device) {
            this.device = device;
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            return type == GPUProgrammableEncoder.class ? type.cast(this) : null;
        }

        @Override public void beginRenderPass(GPUTexture target, GPULoadOp loadOp, GPUViewport viewport) {}
        @Override public void setScissor(int x, int y, int width, int height) { device.scissorCallCount++; }
        @Override public void drawInstanced(GPUPipelineKind p, GPUBlendState b, GPUBuffer buf, int off, int count,
                                            int stride, @Nullable GPUTexture t0, GPUFilterMode f0,
                                            @Nullable GPUTexture t1, GPUFilterMode f1,
                                            float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() {}
        @Override public void close() {}

        @Override public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) { device.passLabels.add(descriptor.label()); }
        @Override public void setPipeline(GPURenderPipeline pipeline) {}
        @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {}
        @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {}
        @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {}
        @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {}
        @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {}
        @Override public void endProgrammableRenderPass() {}
        @Override public void memoryBarrier(GPUBarrierScope scope) {}
    }

    /// Minimal recording texture handle.
    @NotNullByDefault
    private static final class MockTexture implements GPUTexture {
        /// Width in pixels.
        private final int width;
        /// Height in pixels.
        private final int height;
        /// Texel format.
        private final GPUTextureFormat format;
        /// Usage bitmask.
        private final int usageMask;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a mock texture handle.
        MockTexture(int width, int height, GPUTextureFormat format, int usageMask, AtomicInteger live) {
            this.width = width;
            this.height = height;
            this.format = format;
            this.usageMask = usageMask;
            this.live = live;
        }

        @Override public int width() { return width; }
        @Override public int height() { return height; }
        @Override public GPUTextureFormat format() { return format; }
        @Override public int usageMask() { return usageMask; }
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment src, int rowStride) {}
        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }
}
