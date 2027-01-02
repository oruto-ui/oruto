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
import org.glavo.oruto.render.gpu.graph.RGResourceState;
import org.glavo.oruto.render.gpu.graph.RGTextureDesc;
import org.glavo.oruto.render.gpu.graph.RGTextureHandle;
import org.glavo.oruto.render.gpu.graph.RGTransientPool;
import org.glavo.oruto.render.gpu.graph.RenderGraph;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshSortState;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPU3DCapability;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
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
import org.glavo.oruto.spi.gpu.GPUCompareOp;
import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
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
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Hardware Z-buffered 3D scene renderer scheduled through {@link RenderGraph} and {@link RGTransientPool}.
///
/// Prefers the programmable RHI ({@link GPUProgrammableDevice} and {@link GPUProgrammableEncoder}) supporting:
/// <ul>
///   <li>Legacy Blinn-Phong draws ({@code material.pbr() == false}) with hardware instancing and sorted translucency.</li>
///   <li>Metallic-roughness PBR draws ({@code material.pbr() == true}) with multi-light rigs (up to 4 punctual lights),
///       tangent-space normal mapping, fog, ACES/Khronos Neutral tone mapping, and analytical split-sum octahedral IBL.</li>
///   <li>Optional compute prefilter pass ({@code IBLPrefilterComputePass}) for procedural {@link Environment3D.Kind#STUDIO}
///       and {@link Environment3D.Kind#NEUTRAL} environments when {@code supportsCompute() == true}, with transparent CPU
///       {@link Environment3D#octahedralAtlas()} upload fallback otherwise.</li>
///   <li>Single key-light soft shadow pass ({@code ShadowDepthPass}) using transient {@link GPUTextureFormat#DEPTH32_FLOAT}
///       targets pooled by {@link RGTransientPool}, automatically culled by {@link RenderGraph} when no directional light
///       has {@code castShadow == true}.</li>
/// </ul>
///
/// Falls back cleanly to legacy {@link GPU3DCapability} for minimal backends without programmable pipelines.
@NotNullByDefault
public final class GPU3DSceneRenderer implements AutoCloseable {
    /// Default shadow map width and height in texels.
    public static final int DEFAULT_SHADOW_MAP_SIZE = 1024;
    /// Minimum supported power-of-two shadow map resolution.
    public static final int MIN_SHADOW_MAP_SIZE = 256;
    /// Maximum supported power-of-two shadow map resolution.
    public static final int MAX_SHADOW_MAP_SIZE = 2048;

    /// Minimum number of base ring slices allocated for dynamic uniform uploads.
    private static final int UNIFORM_RING_MIN_SLICES = 64;
    /// Sentinel texture cache key representing the 1x1 white fallback texture.
    private static final long WHITE_TEXTURE_KEY = 0L;
    /// Sentinel texture cache key representing the 1x1 flat tangent-space normal fallback texture.
    private static final long DEFAULT_NORMAL_TEXTURE_KEY = -1L;
    /// Minimum index count required for camera-relative triangle re-sorting (at least two triangles).
    private static final int MIN_SORTABLE_INDICES = 6;
    /// Float stride of the packed 80-byte PBR vertex format ({@code 5 x vec4}).
    private static final int PBR_FLOATS_PER_VERTEX = 20;

    /// Device bound to this renderer's cached GPU resources.
    private final GPUDevice device;
    /// Device generation identity used to detect backend switches or device recreation.
    private final long deviceGeneration;
    /// Owned transient pool backing shadow depth maps and other graph-managed temporaries.
    private final RGTransientPool transientPool;
    /// Reusable render graph scheduling IBL, shadow, opaque, and translucent passes.
    private final RenderGraph renderGraph;
    /// Reusable scene-graph flattener preserving zero steady-state allocations.
    private final Scene3DFlattener flattener = new Scene3DFlattener();
    /// Cached deduplicated wireframe meshes for {@code WIREFRAME} and {@code SHADED_WIREFRAME} modes.
    private final WireframeMeshCache wireframeCache = new WireframeMeshCache();
    /// Default edge color for {@link Viewport3DShadingMode#WIREFRAME}.
    private static final Color WIREFRAME_COLOR = Color.srgb(0.92f, 0.96f, 1.0f);
    /// Subtle edge color for {@link Viewport3DShadingMode#SHADED_WIREFRAME}.
    private static final Color WIREFRAME_OVERLAY_COLOR = Color.srgb(0.08f, 0.12f, 0.18f, 0.65f);
    /// Reusable unlit wireframe material for {@link Viewport3DShadingMode#WIREFRAME}.
    private static final Material3D WIREFRAME_MATERIAL = Material3D.builder()
            .lit(false)
            .cullMode(GPUCullMode.NONE)
            .depthState(GPUDepthState.READ_WRITE_LESS)
            .build();
    /// Reusable translucent unlit wireframe overlay material for {@link Viewport3DShadingMode#SHADED_WIREFRAME}.
    private static final Material3D WIREFRAME_OVERLAY_MATERIAL = Material3D.builder()
            .lit(false)
            .transparent(true)
            .cullMode(GPUCullMode.NONE)
            .depthState(GPUDepthState.READ_ONLY_LESS_EQUAL)
            .build();

    /// Configured square shadow map resolution (power of two in {@code [256, 2048]}).
    private int shadowMapSize = DEFAULT_SHADOW_MAP_SIZE;
    /// Most recent compiled render-graph statistics snapshot.
    private RenderGraphStats lastRenderGraphStats = RenderGraphStats.EMPTY;

    // --- Geometry, instance, sort, and texture caches ---
    /// Cached legacy 64-byte GPU vertex/index buffers keyed by {@code (meshRevisionId, baseColorRGBA8)}.
    private final Map<MeshKey, CachedMesh> meshCache = new HashMap<>();
    /// Cached 80-byte PBR GPU vertex/index buffers keyed by {@code (meshRevisionId, hasTangents)}.
    private final Map<PBRMeshKey, CachedMesh> pbrMeshCache = new HashMap<>();
    /// Cached GPU textures keyed by {@code (textureId, linearizedSRGB)}.
    private final Map<TextureKey, CachedTexture> textureCache = new HashMap<>();
    /// Cached uploaded per-instance buffers keyed by {@code (instanceRevisionId, parentWorldTransform)}.
    private final Map<InstanceCacheKey, CachedInstanceBuffer> instanceBufferCache = new HashMap<>();
    /// Cached camera-relative sorted index buffers for translucent triangle meshes.
    private final Map<SortKey, CachedSortBuffer> sortBufferCache = new HashMap<>();

    // --- Legacy programmable pipeline & bind-group caches ---
    /// Cached legacy programmable render pipelines keyed by shading/geometry/attachment state.
    private final Map<PipelineKey, GPURenderPipeline> pipelineCache = new HashMap<>();
    /// Cached legacy set-0 bind groups keyed by {@code (ringSliceBuffer, textureId, filterMode)}.
    private final Map<BindGroupKey, CachedBindGroup> bindGroupCache = new HashMap<>();

    // --- PBR & shadow programmable pipeline, sampler, and bind-group caches ---
    /// Cached PBR render pipelines keyed by instancing/geometry/attachment state.
    private final Map<PBRPipelineKey, GPURenderPipeline> pbrPipelineCache = new HashMap<>();
    /// Cached depth-only shadow pipelines keyed by instancing/topology/cull state.
    private final Map<ShadowPipelineKey, GPURenderPipeline> shadowPipelineCache = new HashMap<>();
    /// Cached immutable samplers keyed by {@link GPUSamplerDescriptor}.
    private final Map<GPUSamplerDescriptor, GPUSampler> samplerCache = new HashMap<>();
    /// Cached PBR set-0 (scene) bind groups keyed by {@code (ringSliceBuffer, iblTexture, shadowTexture)}.
    private final Map<PBRSceneBindGroupKey, CachedBindGroup> pbrSceneBindGroupCache = new HashMap<>();
    /// Cached PBR set-1 (draw/material) bind groups.
    private final Map<PBRDrawBindGroupKey, CachedBindGroup> pbrDrawBindGroupCache = new HashMap<>();
    /// Cached shadow set-0/set-1 dynamic uniform bind groups keyed by ring slice buffer.
    private final Map<GPUBuffer, GPUBindGroup> shadowSceneBindGroupCache = new HashMap<>();
    /// Cached shadow set-1 dynamic uniform bind groups keyed by ring slice buffer.
    private final Map<GPUBuffer, GPUBindGroup> shadowDrawBindGroupCache = new HashMap<>();

    // --- Compute IBL atlas caches ---
    /// Persistent compute-prefiltered {@code 256 x 128} IBL textures keyed by procedural environment kind.
    private final Map<Environment3D.Kind, GPUTexture> iblComputeTextures = new HashMap<>();
    /// Persistent 96-byte uniform buffers backing procedural IBL compute dispatches.
    private final Map<Environment3D.Kind, GPUBuffer> iblUniformBuffers = new HashMap<>();
    /// Persistent compute bind groups keyed by procedural environment kind.
    private final Map<Environment3D.Kind, GPUBindGroup> iblBindGroups = new HashMap<>();

    // --- Lazily initialized legacy programmable shader/layout state ---
    /// Lazily initialized legacy programmable resources flag.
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
    /// Shared set-0 bind group layout for legacy programmable pipelines.
    private @Nullable GPUBindGroupLayout bindGroupLayout;
    /// Derived 64-byte per-vertex layout list for non-instanced legacy pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> nonInstancedVertexLayouts;
    /// Derived 64-byte per-vertex + 80-byte per-instance layout list for instanced legacy pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> instancedVertexLayouts;
    /// Reusable linear clamp sampler for albedo/IBL textures.
    private @Nullable GPUSampler linearSampler;
    /// Reusable nearest clamp sampler for albedo textures.
    private @Nullable GPUSampler nearestSampler;
    /// Fallback 1x1 white RGBA8 texture.
    private @Nullable GPUTexture whiteTexture;
    /// Fence-synchronized ring buffer storing aligned uniform slices.
    private @Nullable MappableRingBuffer uniformRing;
    /// Byte alignment applied to each uniform slice allocation.
    private int uniformAlignment;
    /// Monotonic fence estimate stamped on {@link #uniformRing} so slices rotate even before queue submission.
    private long pendingRingFence;

    // --- Lazily initialized PBR & shadow shader/layout state ---
    /// Lazily initialized PBR programmable resources flag.
    private boolean pbrInitialized;
    /// Compiled shader program for {@link Oruto3DShaders#VS_PBR}.
    private @Nullable GPUShaderProgram vsPBR;
    /// Compiled shader program for {@link Oruto3DShaders#FS_PBR}.
    private @Nullable GPUShaderProgram fsPBR;
    /// Compiled shader program for {@link Oruto3DShaders#FS_NORMALS}.
    private @Nullable GPUShaderProgram fsNormals;
    /// Compiled shader program for {@link Oruto3DShaders#VS_PBR_INSTANCED}.
    private @Nullable GPUShaderProgram vsPBRInstanced;
    /// Compiled shader program for {@link Oruto3DShaders#VS_SHADOW_DEPTH}.
    private @Nullable GPUShaderProgram vsShadowDepth;
    /// Compiled shader program for {@link Oruto3DShaders#VS_SHADOW_DEPTH_INSTANCED}.
    private @Nullable GPUShaderProgram vsShadowDepthInstanced;
    /// Set-0 bind group layout for PBR pipelines (scene UBO + IBL + shadow).
    private @Nullable GPUBindGroupLayout pbrSceneLayout;
    /// Set-1 bind group layout for PBR pipelines (draw UBO + 5 PBR textures + sampler).
    private @Nullable GPUBindGroupLayout pbrDrawLayout;
    /// Set-0 bind group layout for depth-only shadow pipelines (scene UBO only).
    private @Nullable GPUBindGroupLayout shadowSceneLayout;
    /// Set-1 bind group layout for depth-only shadow pipelines (draw UBO only).
    private @Nullable GPUBindGroupLayout shadowDrawLayout;
    /// Derived 80-byte per-vertex layout for non-instanced PBR/shadow pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> pbrVertexLayouts;
    /// Derived 80-byte per-vertex + 80-byte per-instance layouts for instanced PBR/shadow pipelines.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> pbrInstancedVertexLayouts;
    /// Hardware PCF comparison sampler bound at set 0 binding 4.
    private @Nullable GPUSampler shadowSampler;
    /// Fallback 1x1 flat tangent-space normal texture {@code (128, 128, 255, 255)}.
    private @Nullable GPUTexture defaultNormalTexture;
    /// Fallback 1x1 {@code DEPTH32_FLOAT} texture bound when shadows are disabled.
    private @Nullable GPUTexture dummyDepthTexture;
    /// Whether {@link #dummyDepthTexture} has been cleared to {@code 1.0f}.
    private boolean dummyDepthCleared;

    // --- Lazily initialized compute IBL prefilter state ---
    /// Lazily initialized compute IBL pipeline flag.
    private boolean iblComputeInitialized;
    /// Set-0 bind group layout for {@link Oruto3DShaders#CS_IBL_PREFILTER}.
    private @Nullable GPUBindGroupLayout iblBindGroupLayout;
    /// Compiled compute pipeline for {@link Oruto3DShaders#CS_IBL_PREFILTER}.
    private @Nullable GPUComputePipeline iblPipeline;

    // --- Lazily initialized InfiniteGrid3D shader/layout/quad state ---
    /// Lazily initialized infinite ground-plane grid flag.
    private boolean gridInitialized;
    /// Compiled shader program for {@link Oruto3DShaders#VS_INFINITE_GRID}.
    private @Nullable GPUShaderProgram vsInfiniteGrid;
    /// Compiled shader program for {@link Oruto3DShaders#FS_INFINITE_GRID}.
    private @Nullable GPUShaderProgram fsInfiniteGrid;
    /// Set-0 bind group layout for {@code InfiniteGridUniforms}.
    private @Nullable GPUBindGroupLayout gridBindGroupLayout;
    /// Derived 16-byte single-stream vertex layout for the unit ground quad.
    private @Nullable @Unmodifiable List<GPUVertexBufferLayout> gridVertexLayouts;
    /// Static 4-vertex unit quad buffer {@code (-1,0,-1)..(+1,0,+1)}.
    private @Nullable GPUBuffer gridVertexBuffer;
    /// Static 6-index triangle list buffer for the unit ground quad.
    private @Nullable GPUBuffer gridIndexBuffer;
    /// Cached infinite-grid pipelines keyed by target color and depth formats.
    private final Map<GridPipelineKey, GPURenderPipeline> gridPipelineCache = new HashMap<>();
    /// Cached infinite-grid dynamic uniform bind groups keyed by ring slice buffer.
    private final Map<GPUBuffer, GPUBindGroup> gridBindGroupCache = new HashMap<>();
    /// Cached unlit full-tile clear quad mesh used by {@link #renderIntoTile}.
    private @Nullable CachedMesh tileClearQuad;
    /// Cached unlit full-tile clear pipelines keyed by target color and depth formats.
    private final Map<GridPipelineKey, GPURenderPipeline> tileClearPipelineCache = new HashMap<>();

    // --- Legacy fallback staging buffers ---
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

    // --- Per-frame scratch lists ---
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
    /// Per-opaque-draw shadow uniform allocations captured during the current shadow pass.
    private MappableRingBuffer.@Nullable RingAllocation[] shadowDrawAllocations = new MappableRingBuffer.RingAllocation[16];

    // --- Per-frame resource touch sets for deferred eviction ---
    /// Legacy mesh keys touched in the latest render call.
    private final Set<MeshKey> seenMeshes = new HashSet<>();
    /// PBR mesh keys touched in the latest render call.
    private final Set<PBRMeshKey> seenPBRMeshes = new HashSet<>();
    /// Texture keys touched in the latest render call.
    private final Set<TextureKey> seenTextures = new HashSet<>();
    /// Instance buffer cache keys touched in the latest render call.
    private final Set<InstanceCacheKey> seenInstances = new HashSet<>();
    /// Translucent sort cache keys touched in the latest render call.
    private final Set<SortKey> seenSorts = new HashSet<>();
    /// Legacy bind group keys touched in the latest render call.
    private final Set<BindGroupKey> seenBindGroups = new HashSet<>();
    /// PBR scene bind group keys touched in the latest render call.
    private final Set<PBRSceneBindGroupKey> seenPBRSceneBindGroups = new HashSet<>();
    /// PBR draw bind group keys touched in the latest render call.
    private final Set<PBRDrawBindGroupKey> seenPBRDrawBindGroups = new HashSet<>();

    /// Monotonic render call counter used for deferred fence-safe cache eviction.
    private long frameCounter;
    /// Whether {@link #close()} has already released resources.
    private boolean closed;

    /// Creates a renderer bound to {@code device} owning its own {@link RGTransientPool} and {@link RenderGraph}.
    public GPU3DSceneRenderer(GPUDevice device) {
        this.device = Objects.requireNonNull(device, "device");
        this.deviceGeneration = device.deviceGeneration();
        this.transientPool = new RGTransientPool(device);
        this.renderGraph = new RenderGraph(this.transientPool);
    }

    /// Returns the bound {@link GPUDevice#deviceGeneration()}.
    public long deviceGeneration() {
        return deviceGeneration;
    }

    /// Returns the most recent compiled {@link RenderGraphStats} recorded for this renderer.
    public RenderGraphStats lastRenderGraphStats() {
        return lastRenderGraphStats;
    }

    /// Returns the owned {@link RGTransientPool} backing transient shadow and scratch allocations.
    public RGTransientPool transientPool() {
        return transientPool;
    }

    /// Returns the configured square shadow map resolution in texels.
    public int shadowMapSize() {
        return shadowMapSize;
    }

    /// Sets the square shadow map resolution (must be a power of two in {@code [256, 2048]}).
    public void setShadowMapSize(int size) {
        if (size < MIN_SHADOW_MAP_SIZE || size > MAX_SHADOW_MAP_SIZE || Integer.bitCount(size) != 1) {
            throw new IllegalArgumentException(
                    "shadowMapSize must be a power of two in [" + MIN_SHADOW_MAP_SIZE + ", "
                            + MAX_SHADOW_MAP_SIZE + "], got " + size);
        }
        this.shadowMapSize = size;
    }

    /// Releases all transient textures and buffers held by {@link #transientPool()} so retained transient VRAM drops to {@code 0 B}.
    public void hibernate() {
        if (closed) return;
        // Close scene bind groups that may reference pooled transient shadow textures before freeing the pool.
        for (CachedBindGroup bg : pbrSceneBindGroupCache.values()) {
            bg.bindGroup.close();
        }
        pbrSceneBindGroupCache.clear();
        seenPBRSceneBindGroups.clear();
        renderGraph.hibernate();
    }

    /// Records a complete hardware Z-buffered 3D frame for {@code scene} with default options into {@code colorTarget}
    /// and {@code depthTarget} by compiling and executing the renderer's internal {@link RenderGraph}.
    public void render(Scene3D scene, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget) {
        render(scene, encoder, colorTarget, depthTarget, RenderOptions3D.DEFAULT);
    }

    /// Records a complete hardware Z-buffered 3D frame for {@code scene} with {@code options} into {@code colorTarget}
    /// and {@code depthTarget} by compiling and executing the renderer's internal {@link RenderGraph}.
    public void render(
            Scene3D scene,
            GPUCommandEncoder encoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            RenderOptions3D options
    ) {
        if (closed) throw new IllegalStateException("GPU3DSceneRenderer is closed");
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(colorTarget, "colorTarget");
        Objects.requireNonNull(depthTarget, "depthTarget");
        Objects.requireNonNull(options, "options");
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

        if (progDevice != null && progEncoder != null) {
            renderGraph.reset();
            RGTextureHandle colorHandle = renderGraph.importTexture(
                    colorTarget, RGResourceState.RENDER_TARGET, RGResourceState.RENDER_TARGET);
            RGTextureHandle depthHandle = renderGraph.importTexture(
                    depthTarget, RGResourceState.DEPTH_WRITE, RGResourceState.DEPTH_WRITE);
            try {
                renderIntoGraphInternal(scene, renderGraph, colorHandle, depthHandle,
                        width, height, colorTarget.format(), depthTarget.format(), progDevice, options);
                renderGraph.compileAndExecute(device, encoder);
                lastRenderGraphStats = renderGraph.lastStats();
            } finally {
                long completedFence = device.completedFence();
                renderGraph.endFrame(completedFence);
                endRingFrameIfActive(completedFence);
                flattener.clear();
            }
        } else {
            beginFrameTracking();
            long completedFence = device.completedFence();
            float aspect = (float) width / (float) height;
            Mat4 vp = scene.camera().viewProjectionMatrix(aspect);
            Vec3 camPos = scene.camera().position();
            int flatCount = flattener.flatten(scene, vp);
            partitionDraws(flatCount, camPos);
            try {
                renderLegacy(scene, encoder, colorTarget, depthTarget, width, height, vp, camPos, completedFence);
            } finally {
                flattener.clear();
            }
        }
    }

    /// Declares this renderer's 3D passes (optional IBL compute, shadow depth, opaque, infinite grid,
    /// translucent, and gizmo overlay) directly inside an outer frame {@link RenderGraph}.
    public void renderIntoGraph(Scene3D scene, RenderGraph graph,
                                RGTextureHandle colorTarget, RGTextureHandle depthTarget) {
        renderIntoGraph(scene, graph, colorTarget, depthTarget, RenderOptions3D.DEFAULT);
    }

    /// Declares this renderer's 3D passes with {@code options} directly inside an outer frame {@link RenderGraph}.
    ///
    /// Pass execution resolves {@code colorTarget} and {@code depthTarget} dimensions and formats dynamically
    /// from {@code RGPassContext}.
    public void renderIntoGraph(Scene3D scene, RenderGraph graph,
                                RGTextureHandle colorTarget, RGTextureHandle depthTarget,
                                RenderOptions3D options) {
        if (closed) throw new IllegalStateException("GPU3DSceneRenderer is closed");
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(colorTarget, "colorTarget");
        Objects.requireNonNull(depthTarget, "depthTarget");
        Objects.requireNonNull(options, "options");
        @Nullable GPUProgrammableDevice progDevice = device.capabilities().supportsProgrammablePipelines()
                ? device.queryCapability(GPUProgrammableDevice.class)
                : null;
        if (progDevice == null) {
            throw new UnsupportedOperationException(
                    "renderIntoGraph requires a GPUDevice supporting GPUProgrammableDevice");
        }
        renderIntoGraphInternal(scene, graph, colorTarget, depthTarget,
                -1, -1, null, null, progDevice, options);
    }

    /// Renders {@code scene} into a fixed sub-rectangle {@code tileViewport} inside a shared color and depth atlas
    /// using scissor clipping and NDC viewport remapping, clearing only the tile's own color and depth pixels.
    void renderIntoTile(
            Scene3D scene,
            GPUCommandEncoder encoder,
            GPUViewport tileViewport,
            GPUTexture colorAtlas,
            GPUTexture depthAtlas,
            RenderOptions3D options
    ) {
        if (closed) throw new IllegalStateException("GPU3DSceneRenderer is closed");
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(tileViewport, "tileViewport");
        Objects.requireNonNull(colorAtlas, "colorAtlas");
        Objects.requireNonNull(depthAtlas, "depthAtlas");
        Objects.requireNonNull(options, "options");
        @Nullable GPUProgrammableDevice progDevice = device.capabilities().supportsProgrammablePipelines()
                ? device.queryCapability(GPUProgrammableDevice.class)
                : null;
        @Nullable GPUProgrammableEncoder progEnc = progDevice != null
                ? encoder.queryCapability(GPUProgrammableEncoder.class)
                : null;
        if (progDevice == null || progEnc == null) {
            throw new UnsupportedOperationException(
                    "renderIntoTile requires a GPUDevice supporting GPUProgrammableDevice");
        }

        beginFrameTracking();
        long completedFence = device.completedFence();
        int atlasW = colorAtlas.width();
        int atlasH = colorAtlas.height();
        float aspect = (float) Math.max(1, tileViewport.width()) / (float) Math.max(1, tileViewport.height());
        Mat4 remap = buildTileViewportRemap(tileViewport, atlasW, atlasH);
        Mat4 tileVP = remap.multiply(scene.camera().viewProjectionMatrix(aspect));
        Vec3 camPos = scene.camera().position();
        LightRig3D effectiveLights = resolveEffectiveLights(scene);

        int flatCount = flattener.flatten(scene, scene.camera().viewProjectionMatrix(aspect));
        partitionDraws(flatCount, camPos);
        ensureProgrammableInitialized(progDevice);
        ensureTileClearResources(progDevice);

        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        int totalDraws = opaqueCount + translucentCount;
        if (drawAllocations.length < Math.max(1, totalDraws)) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, Math.max(1, totalDraws))];
        }
        try {
            // Prepare full-tile color+depth clear quad clipped strictly to tileViewport.
            MappableRingBuffer.RingAllocation clearAlloc = ring.allocate(
                    GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
            Color bgLin = scene.backgroundColor().toLinearSRGB();
            packClearQuadUniform(clearAlloc.mapped(), bgLin);
            Color keyLin = effectiveLights.keyColor().toLinearSRGB();
            Color skyLin = effectiveLights.ambientSky().toLinearSRGB();
            Color gndLin = effectiveLights.ambientGround().toLinearSRGB();
            int slot = 0;
            for (int i = 0; i < opaqueCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
                prepareDrawResources(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), tileVP, camPos, effectiveLights,
                        draw.material(), keyLin, skyLin, gndLin, draw.instances() != null);
                drawAllocations[slot++] = alloc;
            }
            for (int i = 0; i < translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                prepareDrawResources(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), tileVP, camPos, effectiveLights,
                        draw.material(), keyLin, skyLin, gndLin, draw.instances() != null);
                drawAllocations[slot++] = alloc;
            }
            ring.flush();

            GPUTextureFormat colorFormat = colorAtlas.format();
            GPUTextureFormat depthFormat = depthAtlas.format();
            GPURenderPipeline clearPipe = getOrCreateTileClearPipeline(progDevice, colorFormat, depthFormat);
            GPUBindGroup clearBG = getOrCreateBindGroup(progDevice, clearAlloc.buffer(), null, completedFence);
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                        ? flattener.drawAt(opaqueIndices[i])
                        : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
                getOrCreatePipeline(progDevice, draw, colorFormat, depthFormat);
                getOrCreateBindGroup(progDevice, alloc.buffer(), draw.material().albedoTexture(), completedFence);
            }

            GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                    "Thumbnail3DAtlasTilePass",
                    List.of(new GPUColorAttachment(colorAtlas, GPULoadOp.load(), GPUStoreOp.STORE, Color.TRANSPARENT)),
                    new GPUDepthAttachment(depthAtlas, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                    new GPUViewport(0, 0, atlasW, atlasH));
            progEnc.beginProgrammableRenderPass(passDesc);
            try {
                progEnc.setScissor(tileViewport.x(), tileViewport.y(), tileViewport.width(), tileViewport.height());
                CachedMesh quad = Objects.requireNonNull(tileClearQuad);
                progEnc.setPipeline(clearPipe);
                progEnc.setBindGroup(0, clearBG, clearAlloc.offsetBytes());
                progEnc.setVertexBuffer(0, quad.vertexBuffer(), 0L);
                progEnc.setIndexBuffer(quad.indexBuffer(), 0L);
                progEnc.drawIndexed(quad.indexCount(), 1, 0, 0, 0);

                @Nullable GPURenderPipeline boundPipeline = clearPipe;
                int drawSlot = 0;
                for (int i = 0; i < opaqueCount; i++) {
                    Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
                    MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[drawSlot++]);
                    boundPipeline = recordProgrammableDraw(progDevice, progEnc, draw, alloc,
                            colorFormat, depthFormat, boundPipeline, completedFence);
                }
                for (int i = 0; i < translucentCount; i++) {
                    Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                    MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[drawSlot++]);
                    boundPipeline = recordProgrammableDraw(progDevice, progEnc, draw, alloc,
                            colorFormat, depthFormat, boundPipeline, completedFence);
                }
            } finally {
                progEnc.endProgrammableRenderPass();
            }
        } finally {
            Arrays.fill(drawAllocations, 0, totalDraws, null);
            endRingFrameIfActive(completedFence);
            flattener.clear();
        }
    }

    /// Declares all programmable 3D passes inside {@code graph} using either eager dimensions (when positive)
    /// or deferred dimension resolution inside the executing pass callbacks.
    private void renderIntoGraphInternal(
            Scene3D scene,
            RenderGraph graph,
            RGTextureHandle colorTarget,
            RGTextureHandle depthTarget,
            int knownWidth,
            int knownHeight,
            @Nullable GPUTextureFormat knownColorFormat,
            @Nullable GPUTextureFormat knownDepthFormat,
            GPUProgrammableDevice progDevice,
            RenderOptions3D options
    ) {
        beginFrameTracking();
        long completedFence = device.completedFence();
        LightRig3D effectiveLights = resolveEffectiveLights(scene);
        Vec3 camPos = scene.camera().position();
        Viewport3DShadingMode shadingMode = options.shadingMode();
        @Nullable InfiniteGrid3D grid = options.hasVisibleGrid() ? options.infiniteGrid() : null;
        List<Node3D> overlayNodes = options.overlayNodes();
        boolean hasOverlay = !overlayNodes.isEmpty();

        @Nullable Mat4 knownVP = (knownWidth > 0 && knownHeight > 0)
                ? scene.camera().viewProjectionMatrix((float) knownWidth / (float) knownHeight)
                : null;
        int flatCount = flattener.flatten(scene, knownVP);
        partitionDraws(flatCount, camPos);

        boolean normalsMode = shadingMode == Viewport3DShadingMode.NORMALS;
        boolean wireframeOnly = shadingMode == Viewport3DShadingMode.WIREFRAME;
        boolean shadedWireframe = shadingMode == Viewport3DShadingMode.SHADED_WIREFRAME;
        boolean hasPBR = !wireframeOnly && (normalsMode || hasAnyPBRDraw());

        if (!hasPBR) {
            // Pure legacy Blinn-Phong or WIREFRAME path preserves single main pass behavior and shader contracts.
            ensureProgrammableInitialized(progDevice);
            if (grid != null) {
                ensureInfiniteGridInitialized(progDevice);
            }
            graph.addRasterPass(
                    "Oruto3DPass",
                    builder -> {
                        builder.writeColorTarget(colorTarget, GPULoadOp.clear(scene.backgroundColor()));
                        builder.writeDepthTarget(depthTarget, GPULoadOp.clear(Color.BLACK), 1.0f);
                    },
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUTexture colorTex = ctx.texture(colorTarget);
                        GPUTexture depthTex = ctx.texture(depthTarget);
                        int w = knownWidth > 0 ? knownWidth : colorTex.width();
                        int h = knownHeight > 0 ? knownHeight : colorTex.height();
                        Mat4 vp = knownVP != null ? knownVP : scene.camera().viewProjectionMatrix((float) w / (float) h);
                        if (wireframeOnly) {
                            executeWireframeOnlyPass(scene, progDevice, progEnc, colorTex, depthTex,
                                    w, h, vp, camPos, grid, completedFence);
                        } else {
                            executeLegacyProgrammablePass(scene, effectiveLights, progDevice, progEnc,
                                    colorTex, depthTex, w, h, vp, camPos, grid, shadedWireframe, completedFence);
                        }
                        if (!hasOverlay) {
                            endRingFrameIfActive(completedFence);
                            flattener.clear();
                        }
                    });
            if (hasOverlay) {
                addGizmoOverlayPass(graph, colorTarget, depthTarget, scene, overlayNodes,
                        knownWidth, knownHeight, knownVP, progDevice, completedFence);
            }
            return;
        }

        ensureProgrammableInitialized(progDevice);
        ensurePBRInitialized(progDevice);
        if (grid != null) {
            ensureInfiniteGridInitialized(progDevice);
        }

        // Determine active shadow-casting directional light (skipped in NORMALS mode).
        int shadowLightIndex = normalsMode ? -1 : findShadowLightIndex(effectiveLights);
        @Nullable DirectionalLight3D shadowLight = shadowLightIndex >= 0
                ? (DirectionalLight3D) effectiveLights.punctualLights().get(shadowLightIndex)
                : null;
        AABB worldBounds = shadowLight != null ? scene.worldBounds() : AABB.EMPTY;
        boolean hasShadow = shadowLight != null && !worldBounds.isEmpty() && opaqueCount > 0;
        Mat4 shadowVP = hasShadow
                ? ShadowFrustum3D.computeLightViewProjection(worldBounds, shadowLight.direction())
                : Mat4.IDENTITY;
        float shadowNormalBias = hasShadow ? Math.max(0.005f, worldBounds.radius() * 0.004f) : 0.005f;
        float shadowDepthBias = 0.002f;

        // Resolve IBL strategy: optional compute prefilter for procedural STUDIO/NEUTRAL environments.
        @Nullable Environment3D env = normalsMode ? null : effectiveLights.environment();
        boolean needsComputeIBL = env != null
                && device.capabilities().supportsCompute()
                && (env.kind() == Environment3D.Kind.STUDIO || env.kind() == Environment3D.Kind.NEUTRAL)
                && !iblComputeTextures.containsKey(env.kind());

        final @Nullable RGTextureHandle iblHandle;
        final @Nullable Environment3D computeEnv = needsComputeIBL ? env : null;
        if (needsComputeIBL) {
            GPUTexture atlasTex = ensureComputeIBLResources(progDevice, env);
            iblHandle = graph.importTexture(atlasTex, RGResourceState.UNDEFINED, RGResourceState.SHADER_READ);
            graph.addComputePass(
                    "IBLPrefilterComputePass",
                    builder -> builder.writeStorageTexture(iblHandle),
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUComputePipeline pipeline = Objects.requireNonNull(iblPipeline);
                        GPUBindGroup group = Objects.requireNonNull(iblBindGroups.get(computeEnv.kind()));
                        progEnc.beginComputePass("IBLPrefilterComputePass");
                        progEnc.setComputePipeline(pipeline);
                        progEnc.setComputeBindGroup(0, group);
                        progEnc.dispatchWorkgroups(
                                Environment3D.ATLAS_WIDTH / 8,
                                Environment3D.ATLAS_HEIGHT / 8,
                                1);
                        progEnc.endComputePass();
                    });
        } else {
            iblHandle = null;
        }

        // Shadow depth pass: live when a directional light casts shadows; otherwise declared without readers so
        // RenderGraph automatically culls it with zero physical shadow allocations.
        final @Nullable RGTextureHandle shadowHandle;
        if (hasShadow) {
            shadowHandle = graph.createTransientTexture(new RGTextureDesc(
                    shadowMapSize, shadowMapSize, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(),
                    "ShadowDepthMap"));
            graph.addRasterPass(
                    "ShadowDepthPass",
                    builder -> builder.writeDepthTarget(shadowHandle, GPULoadOp.clear(Color.BLACK), 1.0f),
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUTexture shadowTex = ctx.texture(shadowHandle);
                        executeShadowDepthPass(progDevice, progEnc, shadowTex, shadowVP, completedFence);
                    });
        } else {
            shadowHandle = null;
            RGTextureHandle culledShadow = graph.createTransientTexture(new RGTextureDesc(
                    shadowMapSize, shadowMapSize, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(),
                    "ShadowDepthMap"));
            graph.addRasterPass(
                    "ShadowDepthPass",
                    builder -> builder.writeDepthTarget(culledShadow, GPULoadOp.clear(Color.BLACK), 1.0f),
                    (ctx, enc) -> {
                        // Intentionally unused: RenderGraph culls this pass when no reader references culledShadow.
                    });
        }

        // Capture shared per-frame execution state for PBROpaquePass and PBRTranslucentPass.
        PBRFrameState frameState = new PBRFrameState(
                scene, effectiveLights, env, camPos, shadowLightIndex, hasShadow, shadowVP,
                shadowDepthBias, shadowNormalBias, knownWidth, knownHeight, knownVP,
                knownColorFormat, knownDepthFormat, normalsMode, completedFence);

        final boolean hasGrid = grid != null;
        final boolean hasTranslucent = translucentCount > 0;
        final boolean finishAfterOpaque = !hasGrid && !hasTranslucent && !shadedWireframe && !hasOverlay;

        // Pass 2: PBROpaquePass (always executes to clear color and depth targets even when opaqueCount == 0).
        graph.addRasterPass(
                "PBROpaquePass",
                builder -> {
                    builder.writeColorTarget(colorTarget, GPULoadOp.clear(scene.backgroundColor()));
                    builder.writeDepthTarget(depthTarget, GPULoadOp.clear(Color.BLACK), 1.0f);
                    if (shadowHandle != null) {
                        builder.readTexture(shadowHandle);
                    }
                    if (iblHandle != null) {
                        builder.readTexture(iblHandle);
                    }
                },
                (ctx, enc) -> {
                    @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                    if (progEnc == null) {
                        throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                    }
                    GPUTexture colorTex = ctx.texture(colorTarget);
                    GPUTexture depthTex = ctx.texture(depthTarget);
                    @Nullable GPUTexture shadowTex = shadowHandle != null ? ctx.texture(shadowHandle) : null;
                    @Nullable GPUTexture iblTex = iblHandle != null ? ctx.texture(iblHandle) : null;
                    frameState.ensurePrepared(this, progDevice, progEnc, colorTex, depthTex, shadowTex, iblTex);
                    executePBRColorPass(progDevice, progEnc, "PBROpaquePass",
                            colorTex, depthTex, true, frameState);
                    if (finishAfterOpaque) {
                        frameState.finish();
                        endRingFrameIfActive(completedFence);
                        flattener.clear();
                    }
                });

        // Optional InfiniteGridPass after opaque geometry and before translucent draws (read-only depth test).
        if (hasGrid) {
            final InfiniteGrid3D activeGrid = Objects.requireNonNull(grid);
            final boolean finishAfterGrid = !hasTranslucent && !shadedWireframe && !hasOverlay;
            graph.addRasterPass(
                    "InfiniteGridPass",
                    builder -> {
                        builder.writeColorTarget(colorTarget, GPULoadOp.load());
                        builder.writeDepthTarget(depthTarget, GPULoadOp.load(), 1.0f);
                    },
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUTexture colorTex = ctx.texture(colorTarget);
                        GPUTexture depthTex = ctx.texture(depthTarget);
                        int w = colorTex.width();
                        int h = colorTex.height();
                        Mat4 vp = frameState.vp != null
                                ? frameState.vp
                                : scene.camera().viewProjectionMatrix((float) w / (float) h);
                        executeInfiniteGridPass(progDevice, progEnc, colorTex, depthTex, w, h,
                                vp, camPos, activeGrid);
                        if (finishAfterGrid) {
                            frameState.finish();
                            endRingFrameIfActive(completedFence);
                            flattener.clear();
                        }
                    });
        }

        // Pass 3: PBRTranslucentPass (declared only when translucent draws are present).
        if (hasTranslucent) {
            final boolean finishAfterTranslucent = !shadedWireframe && !hasOverlay;
            graph.addRasterPass(
                    "PBRTranslucentPass",
                    builder -> {
                        builder.writeColorTarget(colorTarget, GPULoadOp.load());
                        builder.writeDepthTarget(depthTarget, GPULoadOp.load(), 1.0f);
                        if (shadowHandle != null) {
                            builder.readTexture(shadowHandle);
                        }
                        if (iblHandle != null) {
                            builder.readTexture(iblHandle);
                        }
                    },
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUTexture colorTex = ctx.texture(colorTarget);
                        GPUTexture depthTex = ctx.texture(depthTarget);
                        @Nullable GPUTexture shadowTex = shadowHandle != null ? ctx.texture(shadowHandle) : null;
                        @Nullable GPUTexture iblTex = iblHandle != null ? ctx.texture(iblHandle) : null;
                        frameState.ensurePrepared(this, progDevice, progEnc, colorTex, depthTex, shadowTex, iblTex);
                        executePBRColorPass(progDevice, progEnc, "PBRTranslucentPass",
                                colorTex, depthTex, false, frameState);
                        if (finishAfterTranslucent) {
                            frameState.finish();
                            endRingFrameIfActive(completedFence);
                            flattener.clear();
                        }
                    });
        }

        if (shadedWireframe) {
            final boolean finishAfterWire = !hasOverlay;
            graph.addRasterPass(
                    "WireframeOverlayPass",
                    builder -> {
                        builder.writeColorTarget(colorTarget, GPULoadOp.load());
                        builder.writeDepthTarget(depthTarget, GPULoadOp.load(), 1.0f);
                    },
                    (ctx, enc) -> {
                        @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                        if (progEnc == null) {
                            throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                        }
                        GPUTexture colorTex = ctx.texture(colorTarget);
                        GPUTexture depthTex = ctx.texture(depthTarget);
                        int w = colorTex.width();
                        int h = colorTex.height();
                        Mat4 vp = frameState.vp != null
                                ? frameState.vp
                                : scene.camera().viewProjectionMatrix((float) w / (float) h);
                        executeWireframeOverlayPass(progDevice, progEnc, colorTex, depthTex, w, h,
                                vp, camPos, completedFence);
                        if (finishAfterWire) {
                            frameState.finish();
                            endRingFrameIfActive(completedFence);
                            flattener.clear();
                        }
                    });
        }

        if (hasOverlay) {
            addGizmoOverlayPass(graph, colorTarget, depthTarget, scene, overlayNodes,
                    knownWidth, knownHeight, knownVP, progDevice, completedFence);
        }
    }

    /// Declares the dedicated depth-cleared {@code "TransformGizmoOverlayPass"} so gizmo handles render
    /// cleanly on top of all scene geometry while still self-occluding accurately.
    private void addGizmoOverlayPass(
            RenderGraph graph,
            RGTextureHandle colorTarget,
            RGTextureHandle depthTarget,
            Scene3D scene,
            List<Node3D> overlayNodes,
            int knownWidth,
            int knownHeight,
            @Nullable Mat4 knownVP,
            GPUProgrammableDevice progDevice,
            long completedFence
    ) {
        graph.addRasterPass(
                "TransformGizmoOverlayPass",
                builder -> {
                    builder.writeColorTarget(colorTarget, GPULoadOp.load());
                    builder.writeDepthTarget(depthTarget, GPULoadOp.clear(Color.BLACK), 1.0f);
                },
                (ctx, enc) -> {
                    @Nullable GPUProgrammableEncoder progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                    if (progEnc == null) {
                        throw new UnsupportedOperationException("Encoder does not support GPUProgrammableEncoder");
                    }
                    GPUTexture colorTex = ctx.texture(colorTarget);
                    GPUTexture depthTex = ctx.texture(depthTarget);
                    int w = knownWidth > 0 ? knownWidth : colorTex.width();
                    int h = knownHeight > 0 ? knownHeight : colorTex.height();
                    Mat4 vp = knownVP != null ? knownVP : scene.camera().viewProjectionMatrix((float) w / (float) h);
                    executeGizmoOverlayPass(progDevice, progEnc, colorTex, depthTex, w, h,
                            vp, scene.camera().position(), resolveEffectiveLights(scene), overlayNodes, completedFence);
                    endRingFrameIfActive(completedFence);
                    flattener.clear();
                });
    }

    /// True while {@link #uniformRing} has an open {@code beginFrame()} awaiting {@code endFrame()}.
    private boolean ringFrameActive;

    /// Opens {@link #uniformRing} once per frame if not already active.
    private void beginRingFrameIfNeeded() {
        if (!ringFrameActive) {
            Objects.requireNonNull(uniformRing).beginFrame();
            ringFrameActive = true;
        }
    }

    /// Closes the active {@link #uniformRing} frame with a monotonic fence stamp.
    private void endRingFrameIfActive(long completedFence) {
        if (ringFrameActive && uniformRing != null) {
            long frameFence = Math.max(completedFence + 1L, pendingRingFence + 1L);
            pendingRingFence = frameFence;
            uniformRing.endFrame(frameFence);
            ringFrameActive = false;
        }
    }

    /// Resets per-frame touch sets and increments the frame counter.
    private void beginFrameTracking() {
        frameCounter++;
        seenMeshes.clear();
        seenPBRMeshes.clear();
        seenTextures.clear();
        seenInstances.clear();
        seenSorts.clear();
        seenBindGroups.clear();
        seenPBRSceneBindGroups.clear();
        seenPBRDrawBindGroups.clear();
    }

    /// Resolves effective lighting including visible {@link LightNode3D} descendants inside {@link Scene3D#root()}.
    private static LightRig3D resolveEffectiveLights(Scene3D scene) {
        @Nullable Group3D root = scene.root();
        return root != null ? scene.lights().withSceneLights(root) : scene.lights();
    }

    /// Finds the index of the first shadow-casting directional light with positive intensity, or {@code -1}.
    private static int findShadowLightIndex(LightRig3D lights) {
        List<Light3D> punctual = lights.punctualLights();
        for (int i = 0; i < punctual.size(); i++) {
            if (punctual.get(i) instanceof DirectionalLight3D dir
                    && dir.castShadow()
                    && dir.intensity() > 0f) {
                return i;
            }
        }
        return -1;
    }

    /// Returns {@code true} if any opaque or translucent draw uses PBR shading.
    private boolean hasAnyPBRDraw() {
        for (int i = 0; i < opaqueCount; i++) {
            if (flattener.drawAt(opaqueIndices[i]).material().pbr()) return true;
        }
        for (int i = 0; i < translucentCount; i++) {
            if (flattener.drawAt((int) translucentOrder[i]).material().pbr()) return true;
        }
        return false;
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

    /// Executes the depth-only shadow pass rendering all opaque draws into {@code shadowTarget}.
    private void executeShadowDepthPass(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture shadowTarget,
            Mat4 shadowVP,
            long completedFence
    ) {
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        if (shadowDrawAllocations.length < opaqueCount) {
            shadowDrawAllocations = new MappableRingBuffer.RingAllocation[Math.max(shadowDrawAllocations.length * 2, opaqueCount)];
        }

        // Allocate scene uniform block carrying shadowVP in vp0..vp3.
        MappableRingBuffer.RingAllocation sceneAlloc = ring.allocate(
                Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES, uniformAlignment);
        sceneAlloc.mapped().fill((byte) 0);
        shadowVP.writeRows(sceneAlloc.mapped(), Oruto3DShaders.PBR_SCENE_OFFSET_VP);

        for (int i = 0; i < opaqueCount; i++) {
            Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
            preparePBRMeshAndInstances(draw, false, completedFence);
            MappableRingBuffer.RingAllocation drawAlloc = ring.allocate(
                    Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES, uniformAlignment);
            drawAlloc.mapped().fill((byte) 0);
            Mat4 model = draw.instances() != null ? Mat4.IDENTITY : draw.worldTransform();
            model.writeRows(drawAlloc.mapped(), Oruto3DShaders.PBR_DRAW_OFFSET_MODEL);
            shadowDrawAllocations[i] = drawAlloc;
        }
        ring.flush();

        // Pre-create shadow pipelines and bind groups before opening the depth-only pass.
        GPUBindGroup sceneGroup = getOrCreateShadowBindGroup(
                progDevice, shadowSceneBindGroupCache, Objects.requireNonNull(shadowSceneLayout),
                sceneAlloc.buffer(), Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES, "ShadowSceneBG");
        for (int i = 0; i < opaqueCount; i++) {
            Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
            MappableRingBuffer.RingAllocation drawAlloc = Objects.requireNonNull(shadowDrawAllocations[i]);
            getOrCreateShadowPipeline(progDevice, draw);
            getOrCreateShadowBindGroup(
                    progDevice, shadowDrawBindGroupCache, Objects.requireNonNull(shadowDrawLayout),
                    drawAlloc.buffer(), Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES, "ShadowDrawBG");
        }

        int sw = shadowTarget.width();
        int sh = shadowTarget.height();
        GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                "ShadowDepthPass",
                List.of(),
                new GPUDepthAttachment(shadowTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                new GPUViewport(0, 0, sw, sh));

        progEncoder.beginProgrammableRenderPass(passDesc);
        progEncoder.setScissor(0, 0, sw, sh);

        @Nullable GPURenderPipeline boundPipeline = null;
        for (int i = 0; i < opaqueCount; i++) {
            Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(opaqueIndices[i]);
            MappableRingBuffer.RingAllocation drawAlloc = Objects.requireNonNull(shadowDrawAllocations[i]);
            GPURenderPipeline pipeline = getOrCreateShadowPipeline(progDevice, draw);
            if (pipeline != boundPipeline) {
                progEncoder.setPipeline(pipeline);
                progEncoder.setBindGroup(0, sceneGroup, sceneAlloc.offsetBytes());
                boundPipeline = pipeline;
            }
            GPUBindGroup drawGroup = getOrCreateShadowBindGroup(
                    progDevice, shadowDrawBindGroupCache, Objects.requireNonNull(shadowDrawLayout),
                    drawAlloc.buffer(), Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES, "ShadowDrawBG");
            progEncoder.setBindGroup(1, drawGroup, drawAlloc.offsetBytes());

            Mesh3D mesh = draw.mesh();
            CachedMesh cachedMesh = Objects.requireNonNull(lookupPBRMesh(mesh));
            progEncoder.setVertexBuffer(0, cachedMesh.vertexBuffer(), 0L);

            @Nullable InstanceBuffer3D instances = draw.instances();
            if (instances != null) {
                CachedInstanceBuffer cachedInst = Objects.requireNonNull(
                        instanceBufferCache.get(instanceCacheKey(instances, draw.worldTransform())));
                progEncoder.setVertexBuffer(1, cachedInst.buffer, 0L);
                progEncoder.setIndexBuffer(cachedMesh.indexBuffer(), 0L);
                progEncoder.drawIndexed(cachedMesh.indexCount(), cachedInst.instanceCount(), 0, 0, 0);
            } else {
                progEncoder.setIndexBuffer(cachedMesh.indexBuffer(), 0L);
                progEncoder.drawIndexed(cachedMesh.indexCount(), 1, 0, 0, 0);
            }
        }
        progEncoder.endProgrammableRenderPass();
        Arrays.fill(shadowDrawAllocations, 0, opaqueCount, null);
    }

    /// Executes {@code PBROpaquePass} or {@code PBRTranslucentPass}, supporting mixed PBR and legacy draws cleanly.
    private void executePBRColorPass(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            String passName,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            boolean opaque,
            PBRFrameState state
    ) {
        int width = state.width;
        int height = state.height;
        GPUTextureFormat colorFormat = state.colorFormat;
        GPUTextureFormat depthFormat = state.depthFormat;

        GPULoadOp colorLoad = opaque ? GPULoadOp.clear(state.scene.backgroundColor()) : GPULoadOp.load();
        GPULoadOp depthLoad = opaque ? GPULoadOp.clear(Color.BLACK) : GPULoadOp.load();
        GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                passName,
                List.of(new GPUColorAttachment(colorTarget, colorLoad, GPUStoreOp.STORE)),
                new GPUDepthAttachment(depthTarget, depthLoad, GPUStoreOp.STORE, 1.0f),
                new GPUViewport(0, 0, width, height));

        progEncoder.beginProgrammableRenderPass(passDesc);
        progEncoder.setScissor(0, 0, width, height);

        @Nullable GPURenderPipeline boundPipeline = null;
        int start = opaque ? 0 : opaqueCount;
        int count = opaque ? opaqueCount : translucentCount;
        for (int i = 0; i < count; i++) {
            Scene3DFlattener.FlattenedDraw draw = opaque
                    ? flattener.drawAt(opaqueIndices[i])
                    : flattener.drawAt((int) translucentOrder[i]);
            MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[start + i]);
            if (state.normalsMode || draw.material().pbr()) {
                GPURenderPipeline pipeline = getOrCreatePBRPipeline(
                        progDevice, draw, colorFormat, depthFormat, state.normalsMode);
                if (pipeline != boundPipeline) {
                    progEncoder.setPipeline(pipeline);
                    boundPipeline = pipeline;
                }
                GPUBindGroup sceneGroup = Objects.requireNonNull(state.pbrSceneGroup);
                MappableRingBuffer.RingAllocation sceneAlloc = Objects.requireNonNull(state.pbrSceneAlloc);
                progEncoder.setBindGroup(0, sceneGroup, sceneAlloc.offsetBytes());

                GPUBindGroup drawGroup = getOrCreatePBRDrawBindGroup(
                        progDevice, alloc.buffer(), draw.material(), state.completedFence);
                progEncoder.setBindGroup(1, drawGroup, alloc.offsetBytes());

                Mesh3D mesh = draw.mesh();
                Material3D mat = draw.material();
                CachedMesh cachedMesh = Objects.requireNonNull(lookupPBRMesh(mesh));
                progEncoder.setVertexBuffer(0, cachedMesh.vertexBuffer(), 0L);

                @Nullable InstanceBuffer3D instances = draw.instances();
                if (instances != null) {
                    CachedInstanceBuffer cachedInst = Objects.requireNonNull(
                            instanceBufferCache.get(instanceCacheKey(instances, draw.worldTransform())));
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
            } else {
                boundPipeline = recordProgrammableDraw(progDevice, progEncoder, draw, alloc,
                        colorFormat, depthFormat, boundPipeline, state.completedFence);
            }
        }
        progEncoder.endProgrammableRenderPass();
    }

    /// Records the pure legacy programmable Blinn-Phong render pass for scenes with zero PBR draws,
    /// optionally drawing {@link InfiniteGrid3D} between opaque and translucent draws and a wireframe overlay.
    private void executeLegacyProgrammablePass(
            Scene3D scene,
            LightRig3D lights,
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            int width,
            int height,
            Mat4 vp,
            Vec3 camPos,
            @Nullable InfiniteGrid3D grid,
            boolean shadedWireframe,
            long completedFence
    ) {
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        int totalDraws = opaqueCount + translucentCount;
        if (drawAllocations.length < totalDraws) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, totalDraws)];
        }
        try {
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

            MappableRingBuffer.@Nullable RingAllocation gridAlloc = null;
            if (grid != null) {
                gridAlloc = ring.allocate(Oruto3DShaders.INFINITE_GRID_UNIFORM_SIZE_BYTES, uniformAlignment);
                packInfiniteGridUniforms(gridAlloc.mapped(), vp, camPos, grid);
            }
            ring.flush();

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
            if (gridAlloc != null) {
                getOrCreateGridPipeline(progDevice, colorFormat, depthFormat);
                getOrCreateGridBindGroup(progDevice, gridAlloc.buffer());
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
            if (gridAlloc != null) {
                boundPipeline = recordInfiniteGridDraw(progDevice, progEncoder, gridAlloc, colorFormat, depthFormat);
            }
            for (int i = 0; i < translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt((int) translucentOrder[i]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[drawSlot++]);
                boundPipeline = recordProgrammableDraw(progDevice, progEncoder, draw, alloc,
                        colorFormat, depthFormat, boundPipeline, completedFence);
            }
            progEncoder.endProgrammableRenderPass();

            if (shadedWireframe) {
                executeWireframeOverlayPass(progDevice, progEncoder, colorTarget, depthTarget,
                        width, height, vp, camPos, completedFence);
            }
        } finally {
            Arrays.fill(drawAllocations, 0, totalDraws, null);
        }
    }

    /// Executes a standalone {@link Viewport3DShadingMode#WIREFRAME} pass with optional {@link InfiniteGrid3D}.
    private void executeWireframeOnlyPass(
            Scene3D scene,
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            int width,
            int height,
            Mat4 vp,
            Vec3 camPos,
            @Nullable InfiniteGrid3D grid,
            long completedFence
    ) {
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        int totalDraws = opaqueCount + translucentCount;
        if (drawAllocations.length < totalDraws) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, totalDraws)];
        }
        try {
            Color keyLin = scene.lights().keyColor().toLinearSRGB();
            Color skyLin = scene.lights().ambientSky().toLinearSRGB();
            Color gndLin = scene.lights().ambientGround().toLinearSRGB();
            int slot = 0;
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                        ? flattener.drawAt(opaqueIndices[i])
                        : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
                Mesh3D wire = wireframeCache.getOrBuild(draw.mesh(), WIREFRAME_COLOR);
                prepareMeshAndTexture(wire, WIREFRAME_COLOR, null, completedFence);
                prepareInstancesAndSorting(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), vp, camPos, scene.lights(),
                        WIREFRAME_MATERIAL, keyLin, skyLin, gndLin, draw.instances() != null);
                drawAllocations[slot++] = alloc;
            }
            MappableRingBuffer.@Nullable RingAllocation gridAlloc = null;
            if (grid != null) {
                gridAlloc = ring.allocate(Oruto3DShaders.INFINITE_GRID_UNIFORM_SIZE_BYTES, uniformAlignment);
                packInfiniteGridUniforms(gridAlloc.mapped(), vp, camPos, grid);
            }
            ring.flush();

            GPUTextureFormat colorFormat = colorTarget.format();
            GPUTextureFormat depthFormat = depthTarget.format();
            if (gridAlloc != null) {
                getOrCreateGridPipeline(progDevice, colorFormat, depthFormat);
                getOrCreateGridBindGroup(progDevice, gridAlloc.buffer());
            }
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                        ? flattener.drawAt(opaqueIndices[i])
                        : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
                getOrCreateWireframePipeline(progDevice, draw.instances() != null, WIREFRAME_MATERIAL,
                        colorFormat, depthFormat);
                getOrCreateBindGroup(progDevice, alloc.buffer(), null, completedFence);
            }

            GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                    "Oruto3DPass",
                    List.of(new GPUColorAttachment(colorTarget, GPULoadOp.clear(scene.backgroundColor()), GPUStoreOp.STORE)),
                    new GPUDepthAttachment(depthTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                    new GPUViewport(0, 0, width, height));
            progEncoder.beginProgrammableRenderPass(passDesc);
            progEncoder.setScissor(0, 0, width, height);
            recordWireframeDraws(progDevice, progEncoder, WIREFRAME_COLOR, WIREFRAME_MATERIAL,
                    colorFormat, depthFormat, completedFence);
            if (gridAlloc != null) {
                recordInfiniteGridDraw(progDevice, progEncoder, gridAlloc, colorFormat, depthFormat);
            }
            progEncoder.endProgrammableRenderPass();
        } finally {
            Arrays.fill(drawAllocations, 0, totalDraws, null);
        }
    }

    /// Executes the wireframe edge overlay pass for {@link Viewport3DShadingMode#SHADED_WIREFRAME}.
    private void executeWireframeOverlayPass(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            int width,
            int height,
            Mat4 vp,
            Vec3 camPos,
            long completedFence
    ) {
        int totalDraws = opaqueCount + translucentCount;
        if (totalDraws == 0) return;
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        if (drawAllocations.length < totalDraws) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, totalDraws)];
        }
        try {
            Color white = Color.WHITE.toLinearSRGB();
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                        ? flattener.drawAt(opaqueIndices[i])
                        : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
                Mesh3D wire = wireframeCache.getOrBuild(draw.mesh(), WIREFRAME_OVERLAY_COLOR);
                prepareMeshAndTexture(wire, WIREFRAME_OVERLAY_COLOR, null, completedFence);
                prepareInstancesAndSorting(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, draw.worldTransform(), vp, camPos, LightRig3D.STUDIO_DEFAULT,
                        WIREFRAME_OVERLAY_MATERIAL, white, white, white, draw.instances() != null);
                drawAllocations[i] = alloc;
            }
            ring.flush();

            GPUTextureFormat colorFormat = colorTarget.format();
            GPUTextureFormat depthFormat = depthTarget.format();
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                        ? flattener.drawAt(opaqueIndices[i])
                        : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
                getOrCreateWireframePipeline(progDevice, draw.instances() != null, WIREFRAME_OVERLAY_MATERIAL,
                        colorFormat, depthFormat);
                getOrCreateBindGroup(progDevice, alloc.buffer(), null, completedFence);
            }

            GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                    "WireframeOverlayPass",
                    List.of(new GPUColorAttachment(colorTarget, GPULoadOp.load(), GPUStoreOp.STORE)),
                    new GPUDepthAttachment(depthTarget, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                    new GPUViewport(0, 0, width, height));
            progEncoder.beginProgrammableRenderPass(passDesc);
            progEncoder.setScissor(0, 0, width, height);
            recordWireframeDraws(progDevice, progEncoder, WIREFRAME_OVERLAY_COLOR, WIREFRAME_OVERLAY_MATERIAL,
                    colorFormat, depthFormat, completedFence);
            progEncoder.endProgrammableRenderPass();
        } finally {
            Arrays.fill(drawAllocations, 0, totalDraws, null);
        }
    }

    /// Emits indexed {@link GPUTopology#LINES} wireframe draw commands inside an open render pass.
    private void recordWireframeDraws(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            Color edgeColor,
            Material3D lineMat,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat,
            long completedFence
    ) {
        int totalDraws = opaqueCount + translucentCount;
        int tintRGBA = edgeColor.toRGBA8();
        @Nullable GPURenderPipeline boundPipeline = null;
        for (int i = 0; i < totalDraws; i++) {
            Scene3DFlattener.FlattenedDraw draw = i < opaqueCount
                    ? flattener.drawAt(opaqueIndices[i])
                    : flattener.drawAt((int) translucentOrder[i - opaqueCount]);
            boolean instanced = draw.instances() != null;
            GPURenderPipeline pipeline = getOrCreateWireframePipeline(
                    progDevice, instanced, lineMat, colorFormat, depthFormat);
            if (pipeline != boundPipeline) {
                progEncoder.setPipeline(pipeline);
                boundPipeline = pipeline;
            }
            MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
            GPUBindGroup bg = getOrCreateBindGroup(progDevice, alloc.buffer(), null, completedFence);
            progEncoder.setBindGroup(0, bg, alloc.offsetBytes());

            Mesh3D wire = wireframeCache.getOrBuild(draw.mesh(), edgeColor);
            CachedMesh cachedWire = Objects.requireNonNull(meshCache.get(new MeshKey(wire.revisionId(), tintRGBA)));
            progEncoder.setVertexBuffer(0, cachedWire.vertexBuffer(), 0L);
            @Nullable InstanceBuffer3D instances = draw.instances();
            if (instances != null) {
                CachedInstanceBuffer cachedInst = Objects.requireNonNull(
                        instanceBufferCache.get(instanceCacheKey(instances, draw.worldTransform())));
                progEncoder.setVertexBuffer(1, cachedInst.buffer, 0L);
                progEncoder.setIndexBuffer(cachedWire.indexBuffer(), 0L);
                progEncoder.drawIndexed(cachedWire.indexCount(), cachedInst.instanceCount(), 0, 0, 0);
            } else {
                progEncoder.setIndexBuffer(cachedWire.indexBuffer(), 0L);
                progEncoder.drawIndexed(cachedWire.indexCount(), 1, 0, 0, 0);
            }
        }
    }

    /// Executes the standalone {@code "InfiniteGridPass"} loading existing color and depth attachments.
    private void executeInfiniteGridPass(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            int width,
            int height,
            Mat4 vp,
            Vec3 camPos,
            InfiniteGrid3D grid
    ) {
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        MappableRingBuffer.RingAllocation gridAlloc = ring.allocate(
                Oruto3DShaders.INFINITE_GRID_UNIFORM_SIZE_BYTES, uniformAlignment);
        packInfiniteGridUniforms(gridAlloc.mapped(), vp, camPos, grid);
        ring.flush();

        GPUTextureFormat colorFormat = colorTarget.format();
        GPUTextureFormat depthFormat = depthTarget.format();
        getOrCreateGridPipeline(progDevice, colorFormat, depthFormat);
        getOrCreateGridBindGroup(progDevice, gridAlloc.buffer());

        GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                "InfiniteGridPass",
                List.of(new GPUColorAttachment(colorTarget, GPULoadOp.load(), GPUStoreOp.STORE)),
                new GPUDepthAttachment(depthTarget, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                new GPUViewport(0, 0, width, height));
        progEncoder.beginProgrammableRenderPass(passDesc);
        progEncoder.setScissor(0, 0, width, height);
        recordInfiniteGridDraw(progDevice, progEncoder, gridAlloc, colorFormat, depthFormat);
        progEncoder.endProgrammableRenderPass();
    }

    /// Records the unit-quad infinite ground-plane draw inside an open render pass.
    private GPURenderPipeline recordInfiniteGridDraw(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            MappableRingBuffer.RingAllocation gridAlloc,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {
        GPURenderPipeline pipeline = getOrCreateGridPipeline(progDevice, colorFormat, depthFormat);
        GPUBindGroup bg = getOrCreateGridBindGroup(progDevice, gridAlloc.buffer());
        progEncoder.setPipeline(pipeline);
        progEncoder.setBindGroup(0, bg, gridAlloc.offsetBytes());
        progEncoder.setVertexBuffer(0, Objects.requireNonNull(gridVertexBuffer), 0L);
        progEncoder.setIndexBuffer(Objects.requireNonNull(gridIndexBuffer), 0L);
        progEncoder.drawIndexed(6, 1, 0, 0, 0);
        return pipeline;
    }

    /// Executes the depth-cleared {@code "TransformGizmoOverlayPass"} for unoccluded interactive gizmo handles.
    private void executeGizmoOverlayPass(
            GPUProgrammableDevice progDevice,
            GPUProgrammableEncoder progEncoder,
            GPUTexture colorTarget,
            GPUTexture depthTarget,
            int width,
            int height,
            Mat4 vp,
            Vec3 camPos,
            LightRig3D lights,
            List<Node3D> overlayNodes,
            long completedFence
    ) {
        beginRingFrameIfNeeded();
        MappableRingBuffer ring = Objects.requireNonNull(uniformRing);
        int count = overlayNodes.size();
        if (drawAllocations.length < count) {
            drawAllocations = new MappableRingBuffer.RingAllocation[Math.max(drawAllocations.length * 2, count)];
        }
        try {
            Color keyLin = lights.keyColor().toLinearSRGB();
            Color skyLin = lights.ambientSky().toLinearSRGB();
            Color gndLin = lights.ambientGround().toLinearSRGB();
            for (int i = 0; i < count; i++) {
                Node3D node = overlayNodes.get(i);
                prepareMeshAndTexture(node.mesh(), node.material().baseColor(), node.material().albedoTexture(),
                        completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uniformAlignment);
                packUniform(alloc.mapped(), 0L, node.transform(), vp, camPos, lights, node.material(),
                        keyLin, skyLin, gndLin, false);
                drawAllocations[i] = alloc;
            }
            ring.flush();

            GPUTextureFormat colorFormat = colorTarget.format();
            GPUTextureFormat depthFormat = depthTarget.format();
            GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                    "TransformGizmoOverlayPass",
                    List.of(new GPUColorAttachment(colorTarget, GPULoadOp.load(), GPUStoreOp.STORE)),
                    new GPUDepthAttachment(depthTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                    new GPUViewport(0, 0, width, height));
            progEncoder.beginProgrammableRenderPass(passDesc);
            progEncoder.setScissor(0, 0, width, height);

            @Nullable GPURenderPipeline boundPipeline = null;
            for (int pass = 0; pass < 2; pass++) {
                boolean wantTransparent = pass == 1;
                for (int i = 0; i < count; i++) {
                    Node3D node = overlayNodes.get(i);
                    if (!node.visible() || node.mesh().indexCount() == 0) continue;
                    Material3D mat = node.material();
                    if (mat.transparent() != wantTransparent) continue;
                    MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(drawAllocations[i]);
                    GPUBlendState blend = mat.transparent() ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;
                    PipelineKey key = new PipelineKey(
                            mat.lit(), false, node.mesh().topology(), mat.cullMode(),
                            mat.depthState(), blend, colorFormat, depthFormat);
                    GPURenderPipeline pipeline = getOrCreatePipelineByKey(progDevice, key);
                    if (pipeline != boundPipeline) {
                        progEncoder.setPipeline(pipeline);
                        boundPipeline = pipeline;
                    }
                    GPUBindGroup bg = getOrCreateBindGroup(progDevice, alloc.buffer(), mat.albedoTexture(), completedFence);
                    progEncoder.setBindGroup(0, bg, alloc.offsetBytes());
                    CachedMesh cached = Objects.requireNonNull(
                            meshCache.get(new MeshKey(node.mesh().revisionId(), mat.baseColor().toRGBA8())));
                    progEncoder.setVertexBuffer(0, cached.vertexBuffer(), 0L);
                    progEncoder.setIndexBuffer(cached.indexBuffer(), 0L);
                    progEncoder.drawIndexed(cached.indexCount(), 1, 0, 0, 0);
                }
            }
            progEncoder.endProgrammableRenderPass();
        } finally {
            Arrays.fill(drawAllocations, 0, count, null);
        }
    }

    /// Encodes one legacy programmable indexed draw (instanced or non-instanced).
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

    /// Lazily compiles legacy shaders, derives layouts, creates base samplers, fallback texture, and uniform ring buffer.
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

        linearSampler = getOrCreateSampler(progDevice, GPUSamplerDescriptor.LINEAR_CLAMP);
        nearestSampler = getOrCreateSampler(progDevice, GPUSamplerDescriptor.NEAREST_CLAMP);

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

    /// Lazily compiles PBR and shadow shaders, derives set 0/1 layouts, and creates default normal/depth fallbacks.
    private void ensurePBRInitialized(GPUProgrammableDevice progDevice) {
        if (pbrInitialized) return;
        ShaderModule pbrModule = Oruto3DShaders.pbrModule();
        ShaderBundle pbrBundle = Oruto3DShaders.compilePBRBundle();

        vsPBR = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.VS_PBR);
        fsPBR = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.FS_PBR);
        fsNormals = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.FS_NORMALS);
        vsPBRInstanced = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.VS_PBR_INSTANCED);
        vsShadowDepth = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.VS_SHADOW_DEPTH);
        vsShadowDepthInstanced = ShaderPipelineBridge.toShaderProgram(pbrBundle, Oruto3DShaders.VS_SHADOW_DEPTH_INSTANCED);

        List<GPUBindGroupLayoutDescriptor> pbrLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                pbrModule,
                Map.of(
                        new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER,
                        new ShaderPipelineBridge.BindingSlot(1, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_PBR, Oruto3DShaders.FS_PBR);
        pbrSceneLayout = progDevice.createBindGroupLayout(pbrLayoutDescs.get(0));
        pbrDrawLayout = progDevice.createBindGroupLayout(pbrLayoutDescs.get(1));

        List<GPUBindGroupLayoutDescriptor> shadowLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                pbrModule,
                Map.of(
                        new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER,
                        new ShaderPipelineBridge.BindingSlot(1, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_SHADOW_DEPTH);
        shadowSceneLayout = progDevice.createBindGroupLayout(shadowLayoutDescs.get(0));
        shadowDrawLayout = progDevice.createBindGroupLayout(shadowLayoutDescs.get(1));

        pbrVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(pbrModule, Oruto3DShaders.VS_PBR);
        pbrInstancedVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(pbrModule, Oruto3DShaders.VS_PBR_INSTANCED);

        shadowSampler = getOrCreateSampler(progDevice, GPUSamplerDescriptor.SHADOW_PCF);

        GPUTexture normalTex = device.createTexture(new GPUTextureDescriptor(
                1, 1, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(),
                "Oruto3DDefaultNormal"));
        byte[] flatNormal = {(byte) 128, (byte) 128, (byte) 255, (byte) 255};
        normalTex.uploadRegion(0, 0, 1, 1, MemorySegment.ofArray(flatNormal), 4);
        defaultNormalTexture = normalTex;

        dummyDepthTexture = device.createTexture(new GPUTextureDescriptor(
                1, 1, GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(),
                "Oruto3DDummyShadowDepth"));
        dummyDepthCleared = false;
        pbrInitialized = true;
    }

    /// Lazily initializes compute IBL pipeline, persistent atlas texture, uniform buffer, and bind group.
    private GPUTexture ensureComputeIBLResources(GPUProgrammableDevice progDevice, Environment3D env) {
        if (!iblComputeInitialized) {
            ShaderModule iblModule = Oruto3DShaders.iblComputeModule();
            ShaderBundle iblBundle = Oruto3DShaders.compileIBLComputeBundle();
            List<GPUBindGroupLayoutDescriptor> descs = ShaderPipelineBridge.deriveBindGroupLayouts(
                    iblModule, Oruto3DShaders.CS_IBL_PREFILTER);
            iblBindGroupLayout = progDevice.createBindGroupLayout(descs.getFirst());
            GPUComputePipelineDescriptor pipeDesc = ShaderPipelineBridge.createComputePipelineDescriptor(
                    iblModule, iblBundle, Oruto3DShaders.CS_IBL_PREFILTER, List.of(iblBindGroupLayout));
            iblPipeline = progDevice.createComputePipeline(pipeDesc);
            iblComputeInitialized = true;
        }

        Environment3D.Kind kind = env.kind();
        @Nullable GPUTexture existing = iblComputeTextures.get(kind);
        if (existing != null) {
            return existing;
        }

        GPUTexture atlas = device.createTexture(new GPUTextureDescriptor(
                Environment3D.ATLAS_WIDTH, Environment3D.ATLAS_HEIGHT, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.STORAGE.mask(),
                "IBLPrefilterAtlas:" + kind.name()));
        GPUBuffer ubo = device.createBuffer(new GPUBufferDescriptor(
                Oruto3DShaders.IBL_PREFILTER_UNIFORM_SIZE_BYTES,
                GPUBufferUsage.UNIFORM.mask(), true, "IBLPrefilterUniforms:" + kind.name()));
        byte[] uboBytes = new byte[Oruto3DShaders.IBL_PREFILTER_UNIFORM_SIZE_BYTES];
        packIBLPrefilterUniforms(MemorySegment.ofArray(uboBytes), kind);
        ubo.upload(MemorySegment.ofArray(uboBytes), 0L, 0L, uboBytes.length);

        GPUBindGroup bg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "IBLPrefilterBindGroup:" + kind.name(),
                Objects.requireNonNull(iblBindGroupLayout),
                List.of(
                        new GPUBindGroupEntry.BufferBinding(
                                0, ubo, 0L, Oruto3DShaders.IBL_PREFILTER_UNIFORM_SIZE_BYTES),
                        new GPUBindGroupEntry.TextureBinding(1, atlas))));

        iblComputeTextures.put(kind, atlas);
        iblUniformBuffers.put(kind, ubo);
        iblBindGroups.put(kind, bg);
        return atlas;
    }

    /// Packs the 96-byte {@code IBLPrefilterUniforms} matching {@link Environment3D#studio()} and {@link Environment3D#neutral()}.
    private static void packIBLPrefilterUniforms(MemorySegment dst, Environment3D.Kind kind) {
        int mode = kind == Environment3D.Kind.STUDIO
                ? Oruto3DShaders.IBL_MODE_STUDIO
                : Oruto3DShaders.IBL_MODE_NEUTRAL;
        writeVec4(dst, 0L,
                Environment3D.ATLAS_WIDTH, Environment3D.ATLAS_HEIGHT, mode, 1f / Environment3D.MAX_RADIANCE);
        if (kind == Environment3D.Kind.STUDIO) {
            writeVec4(dst, 16L, 0.48f, 0.50f, 0.54f, 1.0f);
            writeVec4(dst, 32L, 0.16f, 0.17f, 0.19f, 0.0f);
            writeVec4(dst, 48L, 3.20f, 2.80f, 2.25f, 1.0f);
            writeVec4(dst, 64L, 1.15f, 1.50f, 2.05f, 1.0f);
            writeVec4(dst, 80L, 1.65f, 1.75f, 1.95f, 1.0f);
        } else {
            writeVec4(dst, 16L, 0.95f, 0.98f, 1.08f, 1.0f);
            writeVec4(dst, 32L, 0.22f, 0.23f, 0.25f, 0.0f);
            writeVec4(dst, 48L, 0.90f, 0.92f, 0.96f, 1.0f);
            writeVec4(dst, 64L, 0f, 0f, 0f, 0f);
            writeVec4(dst, 80L, 0f, 0f, 0f, 0f);
        }
    }

    /// Clears the 1x1 fallback shadow depth texture once to {@code 1.0f} when shadows are disabled.
    private void ensureDummyDepthCleared(GPUProgrammableEncoder progEncoder) {
        if (dummyDepthCleared) return;
        GPUTexture dummy = Objects.requireNonNull(dummyDepthTexture);
        progEncoder.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                "ClearDummyShadowDepth",
                List.of(),
                new GPUDepthAttachment(dummy, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                new GPUViewport(0, 0, 1, 1)));
        progEncoder.endProgrammableRenderPass();
        progEncoder.memoryBarrier(GPUBarrierScope.DEPTH_WRITE_TO_SHADER_READ);
        dummyDepthCleared = true;
    }

    /// Looks up or creates a cached sampler handle for {@code descriptor}.
    private GPUSampler getOrCreateSampler(GPUProgrammableDevice progDevice, GPUSamplerDescriptor descriptor) {
        @Nullable GPUSampler existing = samplerCache.get(descriptor);
        if (existing != null) return existing;
        GPUSampler created = progDevice.createSampler(descriptor);
        samplerCache.put(descriptor, created);
        return created;
    }

    /// Lazily compiles {@link Oruto3DShaders#VS_INFINITE_GRID} / {@link Oruto3DShaders#FS_INFINITE_GRID},
    /// derives layouts, and uploads the static 4-vertex unit ground quad.
    private void ensureInfiniteGridInitialized(GPUProgrammableDevice progDevice) {
        if (gridInitialized) return;
        ShaderModule gridModule = Oruto3DShaders.infiniteGridModule();
        ShaderBundle gridBundle = Oruto3DShaders.compileInfiniteGridBundle();
        vsInfiniteGrid = ShaderPipelineBridge.toShaderProgram(gridBundle, Oruto3DShaders.VS_INFINITE_GRID);
        fsInfiniteGrid = ShaderPipelineBridge.toShaderProgram(gridBundle, Oruto3DShaders.FS_INFINITE_GRID);

        List<GPUBindGroupLayoutDescriptor> descs = ShaderPipelineBridge.deriveBindGroupLayouts(
                gridModule,
                Map.of(new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_INFINITE_GRID, Oruto3DShaders.FS_INFINITE_GRID);
        gridBindGroupLayout = progDevice.createBindGroupLayout(descs.getFirst());
        gridVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(gridModule, Oruto3DShaders.VS_INFINITE_GRID);

        // 4-vertex unit quad in (-1, 0, -1)..(+1, 0, +1) with vec4(x, y, z, 1).
        float[] quadVerts = {
                -1f, 0f, -1f, 1f,
                +1f, 0f, -1f, 1f,
                +1f, 0f, +1f, 1f,
                -1f, 0f, +1f, 1f
        };
        int[] quadIdx = {0, 2, 1, 0, 3, 2};
        GPUBuffer vb = device.createBuffer(new GPUBufferDescriptor(
                (long) quadVerts.length * Float.BYTES, GPUBufferUsage.VERTEX.mask(), true, "InfiniteGridVB"));
        vb.upload(MemorySegment.ofArray(quadVerts), 0L, 0L, (long) quadVerts.length * Float.BYTES);
        GPUBuffer ib = device.createBuffer(new GPUBufferDescriptor(
                (long) quadIdx.length * Integer.BYTES, GPUBufferUsage.INDEX.mask(), true, "InfiniteGridIB"));
        ib.upload(MemorySegment.ofArray(quadIdx), 0L, 0L, (long) quadIdx.length * Integer.BYTES);
        gridVertexBuffer = vb;
        gridIndexBuffer = ib;
        gridInitialized = true;
    }

    /// Lazily uploads the full-tile NDC background/depth clear quad used by {@link #renderIntoTile}.
    private void ensureTileClearResources(GPUProgrammableDevice progDevice) {
        if (tileClearQuad != null) return;
        float[] verts = new float[4 * Mesh3D.FLOATS_PER_VERTEX];
        float[] xs = {-1f, 1f, 1f, -1f};
        float[] ys = {-1f, -1f, 1f, 1f};
        for (int i = 0; i < 4; i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            verts[o] = xs[i];
            verts[o + 1] = ys[i];
            verts[o + 2] = 1f;
            verts[o + 3] = 1f;
            verts[o + 6] = 1f;
            verts[o + 12] = 1f;
            verts[o + 13] = 1f;
            verts[o + 14] = 1f;
            verts[o + 15] = 1f;
        }
        int[] idx = {0, 1, 2, 0, 2, 3};
        GPUBuffer vb = device.createBuffer(new GPUBufferDescriptor(
                (long) verts.length * Float.BYTES, GPUBufferUsage.VERTEX.mask(), true, "TileClearQuadVB"));
        vb.upload(MemorySegment.ofArray(verts), 0L, 0L, (long) verts.length * Float.BYTES);
        GPUBuffer ib = device.createBuffer(new GPUBufferDescriptor(
                (long) idx.length * Integer.BYTES, GPUBufferUsage.INDEX.mask(), true, "TileClearQuadIB"));
        ib.upload(MemorySegment.ofArray(idx), 0L, 0L, (long) idx.length * Integer.BYTES);
        tileClearQuad = new CachedMesh(vb, ib, 4, 6);
    }

    /// Looks up or creates a cached infinite-grid {@link GPURenderPipeline}.
    private GPURenderPipeline getOrCreateGridPipeline(
            GPUProgrammableDevice progDevice,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {
        GridPipelineKey key = new GridPipelineKey(colorFormat, depthFormat);
        @Nullable GPURenderPipeline existing = gridPipelineCache.get(key);
        if (existing != null) return existing;
        GPURenderPipeline created = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                "Oruto3DInfiniteGrid",
                Objects.requireNonNull(vsInfiniteGrid),
                Objects.requireNonNull(fsInfiniteGrid),
                Objects.requireNonNull(gridVertexLayouts),
                List.of(Objects.requireNonNull(gridBindGroupLayout)),
                GPUTopology.TRIANGLES,
                GPUCullMode.NONE,
                GPUDepthState.READ_ONLY_LESS_EQUAL,
                List.of(colorFormat),
                depthFormat,
                GPUBlendState.SRC_OVER_PREMULTIPLIED));
        gridPipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached infinite-grid dynamic uniform bind group.
    private GPUBindGroup getOrCreateGridBindGroup(GPUProgrammableDevice progDevice, GPUBuffer ringSliceBuffer) {
        @Nullable GPUBindGroup existing = gridBindGroupCache.get(ringSliceBuffer);
        if (existing != null) return existing;
        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "Oruto3DInfiniteGridBG",
                Objects.requireNonNull(gridBindGroupLayout),
                List.of(new GPUBindGroupEntry.BufferBinding(
                        0, ringSliceBuffer, 0L, Oruto3DShaders.INFINITE_GRID_UNIFORM_SIZE_BYTES))));
        gridBindGroupCache.put(ringSliceBuffer, created);
        return created;
    }

    /// Looks up or creates a cached full-tile color+depth clear pipeline writing {@code depth = 1.0f}.
    private GPURenderPipeline getOrCreateTileClearPipeline(
            GPUProgrammableDevice progDevice,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {
        GridPipelineKey key = new GridPipelineKey(colorFormat, depthFormat);
        @Nullable GPURenderPipeline existing = tileClearPipelineCache.get(key);
        if (existing != null) return existing;
        GPURenderPipeline created = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                "Oruto3DTileClear",
                Objects.requireNonNull(vsLit),
                Objects.requireNonNull(fsLit),
                Objects.requireNonNull(nonInstancedVertexLayouts),
                List.of(Objects.requireNonNull(bindGroupLayout)),
                GPUTopology.TRIANGLES,
                GPUCullMode.NONE,
                new GPUDepthState(true, true, GPUCompareOp.ALWAYS),
                List.of(colorFormat),
                depthFormat,
                GPUBlendState.SRC));
        tileClearPipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached wireframe {@link GPURenderPipeline}.
    private GPURenderPipeline getOrCreateWireframePipeline(
            GPUProgrammableDevice progDevice,
            boolean instanced,
            Material3D lineMat,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {
        GPUBlendState blend = lineMat.transparent() ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;
        PipelineKey key = new PipelineKey(
                false, instanced, GPUTopology.LINES, GPUCullMode.NONE,
                lineMat.depthState(), blend, colorFormat, depthFormat);
        return getOrCreatePipelineByKey(progDevice, key);
    }

    /// Looks up or creates a cached legacy {@link GPURenderPipeline} for an explicit {@link PipelineKey}.
    private GPURenderPipeline getOrCreatePipelineByKey(GPUProgrammableDevice progDevice, PipelineKey key) {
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
                List.of(key.colorFormat()), key.depthFormat(), key.blendState()));
        pipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached legacy {@link GPURenderPipeline}.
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
        return getOrCreatePipelineByKey(progDevice, key);
    }

    /// Looks up or creates a cached PBR or world-normal inspection {@link GPURenderPipeline}.
    private GPURenderPipeline getOrCreatePBRPipeline(
            GPUProgrammableDevice progDevice,
            Scene3DFlattener.FlattenedDraw draw,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat,
            boolean normalsMode
    ) {
        Material3D mat = draw.material();
        Mesh3D mesh = draw.mesh();
        boolean instanced = draw.instances() != null;
        GPUBlendState blend = (!normalsMode && mat.transparent()) ? GPUBlendState.SRC_OVER_PREMULTIPLIED : GPUBlendState.SRC;
        PBRPipelineKey key = new PBRPipelineKey(
                instanced, normalsMode, mesh.topology(), mat.cullMode(),
                mat.depthState(), blend, colorFormat, depthFormat);
        @Nullable GPURenderPipeline existing = pbrPipelineCache.get(key);
        if (existing != null) return existing;

        GPUShaderProgram vs = Objects.requireNonNull(key.instanced() ? vsPBRInstanced : vsPBR);
        GPUShaderProgram fs = Objects.requireNonNull(normalsMode ? fsNormals : fsPBR);
        @Unmodifiable List<GPUVertexBufferLayout> vertexLayouts = Objects.requireNonNull(
                key.instanced() ? pbrInstancedVertexLayouts : pbrVertexLayouts);
        String label = (normalsMode ? "Oruto3DNormals" : "Oruto3DPBR")
                + (key.instanced() ? ":instanced" : "")
                + ":" + key.topology().name()
                + ":" + key.cullMode().name()
                + ":" + key.blendState().name();
        GPURenderPipeline created = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                label, vs, fs, vertexLayouts,
                List.of(Objects.requireNonNull(pbrSceneLayout), Objects.requireNonNull(pbrDrawLayout)),
                key.topology(), key.cullMode(), key.depthState(),
                List.of(colorFormat), depthFormat, key.blendState()));
        pbrPipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached depth-only shadow {@link GPURenderPipeline}.
    private GPURenderPipeline getOrCreateShadowPipeline(
            GPUProgrammableDevice progDevice,
            Scene3DFlattener.FlattenedDraw draw
    ) {
        Material3D mat = draw.material();
        Mesh3D mesh = draw.mesh();
        boolean instanced = draw.instances() != null;
        ShadowPipelineKey key = new ShadowPipelineKey(instanced, mesh.topology(), mat.cullMode());
        @Nullable GPURenderPipeline existing = shadowPipelineCache.get(key);
        if (existing != null) return existing;

        GPUShaderProgram vs = Objects.requireNonNull(instanced ? vsShadowDepthInstanced : vsShadowDepth);
        @Unmodifiable List<GPUVertexBufferLayout> vertexLayouts = Objects.requireNonNull(
                instanced ? pbrInstancedVertexLayouts : pbrVertexLayouts);
        String label = "Oruto3DShadow" + (instanced ? ":instanced" : "") + ":" + key.cullMode().name();
        GPURenderPipeline created = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                label, vs, null, vertexLayouts,
                List.of(Objects.requireNonNull(shadowSceneLayout), Objects.requireNonNull(shadowDrawLayout)),
                key.topology(), key.cullMode(), GPUDepthState.READ_WRITE_LESS,
                List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));
        shadowPipelineCache.put(key, created);
        return created;
    }

    /// Looks up or creates a cached legacy set-0 {@link GPUBindGroup}.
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
                : Objects.requireNonNull(textureCache.get(new TextureKey(texAsset.id(), false))).texture();
        GPUSampler sampler = Objects.requireNonNull(
                filter == GPUFilterMode.NEAREST ? nearestSampler : linearSampler);
        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "Oruto3DBindGroup",
                Objects.requireNonNull(bindGroupLayout),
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

    /// Looks up or creates a cached shadow dynamic uniform bind group.
    private GPUBindGroup getOrCreateShadowBindGroup(
            GPUProgrammableDevice progDevice,
            Map<GPUBuffer, GPUBindGroup> cache,
            GPUBindGroupLayout layout,
            GPUBuffer ringSliceBuffer,
            int uniformSizeBytes,
            String label
    ) {
        @Nullable GPUBindGroup existing = cache.get(ringSliceBuffer);
        if (existing != null) return existing;
        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                label,
                layout,
                List.of(new GPUBindGroupEntry.BufferBinding(0, ringSliceBuffer, 0L, uniformSizeBytes))));
        cache.put(ringSliceBuffer, created);
        return created;
    }

    /// Looks up or creates a cached PBR set-0 bind group (scene UBO + IBL atlas + shadow depth + comparison sampler).
    private GPUBindGroup getOrCreatePBRSceneBindGroup(
            GPUProgrammableDevice progDevice,
            GPUBuffer ringSliceBuffer,
            GPUTexture iblTex,
            GPUTexture shadowTex,
            long completedFence
    ) {
        PBRSceneBindGroupKey key = new PBRSceneBindGroupKey(ringSliceBuffer, iblTex, shadowTex);
        seenPBRSceneBindGroups.add(key);
        @Nullable CachedBindGroup existing = pbrSceneBindGroupCache.get(key);
        if (existing != null) {
            existing.touch(frameCounter, completedFence);
            return existing.bindGroup;
        }
        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "Oruto3DPBRSceneBG",
                Objects.requireNonNull(pbrSceneLayout),
                List.of(
                        new GPUBindGroupEntry.BufferBinding(
                                0, ringSliceBuffer, 0L, Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES),
                        new GPUBindGroupEntry.TextureBinding(1, iblTex),
                        new GPUBindGroupEntry.SamplerBinding(2, Objects.requireNonNull(linearSampler)),
                        new GPUBindGroupEntry.TextureBinding(3, shadowTex),
                        new GPUBindGroupEntry.SamplerBinding(4, Objects.requireNonNull(shadowSampler)))));
        CachedBindGroup entry = new CachedBindGroup(created);
        entry.touch(frameCounter, completedFence);
        pbrSceneBindGroupCache.put(key, entry);
        return created;
    }

    /// Looks up or creates a cached PBR set-1 bind group (draw UBO + 5 PBR textures + shared material sampler).
    private GPUBindGroup getOrCreatePBRDrawBindGroup(
            GPUProgrammableDevice progDevice,
            GPUBuffer ringSliceBuffer,
            Material3D mat,
            long completedFence
    ) {
        @Nullable Texture3D albedo = mat.albedoTexture();
        @Nullable Texture3D mr = mat.metallicRoughnessTexture();
        @Nullable Texture3D normal = mat.normalTexture();
        @Nullable Texture3D occlusion = mat.occlusionTexture();
        @Nullable Texture3D emissive = mat.emissiveTexture();

        long albedoId = albedo != null ? albedo.id() : WHITE_TEXTURE_KEY;
        long mrId = mr != null ? mr.id() : WHITE_TEXTURE_KEY;
        long normalId = normal != null ? normal.id() : DEFAULT_NORMAL_TEXTURE_KEY;
        long occId = occlusion != null ? occlusion.id() : WHITE_TEXTURE_KEY;
        long emissiveId = emissive != null ? emissive.id() : WHITE_TEXTURE_KEY;

        GPUSamplerDescriptor sampDesc = resolvePBRSamplerDescriptor(albedo, mr, normal, occlusion, emissive);
        PBRDrawBindGroupKey key = new PBRDrawBindGroupKey(
                ringSliceBuffer, albedoId, mrId, normalId, occId, emissiveId, sampDesc);
        seenPBRDrawBindGroups.add(key);

        @Nullable CachedBindGroup existing = pbrDrawBindGroupCache.get(key);
        if (existing != null) {
            existing.touch(frameCounter, completedFence);
            return existing.bindGroup;
        }
        GPUTexture white = Objects.requireNonNull(whiteTexture);
        GPUTexture albedoTex = albedo != null
                ? Objects.requireNonNull(textureCache.get(new TextureKey(albedo.id(), albedo.srgb()))).texture()
                : white;
        GPUTexture mrTex = mr != null
                ? Objects.requireNonNull(textureCache.get(new TextureKey(mr.id(), false))).texture()
                : white;
        GPUTexture normalTex = normal != null
                ? Objects.requireNonNull(textureCache.get(new TextureKey(normal.id(), false))).texture()
                : Objects.requireNonNull(defaultNormalTexture);
        GPUTexture occTex = occlusion != null
                ? Objects.requireNonNull(textureCache.get(new TextureKey(occlusion.id(), false))).texture()
                : white;
        GPUTexture emissiveTex = emissive != null
                ? Objects.requireNonNull(textureCache.get(new TextureKey(emissive.id(), emissive.srgb()))).texture()
                : white;
        GPUSampler sampler = getOrCreateSampler(progDevice, sampDesc);

        GPUBindGroup created = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                "Oruto3DPBRDrawBG",
                Objects.requireNonNull(pbrDrawLayout),
                List.of(
                        new GPUBindGroupEntry.BufferBinding(
                                0, ringSliceBuffer, 0L, Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES),
                        new GPUBindGroupEntry.TextureBinding(1, albedoTex),
                        new GPUBindGroupEntry.TextureBinding(2, mrTex),
                        new GPUBindGroupEntry.TextureBinding(3, normalTex),
                        new GPUBindGroupEntry.TextureBinding(4, occTex),
                        new GPUBindGroupEntry.TextureBinding(5, emissiveTex),
                        new GPUBindGroupEntry.SamplerBinding(6, sampler))));
        CachedBindGroup entry = new CachedBindGroup(created);
        entry.touch(frameCounter, completedFence);
        pbrDrawBindGroupCache.put(key, entry);
        return created;
    }

    /// Selects the representative sampler descriptor for a PBR material's bound textures.
    private static GPUSamplerDescriptor resolvePBRSamplerDescriptor(
            @Nullable Texture3D albedo,
            @Nullable Texture3D mr,
            @Nullable Texture3D normal,
            @Nullable Texture3D occlusion,
            @Nullable Texture3D emissive
    ) {
        if (albedo != null) return albedo.samplerDescriptor();
        if (mr != null) return mr.samplerDescriptor();
        if (normal != null) return normal.samplerDescriptor();
        if (occlusion != null) return occlusion.samplerDescriptor();
        if (emissive != null) return emissive.samplerDescriptor();
        return GPUSamplerDescriptor.LINEAR_REPEAT;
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

        LightRig3D lights = resolveEffectiveLights(scene);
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
                : Objects.requireNonNull(textureCache.get(new TextureKey(texAsset.id(), false))).texture();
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

    /// Packs the 480-byte std140 {@code PBRSceneUniforms} block matching {@link Oruto3DShaders} and {@code Oruto3DPBRShaders}.
    private static void packPBRSceneUniforms(
            MemorySegment dst,
            Mat4 vp,
            Mat4 shadowVP,
            Vec3 camPos,
            LightRig3D lights,
            @Nullable Environment3D env,
            int shadowLightIndex,
            boolean hasShadow,
            float shadowDepthBias,
            float shadowNormalBias,
            int shadowMapSize
    ) {
        dst.fill((byte) 0);
        vp.writeRows(dst, Oruto3DShaders.PBR_SCENE_OFFSET_VP);
        shadowVP.writeRows(dst, Oruto3DShaders.PBR_SCENE_OFFSET_SHADOW_MAT);

        List<Light3D> punctual = lights.punctualLights();
        int lightCount = Math.min(punctual.size(), Oruto3DShaders.PBR_MAX_LIGHTS);
        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_CAMERA_POS,
                camPos.x(), camPos.y(), camPos.z(), lightCount);

        HemisphereLight3D hemi = lights.hemisphere();
        Color skyLin = hemi.skyColor().toLinearSRGB();
        Color gndLin = hemi.groundColor().toLinearSRGB();
        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_HEMI_SKY,
                skyLin.c0(), skyLin.c1(), skyLin.c2(), hemi.intensity());
        // Both CPU-uploaded and GPU-computed octahedral atlases store linear radiance divided by MAX_RADIANCE.
        float iblAmt = env != null ? env.intensity() * Environment3D.MAX_RADIANCE : 0f;
        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_HEMI_GROUND,
                gndLin.c0(), gndLin.c1(), gndLin.c2(), iblAmt);

        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_SHADOW_PARAMS,
                hasShadow ? 1f : 0f, shadowDepthBias, shadowNormalBias, 1f / shadowMapSize);

        Fog3D fog = lights.fog();
        Color fogLin = fog.color().toLinearSRGB();
        int fogMode = switch (fog.mode()) {
            case NONE -> Oruto3DShaders.FOG_MODE_NONE;
            case LINEAR -> Oruto3DShaders.FOG_MODE_LINEAR;
            case EXPONENTIAL -> Oruto3DShaders.FOG_MODE_EXPONENTIAL;
        };
        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_FOG_COLOR,
                fogLin.c0(), fogLin.c1(), fogLin.c2(), fogMode);

        int toneMode = switch (lights.toneMapping()) {
            case NONE -> Oruto3DShaders.TONE_MAPPING_NONE;
            case ACES_FILMIC -> Oruto3DShaders.TONE_MAPPING_ACES_FILMIC;
            case NEUTRAL_KHR -> Oruto3DShaders.TONE_MAPPING_NEUTRAL_KHR;
        };
        writeVec4(dst, Oruto3DShaders.PBR_SCENE_OFFSET_FOG_TONE_PARAMS,
                fog.nearDistance(), fog.farDistance(), fog.density(), toneMode);

        for (int i = 0; i < lightCount; i++) {
            long base = Oruto3DShaders.PBR_SCENE_OFFSET_LIGHTS + (long) i * Oruto3DShaders.PBR_LIGHT_STRIDE_BYTES;
            Light3D light = punctual.get(i);
            float castsShadow = (hasShadow && i == shadowLightIndex) ? 1f : 0f;
            switch (light) {
                case DirectionalLight3D dir -> {
                    // Oruto3DPBRShaders expects dirRange.xyz pointing FROM light toward scene.
                    Vec3 rayDir = dir.direction().negate();
                    Color lin = dir.color().toLinearSRGB();
                    writeVec4(dst, base, 0f, 0f, 0f, Oruto3DShaders.LIGHT_TYPE_DIRECTIONAL);
                    writeVec4(dst, base + 16L, rayDir.x(), rayDir.y(), rayDir.z(), 0f);
                    writeVec4(dst, base + 32L, lin.c0(), lin.c1(), lin.c2(), dir.intensity());
                    writeVec4(dst, base + 48L, 0f, 1f, castsShadow, 0f);
                }
                case PointLight3D pt -> {
                    Color lin = pt.color().toLinearSRGB();
                    writeVec4(dst, base, pt.position().x(), pt.position().y(), pt.position().z(),
                            Oruto3DShaders.LIGHT_TYPE_POINT);
                    writeVec4(dst, base + 16L, 0f, -1f, 0f, pt.range());
                    writeVec4(dst, base + 32L, lin.c0(), lin.c1(), lin.c2(), pt.intensity());
                    writeVec4(dst, base + 48L, 0f, 1f, 0f, 0f);
                }
                case SpotLight3D spot -> {
                    // SpotLight3D.direction() already points along the emitted ray (FROM light toward scene).
                    Color lin = spot.color().toLinearSRGB();
                    float cosOuter = (float) Math.cos(spot.outerConeRadians());
                    float cosInner = (float) Math.cos(spot.innerConeRadians());
                    float invConeSpan = 1f / Math.max(1e-4f, cosInner - cosOuter);
                    writeVec4(dst, base, spot.position().x(), spot.position().y(), spot.position().z(),
                            Oruto3DShaders.LIGHT_TYPE_SPOT);
                    writeVec4(dst, base + 16L, spot.direction().x(), spot.direction().y(), spot.direction().z(),
                            spot.range());
                    writeVec4(dst, base + 32L, lin.c0(), lin.c1(), lin.c2(), spot.intensity());
                    writeVec4(dst, base + 48L, cosOuter, invConeSpan, 0f, 0f);
                }
                case HemisphereLight3D ignored -> {
                    // Handled in hemiSky / hemiGround above.
                }
            }
        }
    }

    /// Packs the 192-byte std140 {@code PBRDrawUniforms} block matching {@link Oruto3DShaders} and {@code Oruto3DPBRShaders}.
    private static void packPBRDrawUniforms(MemorySegment dst, Mat4 world, Material3D mat, boolean instanced) {
        if (instanced) {
            Mat4.IDENTITY.writeRows(dst, Oruto3DShaders.PBR_DRAW_OFFSET_MODEL);
            Mat4.IDENTITY.writeNormalRows(dst, Oruto3DShaders.PBR_DRAW_OFFSET_NORMAL_MAT);
        } else {
            world.writeRows(dst, Oruto3DShaders.PBR_DRAW_OFFSET_MODEL);
            world.writeNormalRows(dst, Oruto3DShaders.PBR_DRAW_OFFSET_NORMAL_MAT);
        }
        Color baseLin = mat.baseColor().toLinearSRGB();
        writeVec4(dst, Oruto3DShaders.PBR_DRAW_OFFSET_BASE_COLOR,
                baseLin.c0(), baseLin.c1(), baseLin.c2(), baseLin.alpha());
        writeVec4(dst, Oruto3DShaders.PBR_DRAW_OFFSET_PBR_PARAMS,
                mat.metallic(), mat.roughness(), mat.normalScale(), mat.occlusionStrength());

        Color emLin = mat.emissiveColor().toLinearSRGB();
        float emInt = mat.emissiveIntensity();
        writeVec4(dst, Oruto3DShaders.PBR_DRAW_OFFSET_EMISSIVE_IOR,
                emLin.c0() * emInt, emLin.c1() * emInt, emLin.c2() * emInt, mat.dielectricF0());

        writeVec4(dst, Oruto3DShaders.PBR_DRAW_OFFSET_UV_TRANSFORM0,
                mat.uvOffsetX(), mat.uvOffsetY(), mat.uvScaleX(), mat.uvScaleY());

        float cosRot = (float) Math.cos(mat.uvRotation());
        float sinRot = (float) Math.sin(mat.uvRotation());
        float alphaCutoff = mat.alphaMode() == Material3D.AlphaMode.OPAQUE ? 0f : mat.alphaCutoff();
        int flags = 0;
        if (mat.normalTexture() != null) flags |= Oruto3DShaders.PBR_FLAG_HAS_NORMAL_MAP;
        if (!mat.lit()) flags |= Oruto3DShaders.PBR_FLAG_UNLIT;
        if (mat.doubleSided()) flags |= Oruto3DShaders.PBR_FLAG_DOUBLE_SIDED;
        writeVec4(dst, Oruto3DShaders.PBR_DRAW_OFFSET_UV_TRANSFORM1, cosRot, sinRot, alphaCutoff, flags);
    }

    /// Builds a row-major NDC remap matrix projecting {@code [-1, 1] x [-1, 1]} into {@code tileViewport}
    /// inside an {@code atlasWidth x atlasHeight} shared atlas render target.
    private static Mat4 buildTileViewportRemap(GPUViewport tileViewport, int atlasWidth, int atlasHeight) {
        float sx = (float) tileViewport.width() / atlasWidth;
        float sy = (float) tileViewport.height() / atlasHeight;
        float ox = (2f * tileViewport.x() + tileViewport.width() - atlasWidth) / atlasWidth;
        float oy = (atlasHeight - 2f * tileViewport.y() - tileViewport.height()) / atlasHeight;
        return new Mat4(
                sx, 0f, 0f, ox,
                0f, sy, 0f, oy,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f);
    }

    /// Packs the 256-byte lit uniform block used by the full-tile clear quad so {@code ambientSky == ambientGround == bgLin}
    /// outputs the exact linear clear color across the scissored tile while resetting depth to {@code 1.0f}.
    private static void packClearQuadUniform(MemorySegment dst, Color bgLin) {
        dst.fill((byte) 0);
        Mat4.IDENTITY.writeRows(dst, 0L);
        Mat4.IDENTITY.writeRows(dst, 64L);
        Mat4.IDENTITY.writeNormalRows(dst, 128L);
        // lightDir = +Z, keyIntensity = 0, ambientSky = ambientGround = bgLin, ambientIntensity = 1.
        writeVec4(dst, 176L, 0f, 0f, 1f, 0f);
        writeVec4(dst, 192L, 0f, 0f, 0f, 0f);
        writeVec4(dst, 208L, bgLin.c0(), bgLin.c1(), bgLin.c2(), 1f);
        writeVec4(dst, 224L, bgLin.c0(), bgLin.c1(), bgLin.c2(), 0f);
        writeVec4(dst, 240L, 0f, 1f, 0f, 0f);
    }

    /// Packs the 160-byte std140 {@code InfiniteGridUniforms} matching {@link Oruto3DShaders}.
    private static void packInfiniteGridUniforms(MemorySegment dst, Mat4 vp, Vec3 camPos, InfiniteGrid3D grid) {
        dst.fill((byte) 0);
        vp.writeRows(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_VP);
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_CAMERA_AND_PLANE,
                camPos.x(), camPos.y(), camPos.z(), grid.planeY());
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_GRID_PARAMS,
                grid.minorStep(), grid.majorStep(), grid.fadeRadius(), 1.0f);
        Color minorLin = grid.minorColor().toLinearSRGB();
        Color majorLin = grid.majorColor().toLinearSRGB();
        Color axisXLin = grid.axisXColor().toLinearSRGB();
        Color axisZLin = grid.axisZColor().toLinearSRGB();
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_MINOR_COLOR,
                minorLin.c0(), minorLin.c1(), minorLin.c2(), minorLin.alpha());
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_MAJOR_COLOR,
                majorLin.c0(), majorLin.c1(), majorLin.c2(), majorLin.alpha());
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_AXIS_X_COLOR,
                axisXLin.c0(), axisXLin.c1(), axisXLin.c2(), axisXLin.alpha());
        writeVec4(dst, Oruto3DShaders.INFINITE_GRID_OFFSET_AXIS_Z_COLOR,
                axisZLin.c0(), axisZLin.c1(), axisZLin.c2(), axisZLin.alpha());
    }

    /// Writes a packed {@code vec4} into {@code dst}.
    private static void writeVec4(MemorySegment dst, long offset, float x, float y, float z, float w) {
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset, x);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 4L, y);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 8L, z);
        dst.set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset + 12L, w);
    }

    /// Uploads and caches legacy mesh buffers, albedo textures, instance buffers, and translucent sorted index buffers.
    private void prepareDrawResources(Scene3DFlattener.FlattenedDraw draw, Vec3 camPos, long completedFence) {
        Mesh3D mesh = draw.mesh();
        Material3D mat = draw.material();
        prepareMeshAndTexture(mesh, mat.baseColor(), mat.albedoTexture(), completedFence);
        prepareInstancesAndSorting(draw, camPos, completedFence);
    }

    /// Uploads and caches PBR 80-byte mesh buffers, all PBR material textures, instances, and sorted translucent indices.
    private void preparePBRDrawResources(Scene3DFlattener.FlattenedDraw draw, Vec3 camPos, long completedFence) {
        Material3D mat = draw.material();
        boolean needsTangents = mat.normalTexture() != null;
        preparePBRMeshAndInstances(draw, needsTangents, completedFence);
        prepareTexture(mat.albedoTexture(), mat.albedoTexture() != null && mat.albedoTexture().srgb(), completedFence);
        prepareTexture(mat.metallicRoughnessTexture(), false, completedFence);
        prepareTexture(mat.normalTexture(), false, completedFence);
        prepareTexture(mat.occlusionTexture(), false, completedFence);
        prepareTexture(mat.emissiveTexture(), mat.emissiveTexture() != null && mat.emissiveTexture().srgb(), completedFence);
        prepareInstancesAndSorting(draw, camPos, completedFence);
    }

    /// Uploads and caches the 80-byte PBR vertex buffer and optional instance buffer for a draw.
    private void preparePBRMeshAndInstances(Scene3DFlattener.FlattenedDraw draw, boolean needsTangents, long completedFence) {
        Mesh3D mesh = draw.mesh();
        boolean useTangents = mesh.hasTangents() || (needsTangents && mesh.topology() == GPUTopology.TRIANGLES);
        PBRMeshKey key = new PBRMeshKey(mesh.revisionId(), useTangents);
        seenPBRMeshes.add(key);
        @Nullable CachedMesh cachedMesh = pbrMeshCache.get(key);
        if (cachedMesh == null) {
            cachedMesh = uploadPBRMesh(mesh, useTangents);
            pbrMeshCache.put(key, cachedMesh);
        }
        cachedMesh.touch(frameCounter, completedFence);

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
        }
    }

    /// Looks up the cached 80-byte PBR mesh preferring the tangent-equipped entry when present.
    private @Nullable CachedMesh lookupPBRMesh(Mesh3D mesh) {
        @Nullable CachedMesh withTan = pbrMeshCache.get(new PBRMeshKey(mesh.revisionId(), true));
        if (withTan != null) return withTan;
        return pbrMeshCache.get(new PBRMeshKey(mesh.revisionId(), false));
    }

    /// Uploads and caches instance buffers and translucent sorted index buffers.
    private void prepareInstancesAndSorting(Scene3DFlattener.FlattenedDraw draw, Vec3 camPos, long completedFence) {
        Mesh3D mesh = draw.mesh();
        Material3D mat = draw.material();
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

    /// Uploads and caches legacy mesh geometry and optional albedo texture.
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
        prepareTexture(tex, false, completedFence);
    }

    /// Uploads and caches a {@link Texture3D}, optionally linearizing sRGB texels for PBR shaders.
    private void prepareTexture(@Nullable Texture3D tex, boolean linearizeSrgb, long completedFence) {
        if (tex == null) return;
        TextureKey key = new TextureKey(tex.id(), linearizeSrgb);
        seenTextures.add(key);
        @Nullable CachedTexture cachedTex = textureCache.get(key);
        if (cachedTex == null) {
            cachedTex = uploadTexture(tex, linearizeSrgb);
            textureCache.put(key, cachedTex);
        }
        cachedTex.touch(frameCounter, completedFence);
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

    /// Packs and uploads an 80-byte-per-instance GPU vertex stream.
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

    /// Uploads a legacy 64-byte-per-vertex mesh (multiplying vertex colors by {@code baseColor} when non-white).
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

    /// Uploads an 80-byte-per-vertex PBR mesh ({@code position, normal, tangent, uv, color}).
    private CachedMesh uploadPBRMesh(Mesh3D mesh, boolean computeTangentsIfMissing) {
        Mesh3D source = mesh;
        if (!source.hasTangents() && computeTangentsIfMissing && source.topology() == GPUTopology.TRIANGLES) {
            source = source.computeTangents();
        }
        int vCount = source.vertexCount();
        float[] rawVerts = source.vertexData();
        float @Nullable [] rawTan = source.rawTangents();
        float[] packed = new float[vCount * PBR_FLOATS_PER_VERTEX];
        for (int i = 0; i < vCount; i++) {
            int s = i * Mesh3D.FLOATS_PER_VERTEX;
            int d = i * PBR_FLOATS_PER_VERTEX;
            // location 0: position (vec4)
            packed[d] = rawVerts[s];
            packed[d + 1] = rawVerts[s + 1];
            packed[d + 2] = rawVerts[s + 2];
            packed[d + 3] = rawVerts[s + 3];
            // location 1: normal (vec4)
            packed[d + 4] = rawVerts[s + 4];
            packed[d + 5] = rawVerts[s + 5];
            packed[d + 6] = rawVerts[s + 6];
            packed[d + 7] = rawVerts[s + 7];
            // location 2: tangent (vec4)
            if (rawTan != null) {
                int t = i * 4;
                packed[d + 8] = rawTan[t];
                packed[d + 9] = rawTan[t + 1];
                packed[d + 10] = rawTan[t + 2];
                packed[d + 11] = rawTan[t + 3];
            } else {
                packed[d + 8] = 1f;
                packed[d + 9] = 0f;
                packed[d + 10] = 0f;
                packed[d + 11] = 1f;
            }
            // location 3: uv (vec4)
            packed[d + 12] = rawVerts[s + 8];
            packed[d + 13] = rawVerts[s + 9];
            packed[d + 14] = rawVerts[s + 10];
            packed[d + 15] = rawVerts[s + 11];
            // location 4: color (vec4)
            packed[d + 16] = rawVerts[s + 12];
            packed[d + 17] = rawVerts[s + 13];
            packed[d + 18] = rawVerts[s + 14];
            packed[d + 19] = rawVerts[s + 15];
        }
        long vBytes = (long) packed.length * Float.BYTES;
        long iBytes = source.indexByteSize();
        GPUBuffer vb = device.createBuffer(new GPUBufferDescriptor(
                vBytes, GPUBufferUsage.VERTEX.mask(), true, "Mesh3dPBRVB"));
        GPUBuffer ib = device.createBuffer(new GPUBufferDescriptor(
                iBytes, GPUBufferUsage.INDEX.mask(), true, "Mesh3dPBRIB"));
        try {
            vb.upload(MemorySegment.ofArray(packed), 0L, 0L, vBytes);
            ib.upload(MemorySegment.ofArray(source.indices()), 0L, 0L, iBytes);
            return new CachedMesh(vb, ib, vCount, source.indexCount());
        } catch (RuntimeException | Error ex) {
            vb.close();
            ib.close();
            throw ex;
        }
    }

    /// Uploads an RGBA8 texture asset to the GPU, optionally decoding sRGB channels to linear.
    private CachedTexture uploadTexture(Texture3D texture, boolean linearizeSrgb) {
        GPUTexture gpuTex = device.createTexture(new GPUTextureDescriptor(
                texture.width(), texture.height(), GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(),
                linearizeSrgb ? "Mesh3dTexLinear" : "Mesh3dTex"));
        try {
            byte[] raw = texture.rawPixels();
            byte[] uploadBytes = raw;
            if (linearizeSrgb) {
                uploadBytes = new byte[raw.length];
                for (int i = 0; i < raw.length; i += 4) {
                    uploadBytes[i] = (byte) Math.clamp(Math.round(Color.srgb8ToLinear(raw[i] & 0xFF) * 255f), 0, 255);
                    uploadBytes[i + 1] = (byte) Math.clamp(Math.round(Color.srgb8ToLinear(raw[i + 1] & 0xFF) * 255f), 0, 255);
                    uploadBytes[i + 2] = (byte) Math.clamp(Math.round(Color.srgb8ToLinear(raw[i + 2] & 0xFF) * 255f), 0, 255);
                    uploadBytes[i + 3] = raw[i + 3];
                }
            }
            gpuTex.uploadRegion(0, 0, texture.width(), texture.height(),
                    MemorySegment.ofArray(uploadBytes), texture.width() * 4);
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
        if (pbrMeshCache.size() > seenPBRMeshes.size()) {
            var meshIt = pbrMeshCache.entrySet().iterator();
            while (meshIt.hasNext()) {
                var entry = meshIt.next();
                CachedMesh cm = entry.getValue();
                if (!seenPBRMeshes.contains(entry.getKey())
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
        Set<Long> evictedTextureIds = null;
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
                    if (evictedTextureIds == null) {
                        evictedTextureIds = new HashSet<>();
                    }
                    evictedTextureIds.add(entry.getKey().textureId());
                }
            }
        }
        if (bindGroupCache.size() > seenBindGroups.size() || evictedTextureIds != null) {
            var bgIt = bindGroupCache.entrySet().iterator();
            while (bgIt.hasNext()) {
                var entry = bgIt.next();
                BindGroupKey key = entry.getKey();
                CachedBindGroup cbg = entry.getValue();
                boolean texEvicted = evictedTextureIds != null && evictedTextureIds.contains(key.textureId());
                boolean stale = !seenBindGroups.contains(key)
                        && frameCounter - cbg.lastFrame >= 4L
                        && completedFence >= cbg.lastSubmitCompletedFence + 3L;
                if (texEvicted || stale) {
                    cbg.bindGroup.close();
                    bgIt.remove();
                }
            }
        }
        if (pbrSceneBindGroupCache.size() > seenPBRSceneBindGroups.size()) {
            var bgIt = pbrSceneBindGroupCache.entrySet().iterator();
            while (bgIt.hasNext()) {
                var entry = bgIt.next();
                CachedBindGroup cbg = entry.getValue();
                if (!seenPBRSceneBindGroups.contains(entry.getKey())
                        && frameCounter - cbg.lastFrame >= 4L
                        && completedFence >= cbg.lastSubmitCompletedFence + 3L) {
                    cbg.bindGroup.close();
                    bgIt.remove();
                }
            }
        }
        if (pbrDrawBindGroupCache.size() > seenPBRDrawBindGroups.size() || evictedTextureIds != null) {
            var bgIt = pbrDrawBindGroupCache.entrySet().iterator();
            while (bgIt.hasNext()) {
                var entry = bgIt.next();
                PBRDrawBindGroupKey key = entry.getKey();
                CachedBindGroup cbg = entry.getValue();
                boolean texEvicted = evictedTextureIds != null && (
                        evictedTextureIds.contains(key.albedoId())
                                || evictedTextureIds.contains(key.mrId())
                                || evictedTextureIds.contains(key.normalId())
                                || evictedTextureIds.contains(key.occId())
                                || evictedTextureIds.contains(key.emissiveId()));
                boolean stale = !seenPBRDrawBindGroups.contains(key)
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
        var pbrMeshIt = pbrMeshCache.entrySet().iterator();
        while (pbrMeshIt.hasNext()) {
            var entry = pbrMeshIt.next();
            if (!seenPBRMeshes.contains(entry.getKey())) {
                entry.getValue().close();
                pbrMeshIt.remove();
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
        var pbrSceneBgIt = pbrSceneBindGroupCache.entrySet().iterator();
        while (pbrSceneBgIt.hasNext()) {
            var entry = pbrSceneBgIt.next();
            if (!seenPBRSceneBindGroups.contains(entry.getKey())) {
                entry.getValue().bindGroup.close();
                pbrSceneBgIt.remove();
            }
        }
        var pbrDrawIt = pbrDrawBindGroupCache.entrySet().iterator();
        while (pbrDrawIt.hasNext()) {
            var entry = pbrDrawIt.next();
            if (!seenPBRDrawBindGroups.contains(entry.getKey())) {
                entry.getValue().bindGroup.close();
                pbrDrawIt.remove();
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

    /// Releases all cached pipelines, bind groups, samplers, compute atlases, ring buffers, meshes, textures, and transient pools.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (GPURenderPipeline pipeline : pipelineCache.values()) {
            pipeline.close();
        }
        pipelineCache.clear();
        for (GPURenderPipeline pipeline : pbrPipelineCache.values()) {
            pipeline.close();
        }
        pbrPipelineCache.clear();
        for (GPURenderPipeline pipeline : shadowPipelineCache.values()) {
            pipeline.close();
        }
        shadowPipelineCache.clear();
        for (GPURenderPipeline pipeline : gridPipelineCache.values()) {
            pipeline.close();
        }
        gridPipelineCache.clear();
        for (GPURenderPipeline pipeline : tileClearPipelineCache.values()) {
            pipeline.close();
        }
        tileClearPipelineCache.clear();
        for (GPUBindGroup bg : gridBindGroupCache.values()) {
            bg.close();
        }
        gridBindGroupCache.clear();
        if (gridBindGroupLayout != null) {
            gridBindGroupLayout.close();
            gridBindGroupLayout = null;
        }
        if (gridVertexBuffer != null) {
            gridVertexBuffer.close();
            gridVertexBuffer = null;
        }
        if (gridIndexBuffer != null) {
            gridIndexBuffer.close();
            gridIndexBuffer = null;
        }
        if (tileClearQuad != null) {
            tileClearQuad.close();
            tileClearQuad = null;
        }
        wireframeCache.clear();
        if (iblPipeline != null) {
            iblPipeline.close();
            iblPipeline = null;
        }
        for (CachedBindGroup bg : bindGroupCache.values()) {
            bg.bindGroup.close();
        }
        bindGroupCache.clear();
        for (CachedBindGroup bg : pbrSceneBindGroupCache.values()) {
            bg.bindGroup.close();
        }
        pbrSceneBindGroupCache.clear();
        for (CachedBindGroup bg : pbrDrawBindGroupCache.values()) {
            bg.bindGroup.close();
        }
        pbrDrawBindGroupCache.clear();
        for (GPUBindGroup bg : shadowSceneBindGroupCache.values()) {
            bg.close();
        }
        shadowSceneBindGroupCache.clear();
        for (GPUBindGroup bg : shadowDrawBindGroupCache.values()) {
            bg.close();
        }
        shadowDrawBindGroupCache.clear();
        for (GPUBindGroup bg : iblBindGroups.values()) {
            bg.close();
        }
        iblBindGroups.clear();
        for (GPUBuffer buf : iblUniformBuffers.values()) {
            buf.close();
        }
        iblUniformBuffers.clear();
        for (GPUTexture tex : iblComputeTextures.values()) {
            tex.close();
        }
        iblComputeTextures.clear();
        for (GPUSampler sampler : samplerCache.values()) {
            sampler.close();
        }
        samplerCache.clear();
        linearSampler = null;
        nearestSampler = null;
        shadowSampler = null;
        if (whiteTexture != null) {
            whiteTexture.close();
            whiteTexture = null;
        }
        if (defaultNormalTexture != null) {
            defaultNormalTexture.close();
            defaultNormalTexture = null;
        }
        if (dummyDepthTexture != null) {
            dummyDepthTexture.close();
            dummyDepthTexture = null;
        }
        if (bindGroupLayout != null) {
            bindGroupLayout.close();
            bindGroupLayout = null;
        }
        if (pbrSceneLayout != null) {
            pbrSceneLayout.close();
            pbrSceneLayout = null;
        }
        if (pbrDrawLayout != null) {
            pbrDrawLayout.close();
            pbrDrawLayout = null;
        }
        if (shadowSceneLayout != null) {
            shadowSceneLayout.close();
            shadowSceneLayout = null;
        }
        if (shadowDrawLayout != null) {
            shadowDrawLayout.close();
            shadowDrawLayout = null;
        }
        if (iblBindGroupLayout != null) {
            iblBindGroupLayout.close();
            iblBindGroupLayout = null;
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
        for (CachedMesh mesh : pbrMeshCache.values()) {
            mesh.close();
        }
        pbrMeshCache.clear();
        for (CachedTexture tex : textureCache.values()) {
            tex.texture().close();
        }
        textureCache.clear();
        if (uniformBuffer != null) {
            uniformBuffer.close();
            uniformBuffer = null;
            uniformCapacitySlots = 0;
        }
        renderGraph.close();
        transientPool.close();
        Arrays.fill(drawAllocations, null);
        Arrays.fill(shadowDrawAllocations, null);
        flattener.clear();
    }

    /// Per-frame state shared between {@code PBROpaquePass} and {@code PBRTranslucentPass}.
    @NotNullByDefault
    private static final class PBRFrameState {
        /// Active scene snapshot.
        final Scene3D scene;
        /// Resolved lighting rig (including scene-graph lights).
        final LightRig3D lights;
        /// Optional environment descriptor.
        final @Nullable Environment3D env;
        /// World-space camera position.
        final Vec3 camPos;
        /// Index of shadow-casting directional light in {@link #lights}, or {@code -1}.
        final int shadowLightIndex;
        /// Whether a live shadow depth map is bound this frame.
        final boolean hasShadow;
        /// Light-space view-projection matrix.
        final Mat4 shadowVP;
        /// Shadow depth bias.
        final float shadowDepthBias;
        /// Shadow normal offset bias.
        final float shadowNormalBias;
        /// Completed fence observed at frame start.
        final long completedFence;
        /// Target width (populated lazily if negative).
        int width;
        /// Target height (populated lazily if negative).
        int height;
        /// Cached view-projection matrix.
        @Nullable Mat4 vp;
        /// Target color format.
        @Nullable GPUTextureFormat colorFormat;
        /// Target depth format.
        @Nullable GPUTextureFormat depthFormat;
        /// True when rendering {@link Viewport3DShadingMode#NORMALS}.
        final boolean normalsMode;
        /// Allocated PBR scene uniform slice.
        MappableRingBuffer.@Nullable RingAllocation pbrSceneAlloc;
        /// Bound PBR set-0 bind group.
        @Nullable GPUBindGroup pbrSceneGroup;
        /// True once uniforms, buffers, pipelines, and bind groups are flushed.
        boolean prepared;

        /// Captures per-frame lighting and shadow configuration.
        PBRFrameState(Scene3D scene, LightRig3D lights, @Nullable Environment3D env, Vec3 camPos,
                      int shadowLightIndex, boolean hasShadow, Mat4 shadowVP,
                      float shadowDepthBias, float shadowNormalBias,
                      int knownWidth, int knownHeight, @Nullable Mat4 knownVP,
                      @Nullable GPUTextureFormat knownColorFormat, @Nullable GPUTextureFormat knownDepthFormat,
                      boolean normalsMode,
                      long completedFence) {
            this.scene = scene;
            this.lights = lights;
            this.env = env;
            this.camPos = camPos;
            this.shadowLightIndex = shadowLightIndex;
            this.hasShadow = hasShadow;
            this.shadowVP = shadowVP;
            this.shadowDepthBias = shadowDepthBias;
            this.shadowNormalBias = shadowNormalBias;
            this.width = knownWidth;
            this.height = knownHeight;
            this.vp = knownVP;
            this.colorFormat = knownColorFormat;
            this.depthFormat = knownDepthFormat;
            this.normalsMode = normalsMode;
            this.completedFence = completedFence;
        }

        /// Prepares and flushes PBR/legacy uniforms, buffers, pipelines, and bind groups once before color passes draw.
        void ensurePrepared(
                GPU3DSceneRenderer renderer,
                GPUProgrammableDevice progDevice,
                GPUProgrammableEncoder progEncoder,
                GPUTexture colorTex,
                GPUTexture depthTex,
                @Nullable GPUTexture shadowTex,
                @Nullable GPUTexture iblTex
        ) {
            if (prepared) return;
            prepared = true;

            width = width > 0 ? width : colorTex.width();
            height = height > 0 ? height : colorTex.height();
            colorFormat = colorFormat != null ? colorFormat : colorTex.format();
            depthFormat = depthFormat != null ? depthFormat : depthTex.format();
            Mat4 activeVP = vp != null ? vp : scene.camera().viewProjectionMatrix((float) width / (float) height);
            vp = activeVP;

            renderer.beginRingFrameIfNeeded();
            MappableRingBuffer ring = Objects.requireNonNull(renderer.uniformRing);
            int totalDraws = renderer.opaqueCount + renderer.translucentCount;
            if (renderer.drawAllocations.length < totalDraws) {
                renderer.drawAllocations = new MappableRingBuffer.RingAllocation[
                        Math.max(renderer.drawAllocations.length * 2, totalDraws)];
            }

            // Prepare IBL texture: compute-prefiltered cache when available, or CPU octahedralAtlas upload fallback.
            GPUTexture boundIBL;
            if (iblTex != null) {
                boundIBL = iblTex;
            } else if (env != null && renderer.iblComputeTextures.containsKey(env.kind())) {
                boundIBL = Objects.requireNonNull(renderer.iblComputeTextures.get(env.kind()));
            } else if (env != null) {
                Texture3D atlas = env.octahedralAtlas();
                renderer.prepareTexture(atlas, false, completedFence);
                boundIBL = Objects.requireNonNull(
                        renderer.textureCache.get(new TextureKey(atlas.id(), false))).texture();
            } else {
                boundIBL = Objects.requireNonNull(renderer.whiteTexture);
            }

            // Prepare shadow texture (or clear 1x1 dummy depth texture once when shadows are off).
            GPUTexture boundShadow;
            if (shadowTex != null) {
                boundShadow = shadowTex;
            } else {
                renderer.ensureDummyDepthCleared(progEncoder);
                boundShadow = Objects.requireNonNull(renderer.dummyDepthTexture);
            }

            // Pack PBRSceneUniforms (480 bytes).
            MappableRingBuffer.RingAllocation sceneAlloc = ring.allocate(
                    Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES, renderer.uniformAlignment);
            packPBRSceneUniforms(sceneAlloc.mapped(), activeVP, shadowVP, camPos, lights, env,
                    shadowLightIndex, hasShadow, shadowDepthBias, shadowNormalBias, renderer.shadowMapSize);
            pbrSceneAlloc = sceneAlloc;

            // Pack per-draw uniforms for opaque and translucent draws (supporting mixed PBR + legacy).
            Color keyLin = lights.keyColor().toLinearSRGB();
            Color skyLin = lights.ambientSky().toLinearSRGB();
            Color gndLin = lights.ambientGround().toLinearSRGB();
            int slot = 0;
            for (int i = 0; i < renderer.opaqueCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = renderer.flattener.drawAt(renderer.opaqueIndices[i]);
                renderer.drawAllocations[slot++] = prepareAndPackDraw(
                        renderer, ring, draw, activeVP, keyLin, skyLin, gndLin);
            }
            for (int i = 0; i < renderer.translucentCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = renderer.flattener.drawAt((int) renderer.translucentOrder[i]);
                renderer.drawAllocations[slot++] = prepareAndPackDraw(
                        renderer, ring, draw, activeVP, keyLin, skyLin, gndLin);
            }
            ring.flush();

            // Pre-create pipelines and bind groups before opening PBROpaquePass.
            pbrSceneGroup = renderer.getOrCreatePBRSceneBindGroup(
                    progDevice, sceneAlloc.buffer(), boundIBL, boundShadow, completedFence);
            for (int i = 0; i < totalDraws; i++) {
                Scene3DFlattener.FlattenedDraw draw = i < renderer.opaqueCount
                        ? renderer.flattener.drawAt(renderer.opaqueIndices[i])
                        : renderer.flattener.drawAt((int) renderer.translucentOrder[i - renderer.opaqueCount]);
                MappableRingBuffer.RingAllocation alloc = Objects.requireNonNull(renderer.drawAllocations[i]);
                if (normalsMode || draw.material().pbr()) {
                    renderer.getOrCreatePBRPipeline(progDevice, draw, colorFormat, depthFormat, normalsMode);
                    renderer.getOrCreatePBRDrawBindGroup(progDevice, alloc.buffer(), draw.material(), completedFence);
                } else {
                    renderer.getOrCreatePipeline(progDevice, draw, colorFormat, depthFormat);
                    renderer.getOrCreateBindGroup(progDevice, alloc.buffer(), draw.material().albedoTexture(), completedFence);
                }
            }
            renderer.sweepRetired(completedFence);
        }

        /// Prepares resources and packs either a PBR or legacy draw uniform slice.
        private MappableRingBuffer.RingAllocation prepareAndPackDraw(
                GPU3DSceneRenderer renderer,
                MappableRingBuffer ring,
                Scene3DFlattener.FlattenedDraw draw,
                Mat4 activeVP,
                Color keyLin,
                Color skyLin,
                Color gndLin
        ) {
            if (normalsMode || draw.material().pbr()) {
                renderer.preparePBRDrawResources(draw, camPos, completedFence);
                MappableRingBuffer.RingAllocation alloc = ring.allocate(
                        Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES, renderer.uniformAlignment);
                packPBRDrawUniforms(alloc.mapped(), draw.worldTransform(), draw.material(), draw.instances() != null);
                return alloc;
            }
            renderer.prepareDrawResources(draw, camPos, completedFence);
            MappableRingBuffer.RingAllocation alloc = ring.allocate(
                    GPU3DPipelineKind.UNIFORM_SIZE_BYTES, renderer.uniformAlignment);
            packUniform(alloc.mapped(), 0L, draw.worldTransform(), activeVP, camPos, lights, draw.material(),
                    keyLin, skyLin, gndLin, draw.instances() != null);
            return alloc;
        }

        /// Releases references held across color passes.
        void finish() {
            pbrSceneAlloc = null;
            pbrSceneGroup = null;
        }
    }

    /// Cache key pairing immutable mesh revision ID with tint color.
    @NotNullByDefault
    private record MeshKey(long revisionId, int tintRGBA8) {}

    /// Cache key pairing immutable mesh revision ID with tangent availability.
    @NotNullByDefault
    private record PBRMeshKey(long revisionId, boolean hasTangents) {}

    /// Cache key pairing {@link Texture3D#id()} with whether sRGB channels were linearized on upload.
    @NotNullByDefault
    private record TextureKey(long textureId, boolean linearizedSRGB) {}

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

    /// Cache key identifying a legacy programmable {@link GPURenderPipeline} variant.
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

    /// Cache key identifying a PBR or world-normal inspection {@link GPURenderPipeline} variant.
    @NotNullByDefault
    private record PBRPipelineKey(
            boolean instanced,
            boolean normalsMode,
            GPUTopology topology,
            GPUCullMode cullMode,
            GPUDepthState depthState,
            GPUBlendState blendState,
            GPUTextureFormat colorFormat,
            GPUTextureFormat depthFormat
    ) {}

    /// Cache key identifying a target-format-specific grid or tile-clear pipeline.
    @NotNullByDefault
    private record GridPipelineKey(GPUTextureFormat colorFormat, GPUTextureFormat depthFormat) {}

    /// Cache key identifying a depth-only shadow {@link GPURenderPipeline} variant.
    @NotNullByDefault
    private record ShadowPipelineKey(boolean instanced, GPUTopology topology, GPUCullMode cullMode) {}

    /// Cache key identifying a legacy set-0 {@link GPUBindGroup}.
    @NotNullByDefault
    private record BindGroupKey(GPUBuffer uniformBuffer, long textureId, GPUFilterMode filterMode) {}

    /// Cache key identifying a PBR set-0 {@link GPUBindGroup}.
    @NotNullByDefault
    private record PBRSceneBindGroupKey(GPUBuffer uniformBuffer, GPUTexture iblTexture, GPUTexture shadowTexture) {}

    /// Cache key identifying a PBR set-1 {@link GPUBindGroup}.
    @NotNullByDefault
    private record PBRDrawBindGroupKey(
            GPUBuffer uniformBuffer,
            long albedoId,
            long mrId,
            long normalId,
            long occId,
            long emissiveId,
            GPUSamplerDescriptor samplerDescriptor
    ) {}

    /// Uploaded GPU vertex + index buffers for one mesh variant.
    @NotNullByDefault
    private static final class CachedMesh implements AutoCloseable {
        /// Uploaded vertex buffer.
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

    /// Uploaded GPU texture handle.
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

    /// Cached bind group tracking eviction timestamps.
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
