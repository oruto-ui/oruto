package org.glavo.oruto.scene3d.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.GPU3DSceneRenderer;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InstanceBuffer3D;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPU3DCapability;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.glavo.oruto.spi.gpu.GPUCapabilities;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPULoadOp;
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
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.glavo.oruto.spi.gpu.GPUViewport;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Slice 216 Wave 2A: programmable RHI hardware instancing, {@code MappableRingBuffer} rotation,
/// {@code MeshSortState} translucent index buffer updates, {@code Software3DRasterizer} instanced tint parity,
/// and legacy {@code GPU3DCapability} fallback.
@NotNullByDefault
class InstancedMesh3DTest {
    /// Verifies 10,000 instances render in a single programmable drawIndexed call with exact 80-byte instance data,
    /// zero re-upload on frame 2, ring slice rotation, and leak-free cleanup.
    @Test
    void hardwareInstancingRendersTenThousandInstancesInSingleDraw() {
        int instanceCount = 10_000;
        var builder = InstanceBuffer3D.builder(instanceCount);
        for (int i = 0; i < instanceCount; i++) {
            float x = (i % 100 - 50) * 0.25f;
            float y = ((i / 100) - 50) * 0.25f;
            float r = (i % 256) / 255f;
            float g = ((i / 100) % 100) / 99f;
            float b = 1f - r;
            builder.add(Mat4.translation(x, y, -2f), Color.srgb(r, g, b, 1f));
        }
        InstanceBuffer3D instances = builder.build();
        Mesh3D cube = Primitives3D.cube(0.15f);
        InstancedMeshNode3D instNode = InstancedMeshNode3D.of("grid", cube, Material3D.DEFAULT_LIT, instances);
        Group3D root = Group3D.of("root", List.of(instNode));
        PerspectiveCamera camera = new PerspectiveCamera(
                new Vec3(0f, 0f, 40f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(60.0), 0.1f, 200f);
        Scene3D scene = Scene3D.ofGraph(camera, LightRig3D.STUDIO_DEFAULT, Color.BLACK, root);

        var device = new RecordingGPUDevice(true);
        var color = new RecordingGPUTexture("color", 256, 256, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask());
        var depth = new RecordingGPUTexture("depth", 256, 256, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask());

        try (var renderer = new GPU3DSceneRenderer(device)) {
            // Frame 1
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            assertEquals(1, device.programmablePassCount, "Must begin exactly one programmable render pass");
            assertEquals(0, device.legacyPassCount, "Legacy GPU3DCapability must not be used");
            assertEquals(1, device.recordedDraws.size(), "10,000 instances must emit exactly one drawIndexed call");

            RecordedDraw draw1 = device.recordedDraws.getFirst();
            assertEquals(cube.indexCount(), draw1.indexCount());
            assertEquals(instanceCount, draw1.instanceCount());
            assertEquals(0, draw1.firstIndex());
            assertEquals(0, draw1.baseVertex());
            assertEquals(0, draw1.firstInstance());

            GPURenderPipelineDescriptor pipeDesc = draw1.pipeline().descriptor();
            assertEquals(Oruto3DShaders.VS_LIT_INSTANCED, pipeDesc.vertexShader().entryPoint());
            assertEquals(Oruto3DShaders.FS_LIT, Objects.requireNonNull(pipeDesc.fragmentShader()).entryPoint());
            assertEquals(2, pipeDesc.vertexLayouts().size());
            assertEquals(64, pipeDesc.vertexLayouts().get(0).strideBytes());
            assertEquals(GPUVertexStepMode.VERTEX, pipeDesc.vertexLayouts().get(0).stepMode());
            assertEquals(80, pipeDesc.vertexLayouts().get(1).strideBytes());
            assertEquals(GPUVertexStepMode.INSTANCE, pipeDesc.vertexLayouts().get(1).stepMode());

            RecordingGPUBuffer instBuf = Objects.requireNonNull(draw1.slot1Buffer());
            assertEquals((long) instanceCount * InstanceBuffer3D.INSTANCE_STRIDE_BYTES, instBuf.byteSize());
            assertEquals(1, instBuf.uploadCount, "Instance buffer must be uploaded once on frame 1");
            assertTrue((instBuf.usageMask() & GPUBufferUsage.INSTANCE.mask()) != 0);
            assertTrue((instBuf.usageMask() & GPUBufferUsage.VERTEX.mask()) != 0);

            byte[] expectedPacked = new byte[Math.toIntExact(instances.packedByteSize())];
            instances.writePacked80(MemorySegment.ofArray(expectedPacked), 0L);
            assertEquals(-1L, MemorySegment.ofArray(expectedPacked).mismatch(instBuf.data),
                    "Uploaded instance buffer must match InstanceBuffer3D.writePacked80 byte-for-byte");

            // Confirm mvp0..mvp3 holds VP (not VP * model) and uniform offset is 256-byte aligned.
            assertEquals(0, draw1.dynamicOffset() % 256);
            RecordingGPUBuffer uniformSlice1 = Objects.requireNonNull(draw1.uniformBuffer());
            Mat4 expectedVP = camera.viewProjectionMatrix(1f);
            byte[] vpBytes = new byte[64];
            expectedVP.writeRows(MemorySegment.ofArray(vpBytes), 0L);
            assertEquals(-1L, MemorySegment.ofArray(vpBytes).mismatch(
                    uniformSlice1.data.asSlice(draw1.dynamicOffset(), 64)),
                    "Instanced draw uniforms must store VP in mvp0..mvp3");

            // Frame 2: same InstanceBuffer3D revision -> zero re-uploads, rotated MappableRingBuffer slice.
            device.recordedDraws.clear();
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
            assertEquals(1, device.recordedDraws.size());
            RecordedDraw draw2 = device.recordedDraws.getFirst();
            assertSame(instBuf, draw2.slot1Buffer(), "Unchanged instance revision must reuse cached buffer");
            assertEquals(1, instBuf.uploadCount, "Unchanged instance revision must perform 0 re-uploads");
            assertNotSame(uniformSlice1, draw2.uniformBuffer(),
                    "Frame 2 must rotate to a distinct MappableRingBuffer slice");
        }

        assertEquals(0, device.liveBuffers.get(), "All GPU buffers must be closed");
        assertEquals(0, device.liveTextures.get(), "All GPU textures must be closed");
        assertEquals(0, device.livePipelines.get(), "All pipelines must be closed");
        assertEquals(0, device.liveBindGroups.get(), "All bind groups must be closed");
        assertEquals(0, device.liveLayouts.get(), "All bind group layouts must be closed");
        assertEquals(0, device.liveSamplers.get(), "All samplers must be closed");
    }

    /// Verifies translucent non-instanced meshes re-sort and re-upload only the dynamic index buffer when orbiting,
    /// leaving the vertex buffer untouched with zero redundant uploads when stationary.
    @Test
    void translucentMeshReSortsIndicesWithoutReuploadingVertices() {
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        Color red = Color.srgb(1f, 0f, 0f, 0.5f);
        Color blue = Color.srgb(0f, 0f, 1f, 0.5f);
        int r0 = b.vertex(new Vec3(-1f, -1f, 0.5f), Vec3.UNIT_Z, 0f, 0f, red);
        int r1 = b.vertex(new Vec3(1f, -1f, 0.5f), Vec3.UNIT_Z, 1f, 0f, red);
        int r2 = b.vertex(new Vec3(1f, 1f, 0.5f), Vec3.UNIT_Z, 1f, 1f, red);
        int r3 = b.vertex(new Vec3(-1f, 1f, 0.5f), Vec3.UNIT_Z, 0f, 1f, red);
        b.quad(r0, r1, r2, r3);
        int b0 = b.vertex(new Vec3(-1f, -1f, -0.5f), Vec3.UNIT_Z, 0f, 0f, blue);
        int b1 = b.vertex(new Vec3(1f, -1f, -0.5f), Vec3.UNIT_Z, 1f, 0f, blue);
        int b2 = b.vertex(new Vec3(1f, 1f, -0.5f), Vec3.UNIT_Z, 1f, 1f, blue);
        int b3 = b.vertex(new Vec3(-1f, 1f, -0.5f), Vec3.UNIT_Z, 0f, 1f, blue);
        b.quad(b0, b1, b2, b3);
        Mesh3D mesh = b.build();

        Material3D glass = Material3D.builder().lit(false).transparent(true).cullMode(GPUCullMode.NONE).build();
        MeshNode3D node = MeshNode3D.of("glassShell", mesh, glass, Transform3D.IDENTITY);
        Group3D root = Group3D.of("root", List.of(node));

        OrthographicCamera camPosZ = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 20f);
        OrthographicCamera camNegZ = new OrthographicCamera(new Vec3(0f, 0f, -5f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 20f);

        var device = new RecordingGPUDevice(true);
        var color = new RecordingGPUTexture("color", 64, 64, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask());
        var depth = new RecordingGPUTexture("depth", 64, 64, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask());

        try (var renderer = new GPU3DSceneRenderer(device)) {
            Scene3D scenePosZ = Scene3D.ofGraph(camPosZ, LightRig3D.STUDIO_DEFAULT, Color.BLACK, root);
            try (var encoder = device.beginFrame()) {
                renderer.render(scenePosZ, encoder, color, depth);
                device.submit(encoder);
            }
            RecordedDraw d1 = device.recordedDraws.getFirst();
            RecordingGPUBuffer vb = Objects.requireNonNull(d1.slot0Buffer());
            RecordingGPUBuffer sortedIb = Objects.requireNonNull(d1.indexBuffer());
            assertEquals("Mesh3dSortedIB", sortedIb.label);
            assertEquals(1, vb.uploadCount);
            assertEquals(1, sortedIb.uploadCount);
            // Viewed from +Z, blue layer (indices 4..7 at z = -0.5) is drawn first.
            assertTrue(sortedIb.data.get(ValueLayout.JAVA_INT_UNALIGNED, 0L) >= 4);
            assertTrue(sortedIb.data.get(ValueLayout.JAVA_INT_UNALIGNED, 6L * Integer.BYTES) < 4);

            // Stationary camera: neither vertex nor index buffer re-uploads.
            device.recordedDraws.clear();
            try (var encoder = device.beginFrame()) {
                renderer.render(scenePosZ, encoder, color, depth);
                device.submit(encoder);
            }
            assertEquals(1, vb.uploadCount);
            assertEquals(1, sortedIb.uploadCount);

            // Orbit to opposite side (-Z): sorted index buffer updates while vertex buffer stays untouched.
            device.recordedDraws.clear();
            Scene3D sceneNegZ = Scene3D.ofGraph(camNegZ, LightRig3D.STUDIO_DEFAULT, Color.BLACK, root);
            try (var encoder = device.beginFrame()) {
                renderer.render(sceneNegZ, encoder, color, depth);
                device.submit(encoder);
            }
            RecordedDraw d3 = device.recordedDraws.getFirst();
            assertSame(vb, d3.slot0Buffer());
            assertSame(sortedIb, d3.indexBuffer());
            assertEquals(1, vb.uploadCount, "Vertex buffer must NOT be re-uploaded on camera orbit");
            assertEquals(2, sortedIb.uploadCount, "Sorted index buffer must update on camera orbit");
            // Viewed from -Z, red layer (indices 0..3 at z = +0.5) is drawn first.
            assertTrue(sortedIb.data.get(ValueLayout.JAVA_INT_UNALIGNED, 0L) < 4);
            assertTrue(sortedIb.data.get(ValueLayout.JAVA_INT_UNALIGNED, 6L * Integer.BYTES) >= 4);
        }
        assertEquals(0, device.liveBuffers.get());
    }

    /// Verifies Software3DRasterizer draws distinct per-instance tinted cubes at distinct screen quadrants.
    @Test
    void softwareRasterizerRendersDistinctInstancedTintedCubes() {
        Mesh3D cube = Primitives3D.cube(0.8f);
        InstanceBuffer3D instances = InstanceBuffer3D.builder(4)
                .add(Mat4.translation(-1.2f, 1.2f, 0f), Color.srgb(1f, 0f, 0f, 1f))
                .add(Mat4.translation(1.2f, 1.2f, 0f), Color.srgb(0f, 1f, 0f, 1f))
                .add(Mat4.translation(-1.2f, -1.2f, 0f), Color.srgb(0f, 0f, 1f, 1f))
                .add(Mat4.translation(1.2f, -1.2f, 0f), Color.srgb(1f, 1f, 0f, 1f))
                .build();
        Material3D unlit = Material3D.builder().lit(false).build();
        InstancedMeshNode3D node = InstancedMeshNode3D.of("quads", cube, unlit, instances);
        OrthographicCamera cam = new OrthographicCamera(new Vec3(0f, 0f, 6f), Vec3.ZERO, Vec3.UNIT_Y, 2.5f, 0.1f, 20f);
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, Group3D.of("root", List.of(node)));

        Software3DRasterizer rast = new Software3DRasterizer(1);
        int size = 64;
        int[] pixels = rast.render(scene, size, size);

        // Top-left (-1.2, +1.2) = red, top-right (+1.2, +1.2) = green,
        // bottom-left (-1.2, -1.2) = blue, bottom-right (+1.2, -1.2) = yellow.
        int topLeft = pixels[16 * size + 16];
        int topRight = pixels[16 * size + 48];
        int bottomLeft = pixels[48 * size + 16];
        int bottomRight = pixels[48 * size + 48];

        assertTrue(red(topLeft) > 200 && green(topLeft) < 30 && blue(topLeft) < 30,
                "Top-left instance must be red: " + Integer.toHexString(topLeft));
        assertTrue(green(topRight) > 200 && red(topRight) < 30 && blue(topRight) < 30,
                "Top-right instance must be green: " + Integer.toHexString(topRight));
        assertTrue(blue(bottomLeft) > 200 && red(bottomLeft) < 30 && green(bottomLeft) < 30,
                "Bottom-left instance must be blue: " + Integer.toHexString(bottomLeft));
        assertTrue(red(bottomRight) > 200 && green(bottomRight) > 200 && blue(bottomRight) < 30,
                "Bottom-right instance must be yellow: " + Integer.toHexString(bottomRight));
    }

    /// Verifies legacy GPU3DCapability fallback renders hierarchical MeshNode3D and expands InstancedMeshNode3D.
    @Test
    void legacyFallbackHandlesInstancedMeshWithoutProgrammableDevice() {
        Mesh3D cube = Primitives3D.cube(0.5f);
        InstanceBuffer3D instances = InstanceBuffer3D.builder(3)
                .add(Mat4.translation(-1f, 0f, 0f), Color.srgb(1f, 0f, 0f, 1f))
                .add(Mat4.translation(0f, 0f, 0f), Color.srgb(0f, 1f, 0f, 1f))
                .add(Mat4.translation(1f, 0f, 0f), Color.srgb(0f, 0f, 1f, 1f))
                .build();
        Group3D root = Group3D.of("root", List.of(
                InstancedMeshNode3D.of("inst", cube, Material3D.DEFAULT_LIT, instances),
                MeshNode3D.of("single", cube, Material3D.DEFAULT_LIT, Transform3D.ofTranslation(new Vec3(0f, 2f, 0f)))));
        OrthographicCamera cam = new OrthographicCamera(new Vec3(0f, 0f, 6f), Vec3.ZERO, Vec3.UNIT_Y, 4f, 0.1f, 20f);
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, root);

        var device = new RecordingGPUDevice(false);
        var color = new RecordingGPUTexture("color", 64, 64, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask());
        var depth = new RecordingGPUTexture("depth", 64, 64, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask());

        try (var renderer = new GPU3DSceneRenderer(device)) {
            try (var encoder = device.beginFrame()) {
                renderer.render(scene, encoder, color, depth);
                device.submit(encoder);
            }
        }
        assertEquals(0, device.programmablePassCount);
        assertEquals(1, device.legacyPassCount);
        assertEquals(4, device.legacyDrawCount, "Legacy fallback must expand 3 instances + 1 mesh = 4 draws");
        assertEquals(0, device.liveBuffers.get());
        assertEquals(0, device.liveTextures.get());
    }

    /// Extracts the red channel from packed {@code 0xRRGGBBAA}.
    private static int red(int rgba) { return (rgba >>> 24) & 0xff; }

    /// Extracts the green channel from packed {@code 0xRRGGBBAA}.
    private static int green(int rgba) { return (rgba >>> 16) & 0xff; }

    /// Extracts the blue channel from packed {@code 0xRRGGBBAA}.
    private static int blue(int rgba) { return (rgba >>> 8) & 0xff; }

    /// Captured state for one programmable {@code drawIndexed} call.
    @NotNullByDefault
    private record RecordedDraw(
            GPURenderPipeline pipeline,
            @Nullable RecordingGPUBuffer uniformBuffer,
            int dynamicOffset,
            @Nullable RecordingGPUBuffer slot0Buffer,
            @Nullable RecordingGPUBuffer slot1Buffer,
            @Nullable RecordingGPUBuffer indexBuffer,
            int indexCount,
            int instanceCount,
            int firstIndex,
            int baseVertex,
            int firstInstance
    ) {}

    /// Recording mock GPU device supporting either programmable RHI + legacy or legacy-only mode.
    @NotNullByDefault
    private static final class RecordingGPUDevice implements GPUDevice, GPUProgrammableDevice {
        /// Whether to expose programmable pipeline capabilities.
        private final boolean programmable;
        /// Submission queue key.
        private final QueueKey queue = new QueueKey(1L, 0);
        /// Advertised capabilities.
        private final GPUCapabilities caps;
        /// Live resource counters for leak assertions.
        final AtomicInteger liveBuffers = new AtomicInteger();
        final AtomicInteger liveTextures = new AtomicInteger();
        final AtomicInteger livePipelines = new AtomicInteger();
        final AtomicInteger liveBindGroups = new AtomicInteger();
        final AtomicInteger liveLayouts = new AtomicInteger();
        final AtomicInteger liveSamplers = new AtomicInteger();
        /// Recorded programmable draw calls.
        final List<RecordedDraw> recordedDraws = new ArrayList<>();
        /// Number of programmable render passes opened.
        int programmablePassCount;
        /// Number of legacy 3D render passes opened.
        int legacyPassCount;
        /// Number of legacy {@code drawMesh3D} calls emitted.
        int legacyDrawCount;
        /// Last submitted fence value.
        private long submittedFence;
        /// Greatest completed fence value.
        private long completedFence;

        /// Creates a recording mock device.
        RecordingGPUDevice(boolean programmable) {
            this.programmable = programmable;
            this.caps = new GPUCapabilities(
                    GPUBackendKind.VULKAN, 8192, false, true, "RecordingMockGPU", true,
                    programmable, false, false, 256, 4, 4);
        }

        @Override public long deviceGeneration() { return 1L; }
        @Override public QueueKey primaryQueue() { return queue; }
        @Override public GPUCapabilities capabilities() { return caps; }
        @Override public long completedFence() { return completedFence; }
        @Override public boolean isLost() { return false; }
        @Override public void close() {}

        @Override
        public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
            liveBuffers.incrementAndGet();
            return new RecordingGPUBuffer(descriptor.label(), descriptor.byteSize(), descriptor.usageMask(), liveBuffers);
        }

        @Override
        public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
            liveTextures.incrementAndGet();
            return new RecordingGPUTexture(descriptor.label(), descriptor.width(), descriptor.height(),
                    descriptor.format(), descriptor.usageMask(), liveTextures);
        }

        @Override
        public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
            throw new UnsupportedOperationException();
        }

        @Override
        public GPUCommandEncoder beginFrame() {
            return new RecordingEncoder(this);
        }

        @Override
        public long submit(GPUCommandEncoder encoder) {
            submittedFence++;
            completedFence = submittedFence;
            return submittedFence;
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            if (programmable && type == GPUProgrammableDevice.class) {
                return type.cast(this);
            }
            return null;
        }

        @Override
        public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
            liveSamplers.incrementAndGet();
            return new RecordingSampler(descriptor, liveSamplers);
        }

        @Override
        public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
            liveLayouts.incrementAndGet();
            return new RecordingBindGroupLayout(descriptor, liveLayouts);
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
    }

    /// Recording command encoder implementing both programmable and legacy 3D encoder interfaces.
    @NotNullByDefault
    private static final class RecordingEncoder
            implements GPUCommandEncoder, GPUProgrammableEncoder, GPU3DCapability {
        /// Owning mock device.
        private final RecordingGPUDevice device;
        /// Currently bound programmable pipeline.
        private @Nullable GPURenderPipeline boundPipeline;
        /// Currently bound set-0 bind group.
        private @Nullable GPUBindGroup boundGroup;
        /// Dynamic offset associated with {@link #boundGroup}.
        private int boundDynamicOffset;
        /// Currently bound vertex/instance buffers by slot.
        private final @Nullable RecordingGPUBuffer[] vertexSlots = new RecordingGPUBuffer[4];
        /// Currently bound index buffer.
        private @Nullable RecordingGPUBuffer indexBuffer;

        /// Creates a recording encoder bound to {@code device}.
        RecordingEncoder(RecordingGPUDevice device) {
            this.device = device;
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> type) {
            if (device.programmable && type == GPUProgrammableEncoder.class) {
                return type.cast(this);
            }
            if (type == GPU3DCapability.class) {
                return type.cast(this);
            }
            return null;
        }

        @Override public void beginRenderPass(GPUTexture target, GPULoadOp loadOp, GPUViewport viewport) {}
        @Override public void setScissor(int x, int y, int width, int height) {}
        @Override public void drawInstanced(org.glavo.oruto.spi.gpu.GPUPipelineKind p, GPUBlendState b, GPUBuffer buf,
                                            int off, int count, int stride, @Nullable GPUTexture t0, GPUFilterMode f0,
                                            @Nullable GPUTexture t1, GPUFilterMode f1,
                                            float u0, float u1, float u2, float u3) {}
        @Override public void endRenderPass() {}
        @Override public void close() {}

        @Override
        public void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor) {
            device.programmablePassCount++;
        }

        @Override
        public void setPipeline(GPURenderPipeline pipeline) {
            this.boundPipeline = pipeline;
        }

        @Override
        public void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
            assertEquals(0, groupIndex);
            this.boundGroup = group;
            this.boundDynamicOffset = dynamicOffsets.length > 0 ? dynamicOffsets[0] : 0;
        }

        @Override
        public void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes) {
            assertEquals(0L, offsetBytes);
            vertexSlots[slot] = (RecordingGPUBuffer) buffer;
        }

        @Override
        public void setIndexBuffer(GPUBuffer buffer, long offsetBytes) {
            assertEquals(0L, offsetBytes);
            indexBuffer = (RecordingGPUBuffer) buffer;
        }

        @Override
        public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
            throw new UnsupportedOperationException("Unexpected non-indexed draw");
        }

        @Override
        public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {
            @Nullable RecordingGPUBuffer ubo = null;
            if (boundGroup != null) {
                for (var entry : boundGroup.descriptor().entries()) {
                    if (entry instanceof org.glavo.oruto.spi.gpu.GPUBindGroupEntry.BufferBinding bb) {
                        ubo = (RecordingGPUBuffer) bb.buffer();
                        break;
                    }
                }
            }
            device.recordedDraws.add(new RecordedDraw(
                    Objects.requireNonNull(boundPipeline),
                    ubo, boundDynamicOffset,
                    vertexSlots[0], vertexSlots[1], indexBuffer,
                    indexCount, instanceCount, firstIndex, baseVertex, firstInstance));
        }

        @Override
        public void endProgrammableRenderPass() {}

        @Override
        public void begin3DPass(GPUTexture color, GPUTexture depth, GPULoadOp loadOp, boolean clearDepth,
                                float clearDepthValue, GPUViewport viewport) {
            device.legacyPassCount++;
        }

        @Override public void set3DScissor(int x, int y, int width, int height) {}

        @Override
        public void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blend, GPUDepthState depthState,
                               GPUCullMode cullMode, GPUTopology topology, GPUBuffer vb, int vo, int vc,
                               @Nullable GPUBuffer ib, int io, int ic, GPUBuffer ub, int uo,
                               @Nullable GPUTexture tex, GPUFilterMode filter) {
            device.legacyDrawCount++;
        }

        @Override public void end3DPass() {}
    }

    /// Recording GPU buffer capturing uploaded bytes and upload call count.
    @NotNullByDefault
    private static final class RecordingGPUBuffer implements GPUBuffer {
        /// Debug label.
        final String label;
        /// Backing byte storage.
        final MemorySegment data;
        /// Usage bitmask.
        private final int usageMask;
        /// Shared live buffer counter.
        private final AtomicInteger live;
        /// Number of {@link #upload} calls received.
        int uploadCount;
        /// Close guard.
        private boolean closed;

        /// Creates a recording buffer.
        RecordingGPUBuffer(String label, long byteSize, int usageMask, AtomicInteger live) {
            this.label = label;
            this.data = MemorySegment.ofArray(new byte[Math.toIntExact(byteSize)]);
            this.usageMask = usageMask;
            this.live = live;
        }

        @Override public long byteSize() { return data.byteSize(); }
        @Override public int usageMask() { return usageMask; }

        @Override
        public void upload(MemorySegment src, long srcOffset, long dstOffset, long length) {
            MemorySegment.copy(src, srcOffset, data, dstOffset, length);
            uploadCount++;
        }

        @Override public <T> @Nullable T queryCapability(Class<T> type) { return null; }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                live.decrementAndGet();
            }
        }
    }

    /// Recording GPU texture tracking lifetime when owned by the device.
    @NotNullByDefault
    private static final class RecordingGPUTexture implements GPUTexture {
        /// Debug label.
        final String label;
        /// Dimensions.
        private final int width;
        private final int height;
        /// Texture format.
        private final GPUTextureFormat format;
        /// Usage bitmask.
        private final int usageMask;
        /// Optional live counter for device-created textures.
        private final @Nullable AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates an untracked external render target texture.
        RecordingGPUTexture(String label, int width, int height, GPUTextureFormat format, int usageMask) {
            this(label, width, height, format, usageMask, null);
        }

        /// Creates a tracked texture.
        RecordingGPUTexture(String label, int width, int height, GPUTextureFormat format, int usageMask,
                            @Nullable AtomicInteger live) {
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
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment src, int rowStride) {}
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
        /// Sampler descriptor.
        private final GPUSamplerDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a tracked sampler.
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

    /// Recording bind group layout handle.
    @NotNullByDefault
    private static final class RecordingBindGroupLayout implements GPUBindGroupLayout {
        /// Layout descriptor.
        private final GPUBindGroupLayoutDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a tracked layout.
        RecordingBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor, AtomicInteger live) {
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

    /// Recording bind group handle.
    @NotNullByDefault
    private static final class RecordingBindGroup implements GPUBindGroup {
        /// Bind group descriptor.
        private final GPUBindGroupDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a tracked bind group.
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

    /// Recording render pipeline handle.
    @NotNullByDefault
    private static final class RecordingPipeline implements GPURenderPipeline {
        /// Pipeline descriptor.
        private final GPURenderPipelineDescriptor descriptor;
        /// Shared live counter.
        private final AtomicInteger live;
        /// Close guard.
        private boolean closed;

        /// Creates a tracked pipeline.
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
}
