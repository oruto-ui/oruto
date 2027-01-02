package org.glavo.oruto.scene3d.tests;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.DirectionalLight3D;
import org.glavo.oruto.scene3d.Environment3D;
import org.glavo.oruto.scene3d.GPU3DSceneRenderer;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.HemisphereLight3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.PBRMaterial3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.ToneMapping3D;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUCompareOp;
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

/// Tests Slice 218 Wave 2 {@code RenderGraph}-scheduled PBR pipeline:
/// automatic {@code ShadowDepthPass} culling, {@code DEPTH_WRITE_TO_SHADER_READ} barriers,
/// {@code RGTransientPool} cleanup on {@code hibernate()}, compute IBL pass + CPU fallback,
/// and mixed legacy + PBR rendering.
@NotNullByDefault
class PBRRenderGraphTest {
    /// Creates a minimal PBR scene with optional directional shadow casting and environment.
    private static Scene3D createPBRScene(boolean castShadow, @Nullable Environment3D env) {
        Mesh3D sphere = Primitives3D.uvSphere(0.8f, 12, 8);
        Material3D pbrMat = PBRMaterial3D.metallic(Color.srgb(0.9f, 0.7f, 0.3f), 0.8f, 0.25f).toMaterial3D();
        MeshNode3D node = MeshNode3D.of("hero", sphere, pbrMat, Transform3D.IDENTITY);
        Group3D root = Group3D.of("root", List.of(node));

        LightRig3D lights = LightRig3D.builder()
                .addLight(new DirectionalLight3D(new Vec3(0.5f, 0.8f, 0.4f), Color.WHITE, 2.5f, castShadow))
                .hemisphere(LightRig3D.STUDIO_DEFAULT.hemisphere())
                .environment(env)
                .toneMapping(ToneMapping3D.NEUTRAL_KHR)
                .build();
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0.5f, 4f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);
        return Scene3D.ofGraph(cam, lights, Color.BLACK, root);
    }

    /// Verifies ShadowDepthPass is automatically culled with zero shadow map allocations when castShadow == false.
    @Test
    void cullsShadowDepthPassWhenCastShadowIsFalse() {
        var device = new RecordingPBRDevice(false);
        var color = new RecordingTexture("color", 128, 128, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), null);
        var depth = new RecordingTexture("depth", 128, 128, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(), null);

        Scene3D scene = createPBRScene(false, null);
        try (var renderer = new GPU3DSceneRenderer(device)) {
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            RenderGraphStats stats = renderer.lastRenderGraphStats();
            assertTrue(stats.culledPasses() >= 1,
                    "ShadowDepthPass must be culled when castShadow == false, got " + stats);
            assertFalse(stats.passNames().contains("ShadowDepthPass"),
                    "Live passNames must not include culled ShadowDepthPass: " + stats.passNames());
            assertTrue(stats.passNames().contains("PBROpaquePass"),
                    "Live passNames must include PBROpaquePass: " + stats.passNames());
            assertEquals(0, stats.transientTexturesRequested(),
                    "Culled shadow pass must request 0 transient textures");
            assertEquals(0, stats.physicalTexturesAllocated(),
                    "Culled shadow pass must allocate 0 physical transient textures");

            long shadowTexCount = device.createdTextures.stream()
                    .filter(t -> t.format() == GPUTextureFormat.DEPTH32_FLOAT
                            && t.width() == renderer.shadowMapSize())
                    .count();
            assertEquals(0L, shadowTexCount, "No DEPTH32_FLOAT shadow map texture may be allocated");
        }
        assertAllResourcesClosed(device);
    }

    /// Verifies ShadowDepthPass runs before PBROpaquePass, emits DEPTH_WRITE_TO_SHADER_READ barrier,
    /// binds SHADOW_PCF comparison sampler, reports accurate RenderGraphStats, and frees VRAM on hibernate().
    @Test
    void executesShadowDepthPassWithBarrierAndHibernateCleanup() {
        var device = new RecordingPBRDevice(false);
        var color = new RecordingTexture("color", 128, 128, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), null);
        var depth = new RecordingTexture("depth", 128, 128, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(), null);

        Scene3D scene = createPBRScene(true, null);
        try (var renderer = new GPU3DSceneRenderer(device)) {
            assertThrows(IllegalArgumentException.class, () -> renderer.setShadowMapSize(300));
            assertThrows(IllegalArgumentException.class, () -> renderer.setShadowMapSize(128));
            assertThrows(IllegalArgumentException.class, () -> renderer.setShadowMapSize(4096));
            renderer.setShadowMapSize(512);
            assertEquals(512, renderer.shadowMapSize());

            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            RenderGraphStats stats = renderer.lastRenderGraphStats();
            assertEquals(List.of("ShadowDepthPass", "PBROpaquePass"), stats.passNames());
            assertEquals(0, stats.culledPasses());
            assertEquals(1, stats.transientTexturesRequested());
            assertEquals(1, stats.physicalTexturesAllocated());
            assertFalse(stats.resourceEdges().isEmpty());

            int shadowIdx = device.events.indexOf("pass:ShadowDepthPass");
            int barrierIdx = device.events.indexOf("barrier:DEPTH_WRITE_TO_SHADER_READ");
            int opaqueIdx = device.events.indexOf("pass:PBROpaquePass");
            assertTrue(shadowIdx >= 0, "ShadowDepthPass must execute: " + device.events);
            assertTrue(barrierIdx > shadowIdx,
                    "DEPTH_WRITE_TO_SHADER_READ barrier must follow ShadowDepthPass: " + device.events);
            assertTrue(opaqueIdx > barrierIdx,
                    "PBROpaquePass must follow DEPTH_WRITE_TO_SHADER_READ barrier: " + device.events);

            boolean hasShadowMap = device.createdTextures.stream()
                    .anyMatch(t -> t.format() == GPUTextureFormat.DEPTH32_FLOAT
                            && t.width() == 512 && t.height() == 512
                            && (t.usageMask() & GPUTextureUsage.DEPTH_ATTACHMENT.mask()) != 0
                            && (t.usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0);
            assertTrue(hasShadowMap, "Transient 512x512 DEPTH32_FLOAT shadow map must be created");

            boolean hasComparisonSampler = device.createdSamplers.stream()
                    .anyMatch(s -> s.compareOp() == GPUCompareOp.LESS_EQUAL);
            assertTrue(hasComparisonSampler, "SHADOW_PCF comparison sampler must be created and bound");

            assertTrue(renderer.transientPool().liveTextureCount() > 0);
            assertTrue(renderer.transientPool().allocatedBytes() > 0L);

            renderer.hibernate();
            assertEquals(0, renderer.transientPool().liveTextureCount(),
                    "hibernate() must release all transient pooled textures");
            assertEquals(0L, renderer.transientPool().allocatedBytes(),
                    "hibernate() must drop transient pooled VRAM to 0 B");
        }
        assertAllResourcesClosed(device);
    }

    /// Verifies compute IBL pass executes once when supportsCompute() == true and emits COMPUTE_TO_GRAPHICS barrier.
    @Test
    void runsComputeIBLPassOnceAndEmitsComputeToGraphicsBarrier() {
        var device = new RecordingPBRDevice(true);
        var color = new RecordingTexture("color", 128, 128, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask(), null);
        var depth = new RecordingTexture("depth", 128, 128, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(), null);

        Scene3D scene = createPBRScene(false, Environment3D.studio());
        try (var renderer = new GPU3DSceneRenderer(device)) {
            // Frame 1: compute pass runs to populate the 256x128 octahedral atlas.
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            RenderGraphStats stats1 = renderer.lastRenderGraphStats();
            assertTrue(stats1.passNames().contains("IBLPrefilterComputePass"),
                    "Frame 1 must execute IBLPrefilterComputePass: " + stats1.passNames());
            int csIdx = device.events.indexOf("compute:IBLPrefilterComputePass");
            int barrierIdx = device.events.indexOf("barrier:COMPUTE_TO_GRAPHICS");
            int opaqueIdx = device.events.indexOf("pass:PBROpaquePass");
            assertTrue(csIdx >= 0, "Compute IBL pass must run: " + device.events);
            assertTrue(barrierIdx > csIdx,
                    "COMPUTE_TO_GRAPHICS barrier must follow compute pass: " + device.events);
            assertTrue(opaqueIdx > barrierIdx,
                    "PBROpaquePass must follow COMPUTE_TO_GRAPHICS barrier: " + device.events);
            assertEquals(1, device.computeDispatches.size());
            assertEquals(List.of(256 / 8, 128 / 8, 1), device.computeDispatches.getFirst());

            // Frame 2: cached compute atlas is reused with zero extra dispatches.
            device.events.clear();
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            assertFalse(renderer.lastRenderGraphStats().passNames().contains("IBLPrefilterComputePass"),
                    "Frame 2 must reuse cached GPU IBL atlas without re-dispatching");
            assertEquals(1, device.computeDispatches.size());
        }
        assertAllResourcesClosed(device);
    }

    /// Verifies CPU Environment3D.octahedralAtlas() upload fallback when supportsCompute() == false.
    @Test
    void fallsBackToCPUIblAtlasWhenComputeUnsupported() {
        var device = new RecordingPBRDevice(false);
        var color = new RecordingTexture("color", 128, 128, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask(), null);
        var depth = new RecordingTexture("depth", 128, 128, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(), null);

        Scene3D scene = createPBRScene(false, Environment3D.studio());
        try (var renderer = new GPU3DSceneRenderer(device)) {
            assertDoesNotThrow(() -> {
                try (var encoder = device.beginFrame()) {
                    renderer.render(scene, encoder, color, depth);
                    device.submit(encoder);
                }
            });
            assertTrue(device.computeDispatches.isEmpty(), "No compute dispatch when supportsCompute == false");
            assertFalse(renderer.lastRenderGraphStats().passNames().contains("IBLPrefilterComputePass"));
            boolean uploadedAtlas = device.createdTextures.stream()
                    .anyMatch(t -> t.width() == Environment3D.ATLAS_WIDTH
                            && t.height() == Environment3D.ATLAS_HEIGHT
                            && t.uploadCount > 0);
            assertTrue(uploadedAtlas, "CPU octahedral atlas must be uploaded as fallback");
        }
        assertAllResourcesClosed(device);
    }

    /// Verifies mixed PBR and legacy Blinn-Phong draws coexist in the same frame cleanly.
    @Test
    void rendersMixedLegacyAndPBRDrawsInSingleFrame() {
        var device = new RecordingPBRDevice(false);
        var color = new RecordingTexture("color", 128, 128, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask(), null);
        var depth = new RecordingTexture("depth", 128, 128, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(), null);

        Mesh3D cube = Primitives3D.cube(0.5f);
        MeshNode3D pbrNode = MeshNode3D.of("pbr", cube,
                PBRMaterial3D.dielectric(Color.WHITE, 0.4f).toMaterial3D(),
                Transform3D.ofTranslation(new Vec3(-1f, 0f, 0f)));
        MeshNode3D legacyNode = MeshNode3D.of("legacy", cube,
                Material3D.DEFAULT_LIT,
                Transform3D.ofTranslation(new Vec3(1f, 0f, 0f)));
        Scene3D scene = Scene3D.ofGraph(
                new PerspectiveCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 0.8f, 0.1f, 50f),
                LightRig3D.STUDIO_DEFAULT, Color.BLACK,
                Group3D.of("root", List.of(pbrNode, legacyNode)));

        try (var renderer = new GPU3DSceneRenderer(device)) {
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            assertTrue(device.usedVertexShaders.contains(Oruto3DShaders.VS_PBR));
            assertTrue(device.usedVertexShaders.contains(Oruto3DShaders.VS_LIT));
        }
        assertAllResourcesClosed(device);
    }

    /// Asserts every created GPU handle was cleanly closed.
    private static void assertAllResourcesClosed(RecordingPBRDevice device) {
        assertEquals(0, device.liveBuffers.get(), "Leaked buffers");
        assertEquals(0, device.liveTextures.get(), "Leaked textures");
        assertEquals(0, device.livePipelines.get(), "Leaked render pipelines");
        assertEquals(0, device.liveComputePipelines.get(), "Leaked compute pipelines");
        assertEquals(0, device.liveBindGroups.get(), "Leaked bind groups");
        assertEquals(0, device.liveLayouts.get(), "Leaked bind group layouts");
        assertEquals(0, device.liveSamplers.get(), "Leaked samplers");
    }

    /// Recording mock GPU device supporting programmable graphics and optional compute.
    @NotNullByDefault
    private static final class RecordingPBRDevice implements GPUDevice, GPUProgrammableDevice {
        /// Compute support flag.
        private final boolean compute;
        /// Primary queue key.
        private final QueueKey queue = new QueueKey(1L, 0);
        /// Device capabilities.
        private final GPUCapabilities caps;
        /// Live resource counters.
        final AtomicInteger liveBuffers = new AtomicInteger();
        final AtomicInteger liveTextures = new AtomicInteger();
        final AtomicInteger livePipelines = new AtomicInteger();
        final AtomicInteger liveComputePipelines = new AtomicInteger();
        final AtomicInteger liveBindGroups = new AtomicInteger();
        final AtomicInteger liveLayouts = new AtomicInteger();
        final AtomicInteger liveSamplers = new AtomicInteger();
        /// Chronological log of passes, compute passes, and barriers.
        final List<String> events = new ArrayList<>();
        /// All textures created on this device.
        final List<RecordingTexture> createdTextures = new ArrayList<>();
        /// All sampler descriptors created on this device.
        final List<GPUSamplerDescriptor> createdSamplers = new ArrayList<>();
        /// Recorded compute dispatch dimensions.
        final List<List<Integer>> computeDispatches = new ArrayList<>();
        /// Entry points of vertex shaders bound in draw calls.
        final List<String> usedVertexShaders = new ArrayList<>();
        /// Submitted fence value.
        private long fence;

        /// Creates a recording mock device.
        RecordingPBRDevice(boolean compute) {
            this.compute = compute;
            this.caps = new GPUCapabilities(
                    GPUBackendKind.VULKAN, 8192, false, true, "MockPBRDevice",
                    true, true, compute, false, 256, 4, 4);
        }

        @Override public long deviceGeneration() { return 1L; }
        @Override public QueueKey primaryQueue() { return queue; }
        @Override public GPUCapabilities capabilities() { return caps; }
        @Override public long completedFence() { return fence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}

        @Override
        public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
            liveBuffers.incrementAndGet();
            return new RecordingBuffer(descriptor.byteSize(), descriptor.usageMask(), liveBuffers);
        }

        @Override
        public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
            liveTextures.incrementAndGet();
            var tex = new RecordingTexture(descriptor.label(), descriptor.width(), descriptor.height(),
                    descriptor.format(), descriptor.usageMask(), liveTextures);
            createdTextures.add(tex);
            return tex;
        }

        @Override
        public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
            throw new UnsupportedOperationException();
        }

        @Override
        public GPUCommandEncoder beginFrame() {
            return new RecordingPBREncoder(this);
        }

        @Override
        public long submit(GPUCommandEncoder encoder) {
            return ++fence;
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            return type == GPUProgrammableDevice.class ? type.cast(this) : null;
        }

        @Override
        public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
            liveSamplers.incrementAndGet();
            createdSamplers.add(descriptor);
            return new RecordingSampler(descriptor, liveSamplers);
        }

        @Override
        public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
            liveLayouts.incrementAndGet();
            return new RecordingLayout(descriptor, liveLayouts);
        }

        @Override
        public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) {
            liveBindGroups.incrementAndGet();
            return new RecordingBindGroup(descriptor, liveBindGroups);
        }

        @Override
        public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) {
            livePipelines.incrementAndGet();
            return new RecordingPipeline(descriptor, livePipelines);
        }

        @Override
        public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
            if (!compute) {
                throw new UnsupportedOperationException("Compute disabled on mock device");
            }
            liveComputePipelines.incrementAndGet();
            return new RecordingComputePipeline(descriptor, liveComputePipelines);
        }
    }

    /// Recording encoder capturing pass ordering, barriers, pipelines, and compute dispatches.
    @NotNullByDefault
    private static final class RecordingPBREncoder implements GPUCommandEncoder, GPUProgrammableEncoder {
        /// Owning mock device.
        private final RecordingPBRDevice device;
        /// Currently bound graphics pipeline.
        private @Nullable GPURenderPipeline activePipeline;

        /// Creates a recording encoder.
        RecordingPBREncoder(RecordingPBRDevice device) {
            this.device = device;
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            return type == GPUProgrammableEncoder.class ? type.cast(this) : null;
        }

        @Override public void beginRenderPass(GPUTexture target, GPULoadOp loadOp, GPUViewport viewport) {}
        @Override public void setScissor(int x, int y, int width, int height) {}
        @Override public void drawInstanced(GPUPipelineKind p, GPUBlendState b, GPUBuffer buf,
                                            int off, int count, int stride, @Nullable GPUTexture t0, GPUFilterMode f0,
                                            @Nullable GPUTexture t1, GPUFilterMode f1,
                                            float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() {}
        @Override public void close() {}

        @Override
        public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
            device.events.add("pass:" + descriptor.label());
        }

        @Override
        public void setPipeline(GPURenderPipeline pipeline) {
            this.activePipeline = pipeline;
            device.usedVertexShaders.add(pipeline.descriptor().vertexShader().entryPoint());
        }

        @Override public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {}
        @Override public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {}
        @Override public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {}
        @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {}

        @Override
        public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {
            Objects.requireNonNull(activePipeline);
        }

        @Override public void endProgrammableRenderPass() {}

        @Override
        public void beginComputePass(String label) {
            device.events.add("compute:" + label);
        }

        @Override public void setComputePipeline(GPUComputePipeline pipeline) {}
        @Override public void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {}

        @Override
        public void dispatchWorkgroups(int x, int y, int z) {
            device.computeDispatches.add(List.of(x, y, z));
        }

        @Override public void endComputePass() {}

        @Override
        public void memoryBarrier(GPUBarrierScope scope) {
            device.events.add("barrier:" + scope.name());
        }
    }

    /// Recording buffer handle.
    @NotNullByDefault
    private static final class RecordingBuffer implements GPUBuffer {
        /// Storage byte size.
        private final long byteSize;
        /// Usage mask.
        private final int usageMask;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording buffer.
        RecordingBuffer(long byteSize, int usageMask, AtomicInteger live) {
            this.byteSize = byteSize;
            this.usageMask = usageMask;
            this.live = live;
        }

        @Override public long byteSize() { return byteSize; }
        @Override public int usageMask() { return usageMask; }
        @Override public void upload(MemorySegment src, long srcOffset, long dstOffset, long length) {}
        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording texture handle.
    @NotNullByDefault
    private static final class RecordingTexture implements GPUTexture {
        /// Debug label.
        final String label;
        /// Dimensions.
        private final int width;
        private final int height;
        /// Format.
        private final GPUTextureFormat format;
        /// Usage mask.
        private final int usageMask;
        /// Optional live counter.
        private final @Nullable AtomicInteger live;
        /// Upload count.
        int uploadCount;
        /// Close guard.
        private boolean closed;

        /// Creates a recording texture.
        RecordingTexture(String label, int width, int height, GPUTextureFormat format,
                         int usageMask, @Nullable AtomicInteger live) {
            this.label = label;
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

        @Override
        public void uploadRegion(int x, int y, int w, int h, MemorySegment src, int rowStride) {
            uploadCount++;
        }

        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                if (live != null) live.decrementAndGet();
            }
        }
    }

    /// Recording sampler handle.
    @NotNullByDefault
    private static final class RecordingSampler implements GPUSampler {
        /// Descriptor.
        private final GPUSamplerDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording sampler.
        RecordingSampler(GPUSamplerDescriptor descriptor, AtomicInteger live) {
            this.descriptor = descriptor;
            this.live = live;
        }

        @Override public GPUSamplerDescriptor descriptor() { return descriptor; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording bind-group layout handle.
    @NotNullByDefault
    private static final class RecordingLayout implements GPUBindGroupLayout {
        /// Descriptor.
        private final GPUBindGroupLayoutDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording layout.
        RecordingLayout(GPUBindGroupLayoutDescriptor descriptor, AtomicInteger live) {
            this.descriptor = descriptor;
            this.live = live;
        }

        @Override public GPUBindGroupLayoutDescriptor descriptor() { return descriptor; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording bind-group handle.
    @NotNullByDefault
    private static final class RecordingBindGroup implements GPUBindGroup {
        /// Descriptor.
        private final GPUBindGroupDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording bind group.
        RecordingBindGroup(GPUBindGroupDescriptor descriptor, AtomicInteger live) {
            this.descriptor = descriptor;
            this.live = live;
        }

        @Override public GPUBindGroupDescriptor descriptor() { return descriptor; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording graphics pipeline handle.
    @NotNullByDefault
    private static final class RecordingPipeline implements GPURenderPipeline {
        /// Descriptor.
        private final GPURenderPipelineDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording pipeline.
        RecordingPipeline(GPURenderPipelineDescriptor descriptor, AtomicInteger live) {
            this.descriptor = descriptor;
            this.live = live;
        }

        @Override public GPURenderPipelineDescriptor descriptor() { return descriptor; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording compute pipeline handle.
    @NotNullByDefault
    private static final class RecordingComputePipeline implements GPUComputePipeline {
        /// Descriptor.
        private final GPUComputePipelineDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a recording compute pipeline.
        RecordingComputePipeline(GPUComputePipelineDescriptor descriptor, AtomicInteger live) {
            this.descriptor = descriptor;
            this.live = live;
        }

        @Override public GPUComputePipelineDescriptor descriptor() { return descriptor; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }
}
