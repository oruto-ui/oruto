package org.glavo.oruto.scene3d;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshSortState;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPU3DCapability;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUBindGroup;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUBlendState;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.glavo.oruto.spi.gpu.GPUColorAttachment;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthAttachment;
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
import org.glavo.oruto.spi.gpu.GPUShaderProgram;
import org.glavo.oruto.spi.gpu.GPUStoreOp;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.glavo.oruto.spi.gpu.GPUVertexBufferLayout;
import org.glavo.oruto.spi.gpu.GPUViewport;
import org.glavo.oruto.spi.gpu.MappableRingBuffer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Hardware Z-buffered 3D scene renderer preferring the programmable RHI ({@link GPUProgrammableDevice} and
/// {@link GPUProgrammableEncoder}) with hardware instancing, {@link MappableRingBuffer} dynamic uniforms, and
/// camera-relative translucent index sorting ({@link MeshSortState}).
///
/// Falls back cleanly to legacy {@link GPU3DCapability} for minimal backends that do not expose programmable pipelines.
/// Supports both flat {@link Scene3D#nodes()} and hierarchical {@link Scene3D#root()} graphs via a reused
/// {@link Scene3DFlattener}.
@NotNullByDefault
public final class GPU3DSceneRenderer implements AutoCloseable {
    /// Minimum number of base ring slices allocated for dynamic uniform uploads.
    private static final int UNIFORM_RING_MIN_SLICES = 64;
    /// Sentinel texture cache key representing the 1x1 white fallback albedo texture.
    private static final long WHITE_TEXTURE_KEY = 0L;
    /// Minimum index count required for camera-relative triangle re-sorting (at least two triangles).
    private static final int MIN_SORTABLE_INDICES = 6;

    /// Device bound to this renderer's cached GPU resources.
    private final GPUDevice device;
    /// Device generation identity used to detect backend switches or device recreation.
    private final long deviceGeneration;
    /// Reusable scene-graph flattener preserving zero steady-state allocations.
    private final Scene3DFlattener flattener = new Scene3DFlattener();

    /// Cached GPU vertex/index buffers keyed by {@code (meshRevisionId, baseColorRGBA8)}.
    private final Map<MeshKey, CachedMesh> meshCache = new HashMap<>();
    /// Cached GPU albedo textures keyed by {@link Texture3D#id()}.
    private final Map<Long, CachedTexture> textureCache = new HashMap<>();
    /// Cached uploaded per-instance buffers keyed by {@code (instanceRevisionId, parentWorldTransform)}.
    private final Map<InstanceCacheKey, CachedInstanceBuffer> instanceBufferCache = new HashMap<>();
    /// Cached camera-relative sorted index buffers for translucent triangle meshes.
    private final Map<SortKey, CachedSortBuffer> sortBufferCache = new HashMap<>();

    /// Cached programmable render pipelines keyed by shading/geometry/attachment state.
    private final Map<PipelineKey, GPURenderPipeline> pipelineCache = new HashMap<>();
    /// Cached bind groups keyed by {@code (ringSliceBuffer, textureId, filterMode)}.
    private final Map<BindGroupKey, CachedBindGroup> bindGroupCache = new HashMap<>();

    /// Lazily initialized programmable resources flag.
    private boolean programmableInitialized;
    /// Compiled shader program for {@link Oruto3DShaders#VS_LIT}.
    private @Nullable GPUShaderProgram vsLit;
    /// Compiled shader program for {@link Oruto3DShaders#FS_LIT}.
    private @Nullable GPUShaderProgram fsLit;
    /// Compiled shader program for {@link Oruto3DShaders#VS_UNLIT}.
    private @Nullable GPUShaderProgram vsUnlit;
    /// Compiled shader program for {@link Oruto3DShaders#FS_UNLIT}.
    private @Nullable GPUShaderProgram fsUnlit;
    /// Compiled shader program for {@link Oruto3DShaders#VS_LIT_INSTANCED}.
    private @Nullable GPUShaderProgram vsLitInstanced;
    /// Compiled shader program for {@link Oruto3DShaders#VS_UNLIT_INSTANCED}.
    private @Nullable GPUShaderProgram vsUnlitInstanced;
    /// Shared set-0 bind group layout compatible with lit, unlit, instanced, and non-instanced pipelines.
    private @Nullable GPUBindGroupLayout bindGroupLayout;
    /// Derived 64-byte per-vertex layout list for non-instanced pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> nonInstancedVertexLayouts;
    /// Derived 64-byte per-vertex + 80-byte per-instance layout list for instanced pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> instancedVertexLayouts;
    /// Reusable linear clamp sampler for albedo textures.
    private @Nullable GPUSampler linearSampler;
    /// Reusable nearest clamp sampler for albedo textures.
    private @Nullable GPUSampler nearestSampler;
    /// Fallback 1x1 white RGBA8 texture bound when a material has no albedo texture.
    private @Nullable GPUTexture whiteTexture;
    /// Fence-synchronized ring buffer storing aligned 256-byte {@code Mesh3dUniforms} slices.
    private @Nullable MappableRingBuffer uniformRing;
    /// Byte alignment applied to each uniform slice allocation.
    private int uniformAlignment;
    /// Monotonic fence estimate stamped on {@link #uniformRing} so slices rotate even before queue submission.
    private long pendingRingFence;

    /// Legacy shared dynamic uniform buffer used only on the {@link GPU3DCapability} fallback path.
    private @Nullable GPUBuffer uniformBuffer;
    /// Current capacity of {@link #uniformBuffer} in 256-byte draw slots.
    private int uniformCapacitySlots;
    /// Reusable heap staging buffer for legacy uniform packing.
    private byte[] uniformStageBytes = new byte[GPU3DPipelineKind.UNIFORM_SIZE_BYTES * 8];
    /// Reusable segment view wrapping {@link #uniformStageBytes}.
    private MemorySegment uniformStage = MemorySegment.ofArray(uniformStageBytes);
    /// Reusable heap staging buffer for packing per-instance 80-byte records.
    private byte[] instanceStageBytes = new byte[InstanceBuffer3D.INSTANCE_STRIDE_BYTES * 64];
    /// Reusable segment view wrapping {@link #instanceStageBytes}.
    private MemorySegment instanceStage = MemorySegment.ofArray(instanceStageBytes);

    /// Indices into {@link #flattener} for opaque draws.
    private int[] opaqueIndices = new int[16];
    /// Active opaque draw count in {@link #opaqueIndices}.
    private int opaqueCount;
    /// Packed translucent sort keys: {@code (~floatBits(distSq) << 32) | flatIndex} for back-to-front sorting.
    private long[] translucentOrder = new long[16];
    /// Active translucent draw count in {@link #translucentOrder}.
    private int translucentCount;
    /// Per-draw ring allocations captured during the current programmable pass.
    private MappableRingBuffer.@Nullable RingAllocation[] drawAllocations = new MappableRingBuffer.RingAllocation[16];

    /// Mesh keys touched in the latest render call.
    private final Set<MeshKey> seenMeshes = new HashSet<>();
    /// Texture IDs touched in the latest render call.
    private final Set<Long> seenTextures = new HashSet<>();
    /// Instance buffer cache keys touched in the latest render call.
    private final Set<InstanceCacheKey> seenInstances = new HashSet<>();
    /// Translucent sort cache keys touched in the latest render call.
    private final Set<SortKey> seenSorts = new HashSet<>();
    /// Bind group keys touched in the latest render call.
    private final Set<BindGroupKey> seenBindGroups = new HashSet<>();

    /// Monotonic render call counter used for deferred fence-safe cache eviction.
    private long frameCounter;
    /// Whether {@link #close()} has already released resources.
    private boolean closed;

    /// Creates a renderer bound to {@code device}.
    public GPU3DSceneRenderer(GPUDevice device) {
        this.device = Objects.requireNonNull(device);
        this.deviceGeneration = device.deviceGeneration();
    }

    /// Returns the bound {@link GPUDevice#deviceGeneration()}.
    public long deviceGeneration() {
        return deviceGeneration;
    }

    /// Records a complete hardware Z-buffered 3D render pass for {@code scene} into {@code colorTarget} and {@code depthTarget}.
    public void render(Scene3D scene, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget) {
        if (closed) throw new IllegalStateException("GPU3DSceneRenderer is closed");
        Objects.requireNonNull(scene);
        Objects.requireNonNull(encoder);
        Objects.requireNonNull(colorTarget);
        Objects.requireNonNull(depthTarget);
        if (depthTarget.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Expected DEPTH32_FLOAT depth target");
        }
        int width = colorTarget.width();
        int height = colorTarget.height();
        if (depthTarget.width() != width || depthTarget.height() != height) {
            throw new IllegalArgumentException("Color and depth target dimensions must match");
        }

        @Nullable GPUProgrammableDevice progDevice = device.capabilities().supportsProgrammablePipelines()
                ? device.queryCapability(GPUProgrammableDevice.class)
                : null;
        @Nullable GPUProgrammableEncoder progEncoder = progDevice != null
                ? encoder.queryCapability(GPUProgrammableEncoder.class)
                : null;

        frameCounter++;
        seenMeshes.clear();
        seenTextures.clear();
        seenInstances.clear();
        seenSorts.clear();
        seenBindGroups.clear();

        long completedFence = device.completedFence();
        float aspect = (float) width / (float) height;
        Mat4 vp = scene.camera().viewProjectionMatrix(aspect);
        Vec3 camPos = scene.camera().position();

        int flatCount = flattener.flatten(scene, vp);
        partitionDraws(flatCount, camPos);

        try {
            if (progDevice != null && progEncoder != null) {
                renderProgrammable(scene, progDevice, progEncoder, colorTarget, depthTarget,
                        width, height, vp, camPos, completedFence);
            } else {
                renderLegacy(scene, encoder, colorTarget, depthTarget, width, height, vp, camPos, completedFence);
            }
        } finally {
            flattener.clear();
        }
    }

    /// Splits flattened draws into opaque order and back-to-front sorted translucent order.
    private void partitionDraws(int flatCount, Vec3 camPos) {
        opaqueCount = 0;
        translucentCount = 0;
        if (opaqueIndices.length < flatCount) {
            opaqueIndices = new int[flatCount];
        }
        if (translucentOrder.length < flatCount) {
            translucentOrder = new long[flatCount];
        }
        for (int i = 0; i < flatCount; i++) {
            Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(i);
            if (draw.material().transparent()) {
                float distSq = Math.max(0f, SoftwareDrawList.distanceSquared(
                        draw.worldTransform(), draw.localBounds(), camPos));
                // Inverted nonnegative float bits sort descending by distance; flat index breaks ties stably.
                translucentOrder[translucentCount++] = ((long) ~Float.floatToIntBits(distSq) << 32) | (i & 0xFFFF_FFFFL);
            } else {
                opaqueIndices[opaqueCount++] = i;
            }
        }
        Arrays.sort(translucentOrder, 0, translucentCount);
    }

    /// Records the frame via the programmable RHI pipeline with hardware instancing and ring-buffered dynamic uniforms.
    private void renderProgrammable(Scene3D scene, GPUProgrammableDevice progDevice,
                                    GPUProgrammableEncoder progEncoder, GPUTexture colorTarget,
                                    GPUTexture depthTarget, int width, int height,
                                    Mat4 vp, Vec3 camPos, long completedFence) {
        ensureProgrammableInitialized(progDevice);
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        int totalDraws = opaqueCount + translucentCount;
        if (drawAllocations.length < totalDraws) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, totalDraws)];
        }

        ring.beginFrame();
        try {
            // Prepare all GPU buffers, textures, sorted indices, and dynamic uniform allocations before opening the pass.
            LightRig3D lights = scene.lights();
            Color keyLin = lights.keyColor().toLinearSRGB();
            Color skyLin = lights.ambientSky().toLinearSRGB();
            Color gndLin = lights.ambientGround().toLinearSRGB();

            int slot = 0;
            for (int i = 0; i < opaqueCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
                prepareDrawResources(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), vp, camPos, lights, draw.material(),
                        keyLin, skyLin, gndLin, draw.instances() != null);
                drawAllocations[slot++] = alloc;
            }
            for (int i = 0; i < translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                prepareDrawResources(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), vp, camPos, lights, draw.material(),
                        keyLin, skyLin, gndLin, draw.instances() != null);
                drawAllocations[slot++] = alloc;
            }

            // Flush all uniform writes before opening the programmable render pass.
            ring.flush();

            // Pre-create pipelines and bind groups before opening the pass.
            GPUTextureFormat colorFormat = colorTarget.format();
            GPUTextureFormat depthFormat = depthTarget.format();
            for (int i = 0; i < opaqueCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
                getOrCreatePipeline(progDevice, draw, colorFormat, depthFormat);
                getOrCreateBindGroup(progDevice, alloc.buffer(), draw.material().albedoTexture(), completedFence);
            }
            for (int i = 0; i < translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[opaqueCount + i]);
                getOrCreatePipeline(progDevice, draw, colorFormat, depthFormat);
                getOrCreateBindGroup(progDevice, alloc.buffer(), draw.material().albedoTexture(), completedFence);
            }

            sweepRetired(completedFence);

            GPUViewport viewport = new GPUViewport(0, 0, width, height);
            GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                    "Oruto3DPass",
                    List.of(new GPUColorAttachment(colorTarget, GPULoadOp.clear(scene.backgroundColor()), GPUStoreOp.STORE)),
                    new GPUDepthAttachment(depthTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                    viewport);

            progEncoder.beginProgrammableRenderPass(passDesc);
            progEncoder.setScissor(0, 0, width, height);

            @Nullable GPURenderPipeline boundPipeline = null;
            int drawSlot = 0;
            for (int i = 0; i < opaqueCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[drawSlot++]);
                boundPipeline = recordProgrammableDraw(progDevice, progEncoder, draw, alloc,
                        colorFormat, depthFormat, boundPipeline, completedFence);
            }
            for (int i = 0; i < translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[drawSlot++]);
                boundPipeline = recordProgrammableDraw(progDevice, progEncoder, draw, alloc,
                        colorFormat, depthFormat, boundPipeline, completedFence);
            }
            progEncoder.endProgrammableRenderPass();
        } finally {
            Arrays.fill(drawAllocations, 0, totalDraws, null);
            long frameFence = Math.max(completedFence + 1L, pendingRingFence + 1L);
            pendingRingFence = frameFence;
            ring.endFrame(frameFence);
        }
    }

    /// Encodes one programmable indexed draw (instanced or non-instanced) and returns the currently bound pipeline.
    private @Nullable GPURenderPipeline recordProgrammableDraw(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            Scene3DFlattener.FlattenedDraw draw,
            MappableRingBuffer.RingAllocation alloc,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat,
            @Nullable GPURenderPipeline boundPipeline,
            long completedFence
    ) {
        GPURenderPipeline pipeline = getOrCreatePipeline(progDevice, draw, colorFormat, depthFormat);
        if (pipeline != boundPipeline) {
            progEncoder.setPipeline(pipeline);
            boundPipeline = pipeline;
        }
        GPUBindGroup bindGroup = getOrCreateBindGroup(
                progDevice, alloc.buffer(), draw.material().albedoTexture(), completedFence);
        progEncoder.setBindGroup(0, bindGroup, alloc.offsetBytes());

        Mesh3D mesh = draw.mesh();
        Material3D mat = draw.material();
        MeshKey meshKey = new MeshKey(mesh.revisionId(), mat.baseColor().toRGBA8());
        CachedMesh cachedMesh = Objects.requireNonNull(meshCache.get(meshKey));
        progEncoder.setVertexBuffer(0, cachedMesh.vertexBuffer(), 0L);

        @Nullable InstanceBuffer3D instances = draw.instances();
        if (instances != null) {
            InstanceCacheKey instKey = instanceCacheKey(instances, draw.worldTransform());
            CachedInstanceBuffer cachedInst = Objects.requireNonNull(instanceBufferCache.get(instKey));
            progEncoder.setVertexBuffer(1, cachedInst.buffer, 0L);
            progEncoder.setIndexBuffer(cachedMesh.indexBuffer(), 0L);
            progEncoder.drawIndexed(cachedMesh.indexCount(), cachedInst.instanceCount(), 0, 0, 0);
        } else {
            GPUBuffer indexBuffer = cachedMesh.indexBuffer();
            if (isSortableTranslucent(mesh, mat)) {
                SortKey sortKey = new SortKey(draw.id(), mesh.revisionId());
                @Nullable CachedSortBuffer cachedSort = sortBufferCache.get(sortKey);
                if (cachedSort != null) {
                    indexBuffer = cachedSort.indexBuffer;
                }
            }
            progEncoder.setIndexBuffer(indexBuffer, 0L);
            progEncoder.drawIndexed(cachedMesh.indexCount(), 1, 0, 0, 0);
        }
        return boundPipeline;
    }

    /// Lazily compiles shaders, derives layouts, creates samplers, fallback texture, and uniform ring buffer.
    private void ensureProgrammableInitialized(GPUProgrammableDevice progDevice) {
        if (programmableInitialized) return;
        ShaderModule module = Oruto3DShaders.module();
        ShaderBundle bundle = Oruto3DShaders.compileBundle();

        vsLit = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_LIT);
        fsLit = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.FS_LIT);
        vsUnlit = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_UNLIT);
        fsUnlit = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.FS_UNLIT);
        vsLitInstanced = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_LIT_INSTANCED);
        vsUnlitInstanced = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_UNLIT_INSTANCED);

        List<GPUBindGroupLayoutDescriptor> groupLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                module,
                Map.of(new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT);
        bindGroupLayout = progDevice.createBindGroupLayout(groupLayoutDescs.getFirst());

        nonInstancedVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(module, Oruto3DShaders.VS_LIT);
        instancedVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(module, Oruto3DShaders.VS_LIT_INSTANCED);

        linearSampler = progDevice.createSampler(GPUSamplerDescriptor.LINEAR_CLAMP);
        nearestSampler = progDevice.createSampler(GPUSamplerDescriptor.NEAREST_CLAMP);

        GPUTexture fallbackTex = device.createTexture(new GPUTextureDescriptor(
                1, 1, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(),
                "Oruto3DWhiteFallback"));
        byte[] whitePixel = {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF};
        fallbackTex.uploadRegion(0, 0, 1, 1, MemorySegment.ofArray(whitePixel), 4);
        whiteTexture = fallbackTex;

        uniformAlignment = Math.max(
                GPU3DPipelineKind.UNIFORM_SIZE_BYTES,
                device.capabilities().minUniformBufferOffsetAlignment());
        int sliceCapacity = Math.max(uniformAlignment * UNIFORM_RING_MIN_SLICES, 65536);
        uniformRing = new MappableRingBuffer(
                device, GPUBufferUsage.UNIFORM.mask(), sliceCapacity, "Mesh3dUniformRing");
        programmableInitialized = true;
    }

    /// Looks up or creates a cached {@link GPURenderPipeline} for {@code draw} and the active attachment formats.
    private GPURenderPipeline getOrCreatePipeline(
            GPUProgrammableDevice progDevice,
            Scene3DFlattener.FlattenedDraw draw,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {
        Material3D mat = draw.material();
        Mesh3D mesh = draw.mesh();
        boolean instanced = draw.instances() != null;
        GPUBlendState blend = mat.transparent() ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;
        PipelineKey key = new PipelineKey(
                mat.lit(), instanced, mesh.topology(), mat.cullMode(),
                mat.depthState(), blend, colorFormat, depthFormat);
        @Nullable GPURenderPipeline existing = pipelineCache.get(key);
        if (existing != null) return existing;

        GPUShaderProgram vs = key.lit()
                ? Objects.requireNonNull(key.instanced() ? vsLitInstanced : vsLit)
                : Objects.requireNonNull(key.instanced() ? vsUnlitInstanced : vsUnlit);
        GPUShaderProgram fs = Objects.requireNonNull(key.lit() ? fsLit : fsUnlit);
        @Unmodifiable List<GPUVertexBufferLayout> vertexLayouts = Objects.requireNonNull(
                key.instanced() ? instancedVertexLayouts : nonInstancedVertexLayouts);
        GPUBindGroupLayout layout = Objects.requireNonNull(bindGroupLayout);
        String label = "Oruto3D:" + (key.lit() ? "lit" : "unlit")
                + (key.instanced() ? ":instanced" : "")
                + ":" + key.topology().name()
                + ":" + key.cullMode().name()
                + ":" + key.blendState().name();
        GPURenderPipeline created = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                label, vs, fs, vertexLayouts, List.of(layout),
                key.topology(), key.cullMode(), key.depthState(),
                List.of(colorFormat), depthFormat, key.blendState()));
        pipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached set-0 {@link GPUBindGroup} binding {@code ringSliceBuffer}, texture, and sampler.
    private GPUBindGroup getOrCreateBindGroup(
            GPUProgrammableDevice progDevice,
            GPUBuffer ringSliceBuffer,
            @Nullable Texture3D texAsset,
            long completedFence
    ) {
        long texKeyId = texAsset == null ? WHITE_TEXTURE_KEY : texAsset.id();
        GPUFilterMode filter = texAsset == null ? GPUFilterMode.LINEAR : texAsset.filterMode();
        BindGroupKey key = new BindGroupKey(ringSliceBuffer, texKeyId, filter);
        seenBindGroups.add(key);

        @Nullable CachedBindGroup existing = bindGroupCache.get(key);
        if (existing != null) {
            existing.touch(frameCounter, completedFence);
            return existing.bindGroup;
        }
        GPUTexture gpuTex = texAsset == null
                ? Objects.requireNonNull(whiteTexture)
                : Objects.requireNonNull(textureCache.get(texAsset.id())).texture();
        GPUSampler sampler = Objects.requireNonNull(
                filter == GPUFilterMode.NEAREST ? nearestSampler : linearSampler);
        GPUBindGroupLayout layout = Objects.requireNonNull(bindGroupLayout);
        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "Oruto3DBindGroup",
                layout,
                List.of(
                        new GPUBindGroupEntry.BufferBinding(
                                0, ringSliceBuffer, 0L, GPU3DPipelineKind.UNIFORM_SIZE_BYTES),
                        new GPUBindGroupEntry.TextureBinding(1, gpuTex),
                        new GPUBindGroupEntry.SamplerBinding(2, sampler))));
        CachedBindGroup entry = new CachedBindGroup(created);
        entry.touch(frameCounter, completedFence);
        bindGroupCache.put(key, entry);
        return created;
    }

    /// Records the frame using the legacy {@link GPU3DCapability} interface for non-programmable devices.
    private void renderLegacy(Scene3D scene, GPUCommandEncoder encoder, GPUTexture colorTarget,
                              GPUTexture depthTarget, int width, int height,
                              Mat4 vp, Vec3 camPos, long completedFence) {
        @Nullable GPU3DCapability cap3d = encoder.queryCapability(GPU3DCapability.class);
        if (cap3d == null) {
            throw new UnsupportedOperationException("Active GPU backend does not support GPU3DCapability");
        }

        int totalDraws = 0;
        for (int i = 0; i < opaqueCount; i++) {
            @Nullable InstanceBuffer3D inst = flattener.drawAt(opaqueIndices[i]).instances();
            totalDraws += inst != null ? inst.instanceCount() : 1;
        }
        for (int i = 0; i < translucentCount; i++) {
            @Nullable InstanceBuffer3D inst = flattener.drawAt((int) translucentOrder[i]).instances();
            totalDraws += inst != null ? inst.instanceCount() : 1;
        }
        if (totalDraws > 0) {
            ensureUniformBuffer(totalDraws);
        }

        LightRig3D lights = scene.lights();
        Color keyLin = lights.keyColor().toLinearSRGB();
        Color skyLin = lights.ambientSky().toLinearSRGB();
        Color gndLin = lights.ambientGround().toLinearSRGB();

        int slot = 0;
        for (int i = 0; i < opaqueCount; i++) {
            slot = packLegacyDraw(flattener.drawAt(opaqueIndices[i]), slot, vp, camPos, lights, keyLin, skyLin, gndLin,
                    completedFence);
        }
        for (int i = 0; i < translucentCount; i++) {
            slot = packLegacyDraw(flattener.drawAt((int) translucentOrder[i]), slot, vp, camPos, lights, keyLin, skyLin,
                    gndLin, completedFence);
        }
        if (totalDraws > 0) {
            long bytes = (long) totalDraws * GPU3DPipelineKind.UNIFORM_SIZE_BYTES;
            Objects.requireNonNull(uniformBuffer).upload(uniformStage, 0L, 0L, bytes);
        }
        sweepRetired(completedFence);

        GPUViewport viewport = new GPUViewport(0, 0, width, height);
        cap3d.begin3DPass(colorTarget, depthTarget, GPULoadOp.clear(scene.backgroundColor()), true, 1.0f, viewport);
        cap3d.set3DScissor(0, 0, width, height);

        @Nullable GPUBuffer ubo = uniformBuffer;
        int drawSlot = 0;
        for (int i = 0; i < opaqueCount; i++) {
            drawSlot = drawLegacyEntry(cap3d, flattener.drawAt(opaqueIndices[i]), Objects.requireNonNull(ubo), drawSlot);
        }
        for (int i = 0; i < translucentCount; i++) {
            drawSlot = drawLegacyEntry(cap3d, flattener.drawAt((int) translucentOrder[i]), Objects.requireNonNull(ubo),
                    drawSlot);
        }
        cap3d.end3DPass();
    }

    /// Packs uniform slots and uploads resources for one legacy draw entry (expanding instanced draws per instance).
    private int packLegacyDraw(Scene3DFlattener.FlattenedDraw draw, int slot, Mat4 vp, Vec3 camPos,
                               LightRig3D lights, Color keyLin, Color skyLin, Color gndLin, long completedFence) {
        Material3D mat = draw.material();
        Mesh3D mesh = draw.mesh();
        @Nullable InstanceBuffer3D instances = draw.instances();
        if (instances == null) {
            packUniform(uniformStage, (long) slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES,
                    draw.worldTransform(), vp, camPos, lights, mat, keyLin, skyLin, gndLin, false);
            prepareMeshAndTexture(mesh, mat.baseColor(), mat.albedoTexture(), completedFence);
            return slot + 1;
        }
        Mat4 parentWorld = draw.worldTransform();
        Color matLin = mat.baseColor().toLinearSRGB();
        boolean hasColors = instances.hasColors();
        int count = instances.instanceCount();
        for (int k = 0; k < count; k++) {
            Mat4 world = parentWorld.multiply(instances.matrixAt(k));
            packUniform(uniformStage, (long) slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES,
                    world, vp, camPos, lights, mat, keyLin, skyLin, gndLin, false);
            Color combined = hasColors
                    ? Color.linearSRGB(
                            matLin.c0() * instances.colorFloat(k, 0),
                            matLin.c1() * instances.colorFloat(k, 1),
                            matLin.c2() * instances.colorFloat(k, 2),
                            matLin.alpha() * instances.colorFloat(k, 3))
                    : mat.baseColor();
            prepareMeshAndTexture(mesh, combined, mat.albedoTexture(), completedFence);
            slot++;
        }
        return slot;
    }

    /// Issues one or more legacy {@link GPU3DCapability#drawMesh3D} calls for {@code draw}.
    private int drawLegacyEntry(GPU3DCapability cap3d, Scene3DFlattener.FlattenedDraw draw,
                                GPUBuffer ubo, int slot) {
        Mesh3D mesh = draw.mesh();
        Material3D mat = draw.material();
        @Nullable Texture3D texAsset = mat.albedoTexture();
        @Nullable GPUTexture gpuTex = texAsset == null
                ? null
                : Objects.requireNonNull(textureCache.get(texAsset.id())).texture();
        GPUFilterMode filter = texAsset == null ? GPUFilterMode.LINEAR : texAsset.filterMode();
        GPUBlendState blend = mat.transparent() ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;

        @Nullable InstanceBuffer3D instances = draw.instances();
        if (instances == null) {
            MeshKey key = new MeshKey(mesh.revisionId(), mat.baseColor().toRGBA8());
            CachedMesh cached = Objects.requireNonNull(meshCache.get(key));
            cap3d.drawMesh3D(
                    mat.pipelineKind(), blend, mat.depthState(), mat.cullMode(), mesh.topology(),
                    cached.vertexBuffer(), 0, cached.vertexCount(),
                    cached.indexBuffer(), 0, cached.indexCount(),
                    ubo, slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES, gpuTex, filter);
            return slot + 1;
        }
        Color matLin = mat.baseColor().toLinearSRGB();
        boolean hasColors = instances.hasColors();
        int count = instances.instanceCount();
        for (int k = 0; k < count; k++) {
            Color combined = hasColors
                    ? Color.linearSRGB(
                            matLin.c0() * instances.colorFloat(k, 0),
                            matLin.c1() * instances.colorFloat(k, 1),
                            matLin.c2() * instances.colorFloat(k, 2),
                            matLin.alpha() * instances.colorFloat(k, 3))
                    : mat.baseColor();
            MeshKey key = new MeshKey(mesh.revisionId(), combined.toRGBA8());
            CachedMesh cached = Objects.requireNonNull(meshCache.get(key));
            cap3d.drawMesh3D(
                    mat.pipelineKind(), blend, mat.depthState(), mat.cullMode(), mesh.topology(),
                    cached.vertexBuffer(), 0, cached.vertexCount(),
                    cached.indexBuffer(), 0, cached.indexCount(),
                    ubo, slot * GPU3DPipelineKind.UNIFORM_SIZE_BYTES, gpuTex, filter);
            slot++;
        }
        return slot;
    }

    /// Ensures the legacy uniform buffer and heap staging array can hold at least {@code slots} 256-byte entries.
    private void ensureUniformBuffer(int slots) {
        if (uniformBuffer != null && uniformCapacitySlots >= slots) return;
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
        }
        int nextCap = Math.max(8, Integer.highestOneBit(slots - 1) << 1);
        long byteSize = (long) nextCap * GPU3DPipelineKind.UNIFORM_SIZE_BYTES;
        uniformBuffer = device.createBuffer(new GPUBufferDescriptor(
                byteSize, GPUBufferUsage.UNIFORM.mask(), true, "Mesh3dUniforms"));
        uniformCapacitySlots = nextCap;
        if (uniformStageBytes.length < byteSize) {
            uniformStageBytes = new byte[Math.toIntExact(byteSize)];
            uniformStage = MemorySegment.ofArray(uniformStageBytes);
        }
    }

    /// Packs one 256-byte std140 {@code Mesh3dUniforms} block matching {@code Oruto3DShaders}.
    private static void packUniform(MemorySegment dst, long base, Mat4 world, Mat4 vp, Vec3 camPos,
                                    LightRig3D lights, Material3D mat, Color keyLin, Color skyLin,
                                    Color gndLin, boolean instanced) {
        if (instanced) {
            // Instanced vertex shaders evaluate VP * (M_inst * pos), so mvp0..3 carries VP directly.
            vp.writeRows(dst, base);
            Mat4.IDENTITY.writeRows(dst, base + 64L);
            Mat4.IDENTITY.writeNormalRows(dst, base + 128L);
        } else {
            Mat4 mvp = vp.multiply(world);
            mvp.writeRows(dst, base);
            world.writeRows(dst, base + 64L);
            world.writeNormalRows(dst, base + 128L);
        }
        // Pack world-space camera position in normalMat0..2.w so orthographic and perspective lighting agree.
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 140L, camPos.x());
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 156L, camPos.y());
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, base + 172L, camPos.z());

        Vec3 lDir = lights.keyDirection();
        writeVec4(dst, base + 176L, lDir.x(), lDir.y(), lDir.z(), 0f);
        writeVec4(dst, base + 192L, keyLin.c0(), keyLin.c1(), keyLin.c2(), lights.keyIntensity());
        writeVec4(dst, base + 208L, skyLin.c0(), skyLin.c1(), skyLin.c2(), lights.ambientIntensity());
        writeVec4(dst, base + 224L, gndLin.c0(), gndLin.c1(), gndLin.c2(), 0f);

        float useTex = mat.albedoTexture() != null ? 1f : 0f;
        writeVec4(dst, base + 240L, mat.specularStrength(), mat.shininess(), useTex, mat.alphaCutoff());
    }

    /// Writes a packed {@code vec4} into {@code dst}.
    private static void writeVec4(MemorySegment dst, long offset, float x, float y, float z, float w) {
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset, x);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 4L, y);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 8L, z);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 12L, w);
    }

    /// Uploads and caches mesh buffers, albedo textures, instance buffers, and translucent sorted index buffers.
    private void prepareDrawResources(Scene3DFlattener.FlattenedDraw draw, Vec3 camPos, long completedFence) {
        Mesh3D mesh = draw.mesh();
        Material3D mat = draw.material();
        prepareMeshAndTexture(mesh, mat.baseColor(), mat.albedoTexture(), completedFence);

        @Nullable InstanceBuffer3D instances = draw.instances();
        if (instances != null) {
            Mat4 parentWorld = draw.worldTransform();
            boolean identity = isIdentity(parentWorld);
            InstanceCacheKey instKey = new InstanceCacheKey(
                    instances.revisionId(),
                    identity ? ParentTransformKey.IDENTITY : ParentTransformKey.of(parentWorld));
            seenInstances.add(instKey);
            @Nullable CachedInstanceBuffer cachedInst = instanceBufferCache.get(instKey);
            if (cachedInst == null) {
                cachedInst = uploadInstanceBuffer(instances, parentWorld, identity);
                instanceBufferCache.put(instKey, cachedInst);
            }
            cachedInst.touch(frameCounter, completedFence);
        } else if (isSortableTranslucent(mesh, mat)) {
            SortKey sortKey = new SortKey(draw.id(), mesh.revisionId());
            seenSorts.add(sortKey);
            @Nullable CachedSortBuffer cachedSort = sortBufferCache.get(sortKey);
            if (cachedSort == null) {
                GPUBuffer sortedIB = device.createBuffer(new GPUBufferDescriptor(
                        mesh.indexByteSize(), GPUBufferUsage.INDEX.mask(), true, "Mesh3dSortedIB"));
                cachedSort = new CachedSortBuffer(sortedIB);
                sortBufferCache.put(sortKey, cachedSort);
            }
            boolean reSorted = cachedSort.sortState.sortIfNeeded(mesh, draw.worldTransform(), camPos);
            if (reSorted || !cachedSort.uploaded) {
                cachedSort.indexBuffer.upload(
                        MemorySegment.ofArray(cachedSort.sortState.sortedIndices()), 0L, 0L, mesh.indexByteSize());
                cachedSort.uploaded = true;
            }
            cachedSort.touch(frameCounter, completedFence);
        }
    }

    /// Uploads and caches mesh geometry and optional albedo texture.
    private void prepareMeshAndTexture(Mesh3D mesh, Color baseColor, @Nullable Texture3D tex, long completedFence) {
        int tintRGBA = baseColor.toRGBA8();
        MeshKey key = new MeshKey(mesh.revisionId(), tintRGBA);
        seenMeshes.add(key);
        @Nullable CachedMesh cachedMesh = meshCache.get(key);
        if (cachedMesh == null) {
            cachedMesh = uploadMesh(mesh, baseColor);
            meshCache.put(key, cachedMesh);
        }
        cachedMesh.touch(frameCounter, completedFence);
        if (tex != null) {
            seenTextures.add(tex.id());
            @Nullable CachedTexture cachedTex = textureCache.get(tex.id());
            if (cachedTex == null) {
                cachedTex = uploadTexture(tex);
                textureCache.put(tex.id(), cachedTex);
            }
            cachedTex.touch(frameCounter, completedFence);
        }
    }

    /// Returns whether a non-instanced draw should maintain a camera-relative sorted index buffer.
    private static boolean isSortableTranslucent(Mesh3D mesh, Material3D mat) {
        return mat.transparent()
                && mesh.topology() == GPUTopology.TRIANGLES
                && mesh.indexCount() >= MIN_SORTABLE_INDICES;
    }

    /// Returns the cache key for {@code instances} under {@code parentWorld}.
    private static InstanceCacheKey instanceCacheKey(InstanceBuffer3D instances, Mat4 parentWorld) {
        return new InstanceCacheKey(
                instances.revisionId(),
                isIdentity(parentWorld) ? ParentTransformKey.IDENTITY : ParentTransformKey.of(parentWorld));
    }

    /// Returns {@code true} when {@code m} is exactly equal to the identity matrix.
    private static boolean isIdentity(Mat4 m) {
        if (m == Mat4.IDENTITY) return true;
        return m.m00 == 1f && m.m01 == 0f && m.m02 == 0f && m.m03 == 0f
                && m.m10 == 0f && m.m11 == 1f && m.m12 == 0f && m.m13 == 0f
                && m.m20 == 0f && m.m21 == 0f && m.m22 == 1f && m.m23 == 0f
                && m.m30 == 0f && m.m31 == 0f && m.m32 == 0f && m.m33 == 1f;
    }

    /// Packs and uploads an 80-byte-per-instance GPU vertex stream (applying {@code parentWorld} when non-identity).
    private CachedInstanceBuffer uploadInstanceBuffer(InstanceBuffer3D instances, Mat4 parentWorld, boolean identity) {
        long byteSize = instances.packedByteSize();
        int needed = Math.toIntExact(byteSize);
        if (instanceStageBytes.length < needed) {
            instanceStageBytes = new byte[Math.max(instanceStageBytes.length * 2, needed)];
            instanceStage = MemorySegment.ofArray(instanceStageBytes);
        }
        if (identity) {
            instances.writePacked80(instanceStage, 0L);
        } else {
            int count = instances.instanceCount();
            boolean hasColors = instances.hasColors();
            long cursor = 0L;
            for (int i = 0; i < count; i++) {
                Mat4 world = parentWorld.multiply(instances.matrixAt(i));
                world.writeRows(instanceStage, cursor);
                if (hasColors) {
                    writeVec4(instanceStage, cursor + 64L,
                            instances.colorFloat(i, 0),
                            instances.colorFloat(i, 1),
                            instances.colorFloat(i, 2),
                            instances.colorFloat(i, 3));
                } else {
                    writeVec4(instanceStage, cursor + 64L, 1f, 1f, 1f, 1f);
                }
                cursor += InstanceBuffer3D.INSTANCE_STRIDE_BYTES;
            }
        }
        int usage = GPUBufferUsage.INSTANCE.mask() | GPUBufferUsage.VERTEX.mask();
        GPUBuffer buffer = device.createBuffer(new GPUBufferDescriptor(byteSize, usage, true, "Mesh3dInstances"));
        try {
            buffer.upload(instanceStage, 0L, 0L, byteSize);
            return new CachedInstanceBuffer(buffer, instances.instanceCount());
        } catch (RuntimeException | Error ex) {
            buffer.close();
            throw ex;
        }
    }

    /// Uploads a mesh (optionally multiplying vertex colors by {@code baseColor} when non-white).
    private CachedMesh uploadMesh(Mesh3D mesh, Color baseColor) {
        long vBytes = mesh.vertexByteSize();
        long iBytes = mesh.indexByteSize();
        GPUBuffer vb = device.createBuffer(new GPUBufferDescriptor(
                vBytes, GPUBufferUsage.VERTEX.mask(), true, "Mesh3dVB"));
        GPUBuffer ib = device.createBuffer(new GPUBufferDescriptor(
                iBytes, GPUBufferUsage.INDEX.mask(), true, "Mesh3dIB"));
        try {
            float[] vertices = mesh.vertexData();
            if (baseColor.toRGBA8() != 0xffff_ffff) {
                Color tint = baseColor.toLinearSRGB();
                // The final four lanes hold linear RGBA in the private vertex copy.
                for (int i = Mesh3D.FLOATS_PER_VERTEX - 4; i < vertices.length; i += Mesh3D.FLOATS_PER_VERTEX) {
                    vertices[i] *= tint.c0();
                    vertices[i + 1] *= tint.c1();
                    vertices[i + 2] *= tint.c2();
                    vertices[i + 3] *= tint.alpha();
                }
            }
            vb.upload(MemorySegment.ofArray(vertices), 0L, 0L, vBytes);
            ib.upload(MemorySegment.ofArray(mesh.indices()), 0L, 0L, iBytes);
            return new CachedMesh(vb, ib, mesh.vertexCount(), mesh.indexCount());
        } catch (RuntimeException | Error ex) {
            vb.close();
            ib.close();
            throw ex;
        }
    }

    /// Uploads an RGBA8 texture asset to the GPU.
    private CachedTexture uploadTexture(Texture3D texture) {
        GPUTexture gpuTex = device.createTexture(new GPUTextureDescriptor(
                texture.width(), texture.height(), GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "Mesh3dAlbedo"));
        try {
            byte[] raw = texture.rawPixels();
            gpuTex.uploadRegion(0, 0, texture.width(), texture.height(), MemorySegment.ofArray(raw), texture.width() * 4);
            return new CachedTexture(gpuTex);
        } catch (RuntimeException | Error ex) {
            gpuTex.close();
            throw ex;
        }
    }

    /// Reclaims unused cached resources once both frame age and completed fence have safely advanced.
    private void sweepRetired(long completedFence) {
        if (meshCache.size() > seenMeshes.size()) {
            var meshIt = meshCache.entrySet().iterator();
            while (meshIt.hasNext()) {
                var entry = meshIt.next();
                CachedMesh cm = entry.getValue();
                if (!seenMeshes.contains(entry.getKey())
                        && frameCounter - cm.lastFrame >= 4L
                        && completedFence >= cm.lastSubmitCompletedFence + 3L) {
                    cm.close();
                    meshIt.remove();
                }
            }
        }
        if (instanceBufferCache.size() > seenInstances.size()) {
            var instIt = instanceBufferCache.entrySet().iterator();
            while (instIt.hasNext()) {
                var entry = instIt.next();
                CachedInstanceBuffer ci = entry.getValue();
                if (!seenInstances.contains(entry.getKey())
                        && frameCounter - ci.lastFrame >= 4L
                        && completedFence >= ci.lastSubmitCompletedFence + 3L) {
                    ci.buffer.close();
                    instIt.remove();
                }
            }
        }
        if (sortBufferCache.size() > seenSorts.size()) {
            var sortIt = sortBufferCache.entrySet().iterator();
            while (sortIt.hasNext()) {
                var entry = sortIt.next();
                CachedSortBuffer cs = entry.getValue();
                if (!seenSorts.contains(entry.getKey())
                        && frameCounter - cs.lastFrame >= 4L
                        && completedFence >= cs.lastSubmitCompletedFence + 3L) {
                    cs.indexBuffer.close();
                    sortIt.remove();
                }
            }
        }
        Set<Long> evictedTextures = null;
        if (textureCache.size() > seenTextures.size()) {
            var texIt = textureCache.entrySet().iterator();
            while (texIt.hasNext()) {
                var entry = texIt.next();
                CachedTexture ct = entry.getValue();
                if (!seenTextures.contains(entry.getKey())
                        && frameCounter - ct.lastFrame >= 4L
                        && completedFence >= ct.lastSubmitCompletedFence + 3L) {
                    ct.texture().close();
                    texIt.remove();
                    if (evictedTextures == null) {
                        evictedTextures = new HashSet<>();
                    }
                    evictedTextures.add(entry.getKey());
                }
            }
        }
        if (bindGroupCache.size() > seenBindGroups.size() || evictedTextures != null) {
            var bgIt = bindGroupCache.entrySet().iterator();
            while (bgIt.hasNext()) {
                var entry = bgIt.next();
                BindGroupKey key = entry.getKey();
                CachedBindGroup cbg = entry.getValue();
                boolean texEvicted = evictedTextures != null && evictedTextures.contains(key.textureId());
                boolean stale = !seenBindGroups.contains(key)
                        && frameCounter - cbg.lastFrame >= 4L
                        && completedFence >= cbg.lastSubmitCompletedFence + 3L;
                if (texEvicted || stale) {
                    cbg.bindGroup.close();
                    bgIt.remove();
                }
            }
        }
    }

    /// Drops cached meshes, textures, instance buffers, sort buffers, and bind groups not used in the latest scene.
    /// Call only after the GPU queue has drained past prior submissions.
    public void trimUnused() {
        var meshIt = meshCache.entrySet().iterator();
        while (meshIt.hasNext()) {
            var entry = meshIt.next();
            if (!seenMeshes.contains(entry.getKey())) {
                entry.getValue().close();
                meshIt.remove();
            }
        }
        var instIt = instanceBufferCache.entrySet().iterator();
        while (instIt.hasNext()) {
            var entry = instIt.next();
            if (!seenInstances.contains(entry.getKey())) {
                entry.getValue().buffer.close();
                instIt.remove();
            }
        }
        var sortIt = sortBufferCache.entrySet().iterator();
        while (sortIt.hasNext()) {
            var entry = sortIt.next();
            if (!seenSorts.contains(entry.getKey())) {
                entry.getValue().indexBuffer.close();
                sortIt.remove();
            }
        }
        var bgIt = bindGroupCache.entrySet().iterator();
        while (bgIt.hasNext()) {
            var entry = bgIt.next();
            if (!seenBindGroups.contains(entry.getKey())) {
                entry.getValue().bindGroup.close();
                bgIt.remove();
            }
        }
        var texIt = textureCache.entrySet().iterator();
        while (texIt.hasNext()) {
            var entry = texIt.next();
            if (!seenTextures.contains(entry.getKey())) {
                entry.getValue().texture().close();
                texIt.remove();
            }
        }
    }

    /// Releases all cached programmable pipelines, bind groups, samplers, ring buffers, meshes, textures, and legacy buffers.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (GPURenderPipeline pipeline : pipelineCache.values()) {
            pipeline.close();
        }
        pipelineCache.clear();
        for (CachedBindGroup bg : bindGroupCache.values()) {
            bg.bindGroup.close();
        }
        bindGroupCache.clear();
        if (linearSampler != null) {
            linearSampler.close();
            linearSampler = null;
        }
        if (nearestSampler != null) {
            nearestSampler.close();
            nearestSampler = null;
        }
        if (whiteTexture != null) {
            whiteTexture.close();
            whiteTexture = null;
        }
        if (bindGroupLayout != null) {
            bindGroupLayout.close();
            bindGroupLayout = null;
        }
        if (uniformRing != null) {
            uniformRing.close();
            uniformRing = null;
        }
        for (CachedInstanceBuffer ci : instanceBufferCache.values()) {
            ci.buffer.close();
        }
        instanceBufferCache.clear();
        for (CachedSortBuffer cs : sortBufferCache.values()) {
            cs.indexBuffer.close();
        }
        sortBufferCache.clear();
        for (CachedMesh mesh : meshCache.values()) {
            mesh.close();
        }
        meshCache.clear();
        for (CachedTexture tex : textureCache.values()) {
            tex.texture().close();
        }
        textureCache.clear();
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
            uniformCapacitySlots = 0;
        }
        Arrays.fill(drawAllocations, null);
        flattener.clear();
    }

    /// Cache key pairing immutable mesh revision ID with tint color.
    @NotNullByDefault
    private record MeshKey(long revisionId, int tintRGBA8) {}

    /// Value-based cache key capturing a parent world transform matrix.
    @NotNullByDefault
    private record ParentTransformKey(
            float m00, float m01, float m02, float m03,
            float m10, float m11, float m12, float m13,
            float m20, float m21, float m22, float m23,
            float m30, float m31, float m32, float m33
    ) {
        /// Shared key for identity parent transforms.
        static final ParentTransformKey IDENTITY = new ParentTransformKey(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f);

        /// Copies all 16 row-major coefficients from {@code m}.
        static ParentTransformKey of(Mat4 m) {
            return new ParentTransformKey(
                    m.m00, m.m01, m.m02, m.m03,
                    m.m10, m.m11, m.m12, m.m13,
                    m.m20, m.m21, m.m22, m.m23,
                    m.m30, m.m31, m.m32, m.m33);
        }
    }

    /// Cache key pairing {@link InstanceBuffer3D#revisionId()} with parent world transform.
    @NotNullByDefault
    private record InstanceCacheKey(long revisionId, ParentTransformKey parentWorld) {}

    /// Cache key for per-node translucent triangle sort state.
    @NotNullByDefault
    private record SortKey(String nodeId, long meshRevisionId) {}

    /// Cache key identifying a programmable {@link GPURenderPipeline} variant.
    @NotNullByDefault
    private record PipelineKey(
            boolean lit,
            boolean instanced,
            GPUTopology topology,
            GPUCullMode cullMode,
            GPUDepthState depthState,
            GPUBlendState blendState,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {}

    /// Cache key identifying a set-0 {@link GPUBindGroup} binding a ring slice buffer, texture, and sampler filter.
    @NotNullByDefault
    private record BindGroupKey(GPUBuffer uniformBuffer, long textureId, GPUFilterMode filterMode) {}

    /// Uploaded GPU vertex + index buffers for one mesh variant.
    @NotNullByDefault
    private static final class CachedMesh implements AutoCloseable {
        /// Uploaded canonical vertex buffer.
        private final GPUBuffer vertexBuffer;
        /// Uploaded uint32 index buffer.
        private final GPUBuffer indexBuffer;
        /// Vertex count stored in {@link #vertexBuffer}.
        private final int vertexCount;
        /// Index count stored in {@link #indexBuffer}.
        private final int indexCount;
        /// Last frame counter touching this entry.
        private long lastFrame;
        /// Completed fence observed when this entry was last used.
        private long lastSubmitCompletedFence;

        /// Creates a tracked mesh cache entry.
        CachedMesh(GPUBuffer vertexBuffer, GPUBuffer indexBuffer, int vertexCount, int indexCount) {
            this.vertexBuffer = vertexBuffer;
            this.indexBuffer = indexBuffer;
            this.vertexCount = vertexCount;
            this.indexCount = indexCount;
        }

        /// Returns the vertex buffer.
        GPUBuffer vertexBuffer() { return vertexBuffer; }

        /// Returns the index buffer.
        GPUBuffer indexBuffer() { return indexBuffer; }

        /// Returns the vertex count.
        int vertexCount() { return vertexCount; }

        /// Returns the index count.
        int indexCount() { return indexCount; }

        /// Records usage frame and fence for deferred eviction.
        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }

        /// Releases both GPU buffers.
        @Override
        public void close() {
            try (vertexBuffer; indexBuffer) {
                // Close both handles even if one throws.
            }
        }
    }

    /// Uploaded GPU albedo texture handle.
    @NotNullByDefault
    private static final class CachedTexture {
        /// GPU texture resource.
        private final GPUTexture texture;
        /// Last frame counter touching this entry.
        private long lastFrame;
        /// Completed fence observed when this entry was last used.
        private long lastSubmitCompletedFence;

        /// Creates a tracked texture cache entry.
        CachedTexture(GPUTexture texture) {
            this.texture = texture;
        }

        /// Returns the GPU texture.
        GPUTexture texture() { return texture; }

        /// Records usage frame and fence for deferred eviction.
        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }

    /// Uploaded per-instance GPU buffer tracking instance count and eviction timestamps.
    @NotNullByDefault
    private static final class CachedInstanceBuffer {
        /// Packed 80-byte-per-instance vertex buffer bound at slot 1.
        final GPUBuffer buffer;
        /// Number of instances stored in {@link #buffer}.
        final int instanceCount;
        /// Last frame counter touching this entry.
        long lastFrame;
        /// Completed fence observed when this entry was last used.
        long lastSubmitCompletedFence;

        /// Creates a tracked instance buffer cache entry.
        CachedInstanceBuffer(GPUBuffer buffer, int instanceCount) {
            this.buffer = buffer;
            this.instanceCount = instanceCount;
        }

        /// Returns the number of uploaded instances.
        int instanceCount() { return instanceCount; }

        /// Records usage frame and fence for deferred eviction.
        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }

    /// Reusable dynamic index buffer paired with a camera-relative {@link MeshSortState}.
    @NotNullByDefault
    private static final class CachedSortBuffer {
        /// Sorter tracking previous local camera position and sorted triangle indices.
        final MeshSortState sortState = new MeshSortState();
        /// GPU index buffer updated only when {@link #sortState} re-sorts.
        final GPUBuffer indexBuffer;
        /// Whether initial sorted indices have been uploaded.
        boolean uploaded;
        /// Last frame counter touching this entry.
        long lastFrame;
        /// Completed fence observed when this entry was last used.
        long lastSubmitCompletedFence;

        /// Creates a tracked sorted index buffer entry.
        CachedSortBuffer(GPUBuffer indexBuffer) {
            this.indexBuffer = indexBuffer;
        }

        /// Records usage frame and fence for deferred eviction.
        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }

    /// Cached set-0 bind group tracking eviction timestamps.
    @NotNullByDefault
    private static final class CachedBindGroup {
        /// Bound group handle.
        final GPUBindGroup bindGroup;
        /// Last frame counter touching this entry.
        long lastFrame;
        /// Completed fence observed when this entry was last used.
        long lastSubmitCompletedFence;

        /// Creates a tracked bind group cache entry.
        CachedBindGroup(GPUBindGroup bindGroup) {
            this.bindGroup = bindGroup;
        }

        /// Records usage frame and fence for deferred eviction.
        void touch(long frame, long completedFence) {
            this.lastFrame = frame;
            this.lastSubmitCompletedFence = completedFence;
        }
    }
}
