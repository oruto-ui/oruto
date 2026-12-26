package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderEntryReflection;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// Device-local UI pipelines sharing one reflected descriptor layout and driver cache.
@NotNullByDefault
final class VulkanPipelines implements AutoCloseable {
    /// Compatible passes differ only in attachment initialization.
    @NotNullByDefault
    private record Pass(int format, GpuLoadAction load) {}

    /// Viewport and scissor are dynamic and never enter the pipeline key.
    @NotNullByDefault
    private record Pipeline(GpuPipelineKind kind, GpuBlendState blend, int format) {}

    /// 3D render pass key covering color format and load ops.
    @NotNullByDefault
    private record Pass3d(int colorFormat, GpuLoadAction colorLoad, boolean clearDepth) {}

    /// 3D pipeline cache key.
    @NotNullByDefault
    private record Pipeline3d(Gpu3dPipelineKind kind, GpuBlendState blend, GpuDepthState depth,
                              GpuCullMode cull, GpuTopology topology, int colorFormat) {}

    /// Device owning all cached handles.
    private final VulkanDevice d;
    /// Named SPIR-V stages and host-side interface metadata.
    private final ShaderBundle shaders = OrutoUiShaders.compileBundle();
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
    private final Map<Pass3d, Long> meshPasses = new HashMap<>();
    private final Map<Pipeline3d, Long> meshPipelines = new HashMap<>();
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
    private long create(Arena a, VkCall call, MemorySegment info) {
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
                case SAMPLED_IMAGE -> 2;
                case SAMPLER -> 0;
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
    long sampler(GpuFilterMode filter) {
        return filter == GpuFilterMode.LINEAR ? linear : nearest;
    }

    /// Gets the one-color render pass with explicit layout transitions outside the pass.
    long pass(int format, GpuLoadAction action) {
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
    long pipeline(GpuPipelineKind kind, GpuBlendState blend, int format) {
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
            put(info, 112, pass(key.format(), GpuLoadAction.LOAD));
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
    private static MemorySegment blend(Arena a, GpuBlendState mode) {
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
    private void release(VkCall call, long handle) {
        if (handle != 0) d.vk.call(call, d.handle, handle, 0L);
    }

    /// Lazily initializes 3D shader modules, descriptor set layout, and pipeline layout.
    void ensureMesh3d() {
        if (meshLayout != 0) return;
        meshShaders = Oruto3dShaders.compileBundle();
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
    long pass3d(int colorFormat, GpuLoadAction colorLoad, boolean clearDepth) {
        ensureMesh3d();
        return meshPasses.computeIfAbsent(new Pass3d(colorFormat, colorLoad, clearDepth), this::createPass3d);
    }

    /// Creates a color + depth render pass preserving both attachments.
    private long createPass3d(Pass3d pass) {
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
    long pipeline3d(Gpu3dPipelineKind kind, GpuBlendState blend, GpuDepthState depth,
                    GpuCullMode cull, GpuTopology topology, int colorFormat) {
        ensureMesh3d();
        return meshPipelines.computeIfAbsent(
                new Pipeline3d(kind, blend, depth, cull, topology, colorFormat), this::createPipeline3d);
    }

    /// Builds a 3D graphics pipeline with 64-byte per-vertex layout, CCW front faces, and hardware depth state.
    private long createPipeline3d(Pipeline3d key) {
        try (var a = Arena.ofConfined()) {
            String vsName = key.kind() == Gpu3dPipelineKind.MESH_LIT ? Oruto3dShaders.VS_LIT : Oruto3dShaders.VS_UNLIT;
            String fsName = key.kind() == Gpu3dPipelineKind.MESH_LIT ? Oruto3dShaders.FS_LIT : Oruto3dShaders.FS_UNLIT;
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
            ptr(vInput, 24, a.allocateFrom(JAVA_INT, 0, Gpu3dPipelineKind.VERTEX_STRIDE_BYTES, 0));
            i(vInput, 32, 4);
            ptr(vInput, 40, attrs);

            var assembly = struct(a, 32, 20);
            i(assembly, 20, key.topology() == GpuTopology.LINES ? 1 : 3);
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
            put(info, 112, pass3d(key.colorFormat(), GpuLoadAction.LOAD, false));
            i(info, 136, -1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_GRAPHICS_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        }
    }

    /// Also handles partial initialization failures.
    private void destroy() {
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
