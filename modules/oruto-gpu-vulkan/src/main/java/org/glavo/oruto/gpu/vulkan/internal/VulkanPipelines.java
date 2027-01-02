package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderEntryReflection;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Device-local UI pipelines sharing one reflected descriptor layout and driver cache.
@NotNullByDefault
final class VulkanPipelines implements AutoCloseable {
    /// Compatible passes differ only in attachment initialization.
    @NotNullByDefault
    private record Pass(int format, GPULoadAction load) {}

    /// Viewport and scissor are dynamic and never enter the pipeline key.
    @NotNullByDefault
    private record Pipeline(GPUPipelineKind kind, GPUBlendState blend, int format) {}

    /// 3D render pass key covering color format and load ops.
    @NotNullByDefault
    private record Pass3D(int colorFormat, GPULoadAction colorLoad, boolean clearDepth) {}

    /// 3D pipeline cache key.
    @NotNullByDefault
    private record Pipeline3D(GPU3DPipelineKind kind, GPUBlendState blend, GPUDepthState depth,
                              GPUCullMode cull, GPUTopology topology, int colorFormat) {}

    /// Programmable render-pass cache key covering attachment formats and load/store operations.
    @NotNullByDefault
    private record ProgrammablePassKey(
            @Unmodifiable List<Integer> colorFormats,
            int depthFormat,
            @Unmodifiable List<Integer> colorLoadOps,
            @Unmodifiable List<Integer> colorStoreOps,
            int depthLoadOp,
            int depthStoreOp
    ) {}

    /// Device owning all cached handles.
    private final VulkanDevice d;
    /// Named SPIR-V stages and host-side interface metadata.
    private final ShaderBundle shaders = OrutoUIShaders.compileBundle();
    /// Disk cache for this adapter and driver.
    private final PipelineCacheFile file;
    /// Created shader modules by entry point.
    private final Map<String, Long> modules = new HashMap<>();
    /// Render passes shared by all targets of each format.
    private final Map<Pass, Long> passes = new HashMap<>();
    /// Lazily created graphics pipelines.
    private final Map<Pipeline, Long> pipelines = new HashMap<>();
    /// Uniform and image descriptors in set zero.
    final long descriptorLayout;
    /// Common pipeline layout.
    final long layout;
    /// Clamp-to-edge point sampler.
    private final long nearest;
    /// Clamp-to-edge bilinear sampler.
    private final long linear;
    /// Vulkan pipeline cache handle.
    private long cache;
    /// Actual byte count returned by a successful cache export, or -1 before one succeeds.
    long exportedCacheBytes = -1;
    /// Lazily initialized 3D mesh shader bundle, descriptor layout, pipeline layout, passes, and pipelines.
    private @org.jetbrains.annotations.Nullable ShaderBundle meshShaders;
    private final Map<String, Long> meshModules = new HashMap<>();
    private final Map<Pass3D, Long> meshPasses = new HashMap<>();
    private final Map<Pipeline3D, Long> meshPipelines = new HashMap<>();
    /// Cached programmable render passes keyed by attachment format and load/store signature.
    private final Map<ProgrammablePassKey, Long> programmablePasses = new HashMap<>();
    /// Cached programmable graphics pipelines keyed by {@link GPURenderPipelineDescriptor#stateCacheKey()}.
    private final Map<String, Long> programmablePipelines = new HashMap<>();
    /// Cached programmable compute pipelines keyed by {@link GPUComputePipelineDescriptor#stateCacheKey()}.
    private final Map<String, Long> computePipelines = new HashMap<>();
    long meshDescriptorLayout;
    long meshLayout;

    /// Creates immutable resources while deferring pipeline specialization until first draw.
    VulkanPipelines(VulkanDevice d) {
        this.d = d;
        file = new PipelineCacheFile(d.properties);
        try (var a = Arena.ofConfined()) {
            cache = createCache(a, file.read());
            for (var entry : shaders.entries().values()) {
                byte[] code = shaders.payload(entry.name(), ShaderTarget.SPIRV_1_3);
                var info = struct(a, 40, 16);
                put(info, 24, code.length);
                ptr(info, 32, a.allocate(code.length, 4).copyFrom(MemorySegment.ofArray(code)));
                modules.put(entry.name(), create(a, CREATE_SHADER_MODULE, info));
            }
            descriptorLayout = createDescriptorLayout(a);
            var info = struct(a, 48, 30);
            i(info, 20, 1);
            ptr(info, 24, a.allocateFrom(JAVA_LONG, descriptorLayout));
            layout = create(a, CREATE_PIPELINE_LAYOUT, info);
            nearest = createSampler(a, 0);
            linear = createSampler(a, 1);
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    /// Creates one object with default Vulkan allocation callbacks.
    private long create(Arena a, VKCall call, MemorySegment info) {
        var out = a.allocate(JAVA_LONG);
        d.check(d.vk.call(call, d.handle, info, 0L, out));
        return out.get(JAVA_LONG, 0);
    }

    /// Retries with no initial data if the driver rejects the serialized cache.
    private long createCache(Arena a, byte @Unmodifiable [] bytes) {
        var info = struct(a, 40, 17);
        if (bytes.length != 0) {
            put(info, 24, bytes.length);
            ptr(info, 32, a.allocate(bytes.length, 8).copyFrom(MemorySegment.ofArray(bytes)));
            var out = a.allocate(JAVA_LONG);
            long result = d.vk.call(CREATE_PIPELINE_CACHE, d.handle, info, 0L, out);
            if (result == 0) return out.get(JAVA_LONG, 0);
            if (result == -4) d.check(result);
            put(info, 24, 0);
            put(info, 32, 0);
        }
        return create(a, CREATE_PIPELINE_CACHE, info);
    }

    /// Exports a complete cache when the device supports it.
    void saveCache() {
        if (!file.enabled() || cache == 0 || d.isLost()) return;
        try (var a = Arena.ofConfined()) {
            var size = a.allocate(JAVA_LONG);
            long result = d.vk.call(GET_PIPELINE_CACHE_DATA, d.handle, cache, size, 0L);
            if (result == -4) d.check(result);
            long length = size.get(JAVA_LONG, 0);
            if (result != 0 || length < 32 || length > PipelineCacheFile.LIMIT - 4) return;
            var bytes = a.allocate(length, 8);
            result = d.vk.call(GET_PIPELINE_CACHE_DATA, d.handle, cache, size, bytes);
            if (result == -4) d.check(result);
            if (result != 0) return;
            // The first query gives an upper bound. Some drivers return less than a complete header.
            exportedCacheBytes = size.get(JAVA_LONG, 0);
            if (exportedCacheBytes < 32 || exportedCacheBytes > length) return;
            file.save(bytes.asSlice(0, exportedCacheBytes));
        }
    }

    /// Maps the shared bundle contract to dynamic uniforms and separate images and samplers.
    private long createDescriptorLayout(Arena a) {
        var bindings = shaders.entries().values().iterator().next().bindings();
        var data = a.allocate(24L * bindings.size(), 8);
        int offset = 0;
        for (var binding : bindings) {
            if (binding.set() != 0) throw new IllegalStateException("Expected a single descriptor set");
            int type = switch (binding.kind()) {
                case UNIFORM_BUFFER -> 8;
                case SAMPLED_IMAGE, DEPTH_IMAGE -> 2;
                case SAMPLER, COMPARISON_SAMPLER -> 0;
                case READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER -> 7;
                case STORAGE_IMAGE -> 3;
            };
            i(data, offset, binding.binding());
            i(data, offset + 4, type);
            i(data, offset + 8, 1);
            i(data, offset + 12, type == 8 ? 17 : 16);
            offset += 24;
        }
        var info = struct(a, 32, 32);
        i(info, 20, bindings.size());
        ptr(info, 24, data);
        return create(a, CREATE_DESCRIPTOR_SET_LAYOUT, info);
    }

    /// Creates a normalized, single-mip clamp sampler.
    private long createSampler(Arena a, int filter) {
        var info = struct(a, 80, 31);
        i(info, 20, filter);
        i(info, 24, filter);
        for (int offset = 32; offset <= 40; offset += 4) i(info, offset, 2);
        return create(a, CREATE_SAMPLER, info);
    }

    /// Returns the shared sampler for a draw.
    long sampler(GPUFilterMode filter) {
        return filter == GPUFilterMode.LINEAR ? linear : nearest;
    }

    /// Gets the one-color render pass with explicit layout transitions outside the pass.
    long pass(int format, GPULoadAction action) {
        return passes.computeIfAbsent(new Pass(format, action), this::createPass);
    }

    /// Keeps all rendered pixels available to subsequent passes and transfers.
    private long createPass(Pass pass) {
        try (var a = Arena.ofConfined()) {
            int load = switch (pass.load()) {
                case LOAD -> 0;
                case CLEAR -> 1;
                case DONT_CARE -> 2;
            };
            var attachment = a.allocateFrom(JAVA_INT, 0, pass.format(), 1, load, 0, 2, 1, 2, 2);
            var subpass = a.allocate(72, 8);
            i(subpass, 24, 1);
            ptr(subpass, 32, a.allocateFrom(JAVA_INT, 0, 2));
            var info = struct(a, 64, 38);
            i(info, 20, 1);
            ptr(info, 24, attachment);
            i(info, 32, 1);
            ptr(info, 40, subpass);
            return create(a, CREATE_RENDER_PASS, info);
        }
    }

    /// Retrieves a pipeline compatible with every pass for this format.
    long pipeline(GPUPipelineKind kind, GPUBlendState blend, int format) {
        return pipelines.computeIfAbsent(new Pipeline(kind, blend, format), this::createPipeline);
    }

    /// Configures an instanced triangle strip with dynamic viewport and scissor.
    private long createPipeline(Pipeline key) {
        try (var a = Arena.ofConfined()) {
            String suffix = key.kind().name().toLowerCase(Locale.ROOT);
            var stages = a.allocate(96, 8);
            var vertex = shaders.entries().get("vs_" + suffix);
            stage(a, stages, vertex, 1);
            stage(a, stages.asSlice(48), shaders.entries().get("ps_" + suffix), 16);
            var assembly = struct(a, 32, 20);
            i(assembly, 20, 4);
            var viewport = struct(a, 48, 22);
            i(viewport, 20, 1);
            i(viewport, 32, 1);
            var raster = struct(a, 64, 23);
            f(raster, 56, 1f);
            var multisample = struct(a, 48, 24);
            i(multisample, 20, 1);
            var dynamic = struct(a, 32, 27);
            i(dynamic, 20, 2);
            ptr(dynamic, 24, a.allocateFrom(JAVA_INT, 0, 1));

            var info = struct(a, 144, 28);
            i(info, 20, 2);
            ptr(info, 24, stages);
            ptr(info, 32, vertexInput(a, vertex));
            ptr(info, 40, assembly);
            ptr(info, 56, viewport);
            ptr(info, 64, raster);
            ptr(info, 72, multisample);
            ptr(info, 88, blend(a, key.blend()));
            ptr(info, 96, dynamic);
            put(info, 104, layout);
            put(info, 112, pass(key.format(), GPULoadAction.LOAD));
            i(info, 136, -1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_GRAPHICS_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        }
    }

    /// Uses each reflected name verbatim as the SPIR-V entry point.
    private void stage(Arena a, MemorySegment stage, ShaderEntryReflection entry, int mask) {
        i(stage, 0, 18);
        i(stage, 20, mask);
        put(stage, 24, modules.get(entry.name()));
        ptr(stage, 32, a.allocateFrom(entry.name()));
    }

    /// Binds four reflected float4 lanes at their instance byte offsets.
    private static MemorySegment vertexInput(Arena a, ShaderEntryReflection vertex) {
        var data = a.allocate(16L * vertex.vertexInputs().size(), 4);
        int offset = 0;
        for (var attribute : vertex.vertexInputs()) {
            if (attribute.type() != ShaderType.VEC4 || !attribute.perInstance()) {
                throw new IllegalStateException("Expected per-instance float4 input");
            }
            i(data, offset, attribute.location());
            i(data, offset + 8, 109); // VK_FORMAT_R32G32B32A32_SFLOAT
            i(data, offset + 12, attribute.offsetBytes());
            offset += 16;
        }
        var info = struct(a, 48, 19);
        i(info, 20, 1);
        ptr(info, 24, a.allocateFrom(JAVA_INT, 0, 64, 1));
        i(info, 32, vertex.vertexInputs().size());
        ptr(info, 40, data);
        return info;
    }

    /// Premultiplied Porter-Duff factors. Shader-computed backdrop blends replace the destination.
    private static MemorySegment blend(Arena a, GPUBlendState mode) {
        int zero = 0, one = 1, invColor = 3, sa = 6, invSa = 7, da = 8, invDa = 9;
        int src = one, dst = invSa;
        switch (mode) {
            case SRC, MULTIPLY, OVERLAY, DARKEN, LIGHTEN -> dst = zero;
            case CLEAR -> { src = zero; dst = zero; }
            case DST_OVER -> { src = invDa; dst = one; }
            case SRC_IN -> { src = da; dst = zero; }
            case DST_IN -> { src = zero; dst = sa; }
            case SRC_OUT -> { src = invDa; dst = zero; }
            case DST_OUT -> src = zero;
            case SRC_ATOP -> src = da;
            case PLUS -> dst = one;
            case SCREEN -> dst = invColor;
            case DUAL_SOURCE_LCD -> dst = 16;
            case SRC_OVER_PREMULTIPLIED -> { }
        }
        var attachment = a.allocateFrom(JAVA_INT, 1, src, dst, 0, src, dst == invColor ? invSa : dst == 16 ? 18 : dst, 0, 15);
        var info = struct(a, 56, 26);
        i(info, 28, 1);
        ptr(info, 32, attachment);
        return info;
    }

    /// Releases a valid device object.
    private void release(VKCall call, long handle) {
        if (handle != 0) d.vk.call(call, d.handle, handle, 0L);
    }

    /// Lazily initializes 3D shader modules, descriptor set layout, and pipeline layout.
    void ensureMesh3D() {
        if (meshLayout != 0) return;
        meshShaders = Oruto3DShaders.compileBundle();
        try (var a = Arena.ofConfined()) {
            for (var entry : meshShaders.entries().values()) {
                byte[] code = meshShaders.payload(entry.name(), ShaderTarget.SPIRV_1_3);
                var info = struct(a, 40, 16);
                put(info, 24, code.length);
                ptr(info, 32, a.allocate(code.length, 4).copyFrom(MemorySegment.ofArray(code)));
                meshModules.put(entry.name(), create(a, CREATE_SHADER_MODULE, info));
            }
            var data = a.allocate(24L * 3, 8);
            // binding 0: dynamic uniform buffer (VS | FS = 17)
            i(data, 0, 0); i(data, 4, 8); i(data, 8, 1); i(data, 12, 17);
            // binding 1: sampled image (FS = 16)
            i(data, 24, 1); i(data, 28, 2); i(data, 32, 1); i(data, 36, 16);
            // binding 2: sampler (FS = 16)
            i(data, 48, 2); i(data, 52, 0); i(data, 56, 1); i(data, 60, 16);
            var setInfo = struct(a, 32, 32);
            i(setInfo, 20, 3);
            ptr(setInfo, 24, data);
            meshDescriptorLayout = create(a, CREATE_DESCRIPTOR_SET_LAYOUT, setInfo);

            var layoutInfo = struct(a, 48, 30);
            i(layoutInfo, 20, 1);
            ptr(layoutInfo, 24, a.allocateFrom(JAVA_LONG, meshDescriptorLayout));
            meshLayout = create(a, CREATE_PIPELINE_LAYOUT, layoutInfo);
        }
    }

    /// Returns a 2-attachment color + D32_SFLOAT render pass.
    long pass3D(int colorFormat, GPULoadAction colorLoad, boolean clearDepth) {
        ensureMesh3D();
        return meshPasses.computeIfAbsent(new Pass3D(colorFormat, colorLoad, clearDepth), this::createPass3D);
    }

    /// Creates a color + depth render pass preserving both attachments.
    private long createPass3D(Pass3D pass) {
        try (var a = Arena.ofConfined()) {
            int cLoad = switch (pass.colorLoad()) {
                case LOAD -> 0;
                case CLEAR -> 1;
                case DONT_CARE -> 2;
            };
            int dLoad = pass.clearDepth() ? 1 : 0;
            var attachments = a.allocateFrom(JAVA_INT,
                    0, pass.colorFormat(), 1, cLoad, 0, 2, 1, 2, 2,
                    0, 126, 1, dLoad, 0, 2, 1, 3, 3);
            var subpass = a.allocate(72, 8);
            i(subpass, 24, 1);
            ptr(subpass, 32, a.allocateFrom(JAVA_INT, 0, 2));
            ptr(subpass, 48, a.allocateFrom(JAVA_INT, 1, 3));
            var info = struct(a, 64, 38);
            i(info, 20, 2);
            ptr(info, 24, attachments);
            i(info, 32, 1);
            ptr(info, 40, subpass);
            return create(a, CREATE_RENDER_PASS, info);
        }
    }

    /// Returns a cached 3D graphics pipeline.
    long pipeline3D(GPU3DPipelineKind kind, GPUBlendState blend, GPUDepthState depth,
                    GPUCullMode cull, GPUTopology topology, int colorFormat) {
        ensureMesh3D();
        return meshPipelines.computeIfAbsent(
                new Pipeline3D(kind, blend, depth, cull, topology, colorFormat), this::createPipeline3D);
    }

    /// Builds a 3D graphics pipeline with 64-byte per-vertex layout, CCW front faces, and hardware depth state.
    private long createPipeline3D(Pipeline3D key) {
        try (var a = Arena.ofConfined()) {
            String vsName = key.kind() == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.VS_LIT : Oruto3DShaders.VS_UNLIT;
            String fsName = key.kind() == GPU3DPipelineKind.MESH_LIT ? Oruto3DShaders.FS_LIT : Oruto3DShaders.FS_UNLIT;
            var stages = a.allocate(96, 8);
            i(stages, 0, 18); i(stages, 20, 1); put(stages, 24, meshModules.get(vsName)); ptr(stages, 32, a.allocateFrom(vsName));
            var fs = stages.asSlice(48);
            i(fs, 0, 18); i(fs, 20, 16); put(fs, 24, meshModules.get(fsName)); ptr(fs, 32, a.allocateFrom(fsName));

            var attrs = a.allocate(16L * 4, 4);
            for (int idx = 0; idx < 4; idx++) {
                i(attrs, idx * 16, idx);
                i(attrs, idx * 16 + 4, 0);
                i(attrs, idx * 16 + 8, 109); // VK_FORMAT_R32G32B32A32_SFLOAT
                i(attrs, idx * 16 + 12, idx * 16);
            }
            var vInput = struct(a, 48, 19);
            i(vInput, 20, 1);
            ptr(vInput, 24, a.allocateFrom(JAVA_INT, 0, GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 0));
            i(vInput, 32, 4);
            ptr(vInput, 40, attrs);

            var assembly = struct(a, 32, 20);
            i(assembly, 20, key.topology() == GPUTopology.LINES ? 1 : 3);
            var viewport = struct(a, 48, 22);
            i(viewport, 20, 1);
            i(viewport, 32, 1);
            var raster = struct(a, 64, 23);
            i(raster, 32, switch (key.cull()) {
                case NONE -> 0;
                case FRONT -> 1;
                case BACK -> 2;
            });
            i(raster, 36, 0); // VK_FRONT_FACE_COUNTER_CLOCKWISE
            f(raster, 56, 1f);
            var multisample = struct(a, 48, 24);
            i(multisample, 20, 1);
            var depth = struct(a, 72, 25);
            i(depth, 20, key.depth().testEnabled() ? 1 : 0);
            i(depth, 24, key.depth().writeEnabled() ? 1 : 0);
            i(depth, 28, switch (key.depth().compareOp()) {
                case LESS -> 1;
                case LESS_EQUAL -> 3;
                case GREATER -> 4;
                case GREATER_EQUAL -> 6;
                case ALWAYS -> 7;
            });
            var dynamic = struct(a, 32, 27);
            i(dynamic, 20, 2);
            ptr(dynamic, 24, a.allocateFrom(JAVA_INT, 0, 1));

            var info = struct(a, 144, 28);
            i(info, 20, 2);
            ptr(info, 24, stages);
            ptr(info, 32, vInput);
            ptr(info, 40, assembly);
            ptr(info, 56, viewport);
            ptr(info, 64, raster);
            ptr(info, 72, multisample);
            ptr(info, 80, depth);
            ptr(info, 88, blend(a, key.blend()));
            ptr(info, 96, dynamic);
            put(info, 104, meshLayout);
            put(info, 112, pass3D(key.colorFormat(), GPULoadAction.LOAD, false));
            i(info, 136, -1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_GRAPHICS_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        }
    }

    /// Maps portable depth/sampler compare op to {@code VkCompareOp}.
    static int vkCompareOp(GPUCompareOp op) {
        return switch (op) {
            case LESS -> 1;
            case LESS_EQUAL -> 3;
            case GREATER -> 4;
            case GREATER_EQUAL -> 6;
            case ALWAYS -> 7;
        };
    }

    /// Maps portable vertex attribute format to {@code VkFormat}.
    static int vkVertexFormat(GPUVertexFormat format) {
        return switch (format) {
            case FLOAT32 -> 100;     // VK_FORMAT_R32_SFLOAT
            case FLOAT32X2 -> 103;   // VK_FORMAT_R32G32_SFLOAT
            case FLOAT32X3 -> 106;   // VK_FORMAT_R32G32B32_SFLOAT
            case FLOAT32X4 -> 109;   // VK_FORMAT_R32G32B32A32_SFLOAT
            case UINT32 -> 98;       // VK_FORMAT_R32_UINT
            case UNORM8X4 -> 37;     // VK_FORMAT_R8G8B8A8_UNORM
            case SINT32X4 -> 108;    // VK_FORMAT_R32G32B32A32_SINT
        };
    }

    /// Maps a render-target or depth format to the matching {@code VkFormat} used by {@link VulkanTexture}.
    static int vkRenderTargetFormat(GPUTextureFormat format) {
        return switch (format) {
            case RGBA8_UNORM -> 43;   // VK_FORMAT_R8G8B8A8_SRGB
            case BGRA8_UNORM -> 50;   // VK_FORMAT_B8G8R8A8_SRGB
            case R8_UNORM -> 9;       // VK_FORMAT_R8_UNORM
            case RGBA16_FLOAT -> 97;  // VK_FORMAT_R16G16B16A16_SFLOAT
            case RGB10A2_UNORM -> 64; // VK_FORMAT_A2B10G10R10_UNORM_PACK32
            case DEPTH32_FLOAT -> 126; // VK_FORMAT_D32_SFLOAT
        };
    }

    /// Maps portable load action to {@code VkAttachmentLoadOp}.
    static int vkLoadOp(GPULoadAction action) {
        return switch (action) {
            case LOAD -> 0;
            case CLEAR -> 1;
            case DONT_CARE -> 2;
        };
    }

    /// Maps portable store op to {@code VkAttachmentStoreOp}.
    static int vkStoreOp(GPUStoreOp op) {
        return switch (op) {
            case STORE -> 0;
            case DISCARD -> 1;
        };
    }

    /// Returns a cached programmable {@code VkRenderPass} matching the given attachment formats and ops.
    long programmablePass(
            @Unmodifiable List<Integer> colorFormats,
            int depthFormat,
            @Unmodifiable List<Integer> colorLoadOps,
            @Unmodifiable List<Integer> colorStoreOps,
            int depthLoadOp,
            int depthStoreOp
    ) {
        var key = new ProgrammablePassKey(colorFormats, depthFormat, colorLoadOps, colorStoreOps,
                depthLoadOp, depthStoreOp);
        return programmablePasses.computeIfAbsent(key, this::createProgrammablePass);
    }

    /// Returns a compatible template {@code VkRenderPass} for compiling programmable pipelines.
    private long programmablePassTemplate(
            @Unmodifiable List<GPUTextureFormat> colorFormats,
            @Nullable GPUTextureFormat depthFormat
    ) {
        var vkColors = colorFormats.stream().map(VulkanPipelines::vkRenderTargetFormat).toList();
        var loads = java.util.Collections.nCopies(colorFormats.size(), 0);
        var stores = java.util.Collections.nCopies(colorFormats.size(), 0);
        int vkDepth = depthFormat == null ? -1 : vkRenderTargetFormat(depthFormat);
        return programmablePass(vkColors, vkDepth, loads, stores, 0, 0);
    }

    /// Creates a programmable render pass supporting color-only, color+depth, MRT, and depth-only subpasses.
    private long createProgrammablePass(ProgrammablePassKey key) {
        int colorCount = key.colorFormats().size();
        boolean hasDepth = key.depthFormat() >= 0;
        int totalAttachments = colorCount + (hasDepth ? 1 : 0);
        try (var a = Arena.ofConfined()) {
            var attachments = a.allocate(36L * totalAttachments, 4);
            for (int idx = 0; idx < colorCount; idx++) {
                int base = idx * 36;
                i(attachments, base + 4, key.colorFormats().get(idx));
                i(attachments, base + 8, 1); // VK_SAMPLE_COUNT_1_BIT
                i(attachments, base + 12, key.colorLoadOps().get(idx));
                i(attachments, base + 16, key.colorStoreOps().get(idx));
                i(attachments, base + 20, 2); // stencilLoadOp = DONT_CARE
                i(attachments, base + 24, 1); // stencilStoreOp = DONT_CARE
                i(attachments, base + 28, 2); // COLOR_ATTACHMENT_OPTIMAL
                i(attachments, base + 32, 2); // COLOR_ATTACHMENT_OPTIMAL
            }
            if (hasDepth) {
                int base = colorCount * 36;
                i(attachments, base + 4, key.depthFormat());
                i(attachments, base + 8, 1); // VK_SAMPLE_COUNT_1_BIT
                i(attachments, base + 12, key.depthLoadOp());
                i(attachments, base + 16, key.depthStoreOp());
                i(attachments, base + 20, 2); // stencilLoadOp = DONT_CARE
                i(attachments, base + 24, 1); // stencilStoreOp = DONT_CARE
                i(attachments, base + 28, 3); // DEPTH_STENCIL_ATTACHMENT_OPTIMAL
                i(attachments, base + 32, 3); // DEPTH_STENCIL_ATTACHMENT_OPTIMAL
            }

            var subpass = a.allocate(72, 8);
            i(subpass, 24, colorCount);
            if (colorCount > 0) {
                var colorRefs = a.allocate(8L * colorCount, 4);
                for (int idx = 0; idx < colorCount; idx++) {
                    i(colorRefs, idx * 8, idx);
                    i(colorRefs, idx * 8 + 4, 2); // COLOR_ATTACHMENT_OPTIMAL
                }
                ptr(subpass, 32, colorRefs);
            }
            if (hasDepth) {
                ptr(subpass, 48, a.allocateFrom(JAVA_INT, colorCount, 3)); // DEPTH_STENCIL_ATTACHMENT_OPTIMAL
            }

            var info = struct(a, 64, 38); // VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO
            i(info, 20, totalAttachments);
            ptr(info, 24, attachments);
            i(info, 32, 1);
            ptr(info, 40, subpass);
            return create(a, CREATE_RENDER_PASS, info);
        }
    }

    /// Returns a cached programmable {@code VkPipeline} keyed by {@link GPURenderPipelineDescriptor#stateCacheKey()}.
    long programmablePipeline(GPURenderPipelineDescriptor descriptor, long pipelineLayout) {
        String key = descriptor.stateCacheKey();
        @Nullable Long existing = programmablePipelines.get(key);
        if (existing != null) {
            return existing;
        }
        long created = createProgrammablePipeline(descriptor, pipelineLayout);
        programmablePipelines.put(key, created);
        return created;
    }

    /// Compiles a SPIR-V 1.3 programmable graphics pipeline, supporting MRT, vertex/instance rates, and depth-only passes.
    private long createProgrammablePipeline(GPURenderPipelineDescriptor descriptor, long pipelineLayout) {
        byte @Nullable [] vsBytes = descriptor.vertexShader().payload(GPUShaderFormat.SPIRV_1_3);
        if (vsBytes == null) {
            throw new IllegalArgumentException(
                    "Vertex shader '" + descriptor.vertexShader().label() + "' is missing SPIRV_1_3 payload");
        }
        if ((vsBytes.length & 3) != 0) {
            throw new IllegalArgumentException(
                    "Vertex shader '" + descriptor.vertexShader().label() + "' SPIRV_1_3 payload length must be a multiple of 4");
        }
        @Nullable GPUShaderProgram fragmentProgram = descriptor.fragmentShader();
        byte @Nullable [] fsBytes = null;
        if (fragmentProgram != null) {
            fsBytes = fragmentProgram.payload(GPUShaderFormat.SPIRV_1_3);
            if (fsBytes == null) {
                throw new IllegalArgumentException(
                        "Fragment shader '" + fragmentProgram.label() + "' is missing SPIRV_1_3 payload");
            }
            if ((fsBytes.length & 3) != 0) {
                throw new IllegalArgumentException(
                        "Fragment shader '" + fragmentProgram.label() + "' SPIRV_1_3 payload length must be a multiple of 4");
            }
        }

        long vsModule = 0L;
        long fsModule = 0L;
        try (var a = Arena.ofConfined()) {
            vsModule = createShaderModule(a, vsBytes);
            if (fsBytes != null) {
                fsModule = createShaderModule(a, fsBytes);
            }
            int stageCount = fsModule != 0L ? 2 : 1;
            var stages = a.allocate(48L * stageCount, 8);
            i(stages, 0, 18); // VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO
            i(stages, 20, 1); // VK_SHADER_STAGE_VERTEX_BIT
            put(stages, 24, vsModule);
            ptr(stages, 32, a.allocateFrom(descriptor.vertexShader().entryPoint()));
            if (fsModule != 0L && fragmentProgram != null) {
                var fsStage = stages.asSlice(48, 48);
                i(fsStage, 0, 18);
                i(fsStage, 20, 16); // VK_SHADER_STAGE_FRAGMENT_BIT
                put(fsStage, 24, fsModule);
                ptr(fsStage, 32, a.allocateFrom(fragmentProgram.entryPoint()));
            }

            var vInput = programmableVertexInput(a, descriptor.vertexLayouts());
            var assembly = struct(a, 32, 20);
            i(assembly, 20, descriptor.topology() == GPUTopology.LINES ? 1 : 3);
            var viewport = struct(a, 48, 22);
            i(viewport, 20, 1);
            i(viewport, 32, 1);
            var raster = struct(a, 64, 23);
            i(raster, 32, switch (descriptor.cullMode()) {
                case NONE -> 0;
                case FRONT -> 1;
                case BACK -> 2;
            });
            i(raster, 36, 0); // VK_FRONT_FACE_COUNTER_CLOCKWISE
            f(raster, 56, 1.0f);
            var multisample = struct(a, 48, 24);
            i(multisample, 20, 1);
            var dynamic = struct(a, 32, 27);
            i(dynamic, 20, 2);
            ptr(dynamic, 24, a.allocateFrom(JAVA_INT, 0, 1)); // VIEWPORT, SCISSOR

            MemorySegment depthPtr = MemorySegment.NULL;
            if (descriptor.depthFormat() != null) {
                var depth = struct(a, 72, 25);
                i(depth, 20, descriptor.depthState().testEnabled() ? 1 : 0);
                i(depth, 24, descriptor.depthState().writeEnabled() ? 1 : 0);
                i(depth, 28, vkCompareOp(descriptor.depthState().compareOp()));
                depthPtr = depth;
            }

            MemorySegment blendPtr = MemorySegment.NULL;
            int colorCount = descriptor.colorFormats().size();
            if (colorCount > 0) {
                blendPtr = blendMulti(a, descriptor.blendState(), colorCount);
            }

            var info = struct(a, 144, 28); // VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO
            i(info, 20, stageCount);
            ptr(info, 24, stages);
            ptr(info, 32, vInput);
            ptr(info, 40, assembly);
            ptr(info, 56, viewport);
            ptr(info, 64, raster);
            ptr(info, 72, multisample);
            ptr(info, 80, depthPtr);
            ptr(info, 88, blendPtr);
            ptr(info, 96, dynamic);
            put(info, 104, pipelineLayout);
            put(info, 112, programmablePassTemplate(descriptor.colorFormats(), descriptor.depthFormat()));
            i(info, 136, -1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_GRAPHICS_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        } finally {
            release(DESTROY_SHADER_MODULE, vsModule);
            release(DESTROY_SHADER_MODULE, fsModule);
        }
    }

    /// Returns a cached compute {@code VkPipeline} keyed by {@link GPUComputePipelineDescriptor#stateCacheKey()}.
    long computePipeline(GPUComputePipelineDescriptor descriptor, long pipelineLayout) {
        String key = descriptor.stateCacheKey();
        @Nullable Long existing = computePipelines.get(key);
        if (existing != null) {
            return existing;
        }
        long created = createComputePipeline(descriptor, pipelineLayout);
        computePipelines.put(key, created);
        return created;
    }

    /// Compiles a SPIR-V 1.3 compute pipeline using the device's {@code VkPipelineCache}.
    private long createComputePipeline(GPUComputePipelineDescriptor descriptor, long pipelineLayout) {
        byte @Nullable [] csBytes = descriptor.computeShader().payload(GPUShaderFormat.SPIRV_1_3);
        if (csBytes == null) {
            throw new IllegalArgumentException(
                    "Compute shader '" + descriptor.computeShader().label() + "' is missing SPIRV_1_3 payload");
        }
        if ((csBytes.length & 3) != 0) {
            throw new IllegalArgumentException(
                    "Compute shader '" + descriptor.computeShader().label()
                            + "' SPIRV_1_3 payload length must be a multiple of 4");
        }
        long csModule = 0L;
        try (var a = Arena.ofConfined()) {
            csModule = createShaderModule(a, csBytes);
            var info = struct(a, 96, 29); // VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO
            // Embedded VkPipelineShaderStageCreateInfo starts at offset 24.
            i(info, 24, 18); // VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO
            i(info, 44, 0x20); // VK_SHADER_STAGE_COMPUTE_BIT
            put(info, 48, csModule);
            ptr(info, 56, a.allocateFrom(descriptor.computeShader().entryPoint()));
            put(info, 72, pipelineLayout);
            i(info, 88, -1); // basePipelineIndex
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_COMPUTE_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        } finally {
            release(DESTROY_SHADER_MODULE, csModule);
        }
    }

    /// Creates a temporary {@code VkShaderModule} from SPIR-V bytecode.
    private long createShaderModule(Arena a, byte[] spirv) {
        var info = struct(a, 40, 16); // VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO
        put(info, 24, spirv.length);
        ptr(info, 32, a.allocate(spirv.length, 4).copyFrom(MemorySegment.ofArray(spirv)));
        return create(a, CREATE_SHADER_MODULE, info);
    }

    /// Encodes vertex binding and attribute descriptions supporting both per-vertex and per-instance step modes.
    private static MemorySegment programmableVertexInput(
            Arena a,
            @Unmodifiable List<GPUVertexBufferLayout> layouts
    ) {
        int attrCount = 0;
        for (var layout : layouts) {
            attrCount += layout.attributes().size();
        }
        var info = struct(a, 48, 19); // VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO
        if (layouts.isEmpty()) {
            return info;
        }
        var bindings = a.allocate(12L * layouts.size(), 4);
        MemorySegment attrs = attrCount == 0 ? MemorySegment.NULL : a.allocate(16L * attrCount, 4);
        int attrOffset = 0;
        for (int slot = 0; slot < layouts.size(); slot++) {
            var layout = layouts.get(slot);
            int bindOffset = slot * 12;
            i(bindings, bindOffset, slot);
            i(bindings, bindOffset + 4, layout.strideBytes());
            i(bindings, bindOffset + 8, layout.stepMode() == GPUVertexStepMode.INSTANCE ? 1 : 0);
            for (var attr : layout.attributes()) {
                i(attrs, attrOffset, attr.location());
                i(attrs, attrOffset + 4, slot);
                i(attrs, attrOffset + 8, vkVertexFormat(attr.format()));
                i(attrs, attrOffset + 12, attr.offsetBytes());
                attrOffset += 16;
            }
        }
        i(info, 20, layouts.size());
        ptr(info, 24, bindings);
        i(info, 32, attrCount);
        ptr(info, 40, attrs);
        return info;
    }

    /// Replicates a premultiplied blend state across {@code attachmentCount} color attachments.
    private static MemorySegment blendMulti(Arena a, GPUBlendState mode, int attachmentCount) {
        int zero = 0, one = 1, invColor = 3, sa = 6, invSa = 7, da = 8, invDa = 9;
        int src = one, dst = invSa;
        switch (mode) {
            case SRC, MULTIPLY, OVERLAY, DARKEN, LIGHTEN -> dst = zero;
            case CLEAR -> { src = zero; dst = zero; }
            case DST_OVER -> { src = invDa; dst = one; }
            case SRC_IN -> { src = da; dst = zero; }
            case DST_IN -> { src = zero; dst = sa; }
            case SRC_OUT -> { src = invDa; dst = zero; }
            case DST_OUT -> src = zero;
            case SRC_ATOP -> src = da;
            case PLUS -> dst = one;
            case SCREEN -> dst = invColor;
            case DUAL_SOURCE_LCD -> dst = 16;
            case SRC_OVER_PREMULTIPLIED -> { }
        }
        int dstAlpha = dst == invColor ? invSa : dst == 16 ? 18 : dst;
        var attachments = a.allocate(32L * attachmentCount, 4);
        for (int idx = 0; idx < attachmentCount; idx++) {
            int base = idx * 32;
            i(attachments, base, 1); // blendEnable
            i(attachments, base + 4, src);
            i(attachments, base + 8, dst);
            i(attachments, base + 12, 0); // VK_BLEND_OP_ADD
            i(attachments, base + 16, src);
            i(attachments, base + 20, dstAlpha);
            i(attachments, base + 24, 0); // VK_BLEND_OP_ADD
            i(attachments, base + 28, 15); // RGBA write mask
        }
        var info = struct(a, 56, 26); // VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO
        i(info, 28, attachmentCount);
        ptr(info, 32, attachments);
        return info;
    }

    /// Also handles partial initialization failures.
    private void destroy() {
        for (long p : computePipelines.values()) release(DESTROY_PIPELINE, p);
        computePipelines.clear();
        for (long p : programmablePipelines.values()) release(DESTROY_PIPELINE, p);
        for (long p : programmablePasses.values()) release(DESTROY_RENDER_PASS, p);
        programmablePipelines.clear();
        programmablePasses.clear();
        for (long p : meshPipelines.values()) release(DESTROY_PIPELINE, p);
        for (long p : meshPasses.values()) release(DESTROY_RENDER_PASS, p);
        for (long m : meshModules.values()) release(DESTROY_SHADER_MODULE, m);
        release(DESTROY_PIPELINE_LAYOUT, meshLayout);
        release(DESTROY_DESCRIPTOR_SET_LAYOUT, meshDescriptorLayout);
        meshLayout = meshDescriptorLayout = 0;
        for (long p : pipelines.values()) release(DESTROY_PIPELINE, p);
        for (long p : passes.values()) release(DESTROY_RENDER_PASS, p);
        for (long p : modules.values()) release(DESTROY_SHADER_MODULE, p);
        release(DESTROY_SAMPLER, nearest);
        release(DESTROY_SAMPLER, linear);
        release(DESTROY_PIPELINE_LAYOUT, layout);
        release(DESTROY_DESCRIPTOR_SET_LAYOUT, descriptorLayout);
        release(DESTROY_PIPELINE_CACHE, cache);
        cache = 0;
    }

    /// Persists driver data before destroying every object after queue retirement.
    @Override
    public void close() {
        if (cache == 0) return;
        try {
            saveCache();
        } finally {
            destroy();
        }
    }
}
