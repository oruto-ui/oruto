package cloud.oruto.gpu.vulkan.internal;

import cloud.oruto.shader.bundle.ShaderBundle;
import cloud.oruto.shader.bundle.ShaderEntryReflection;
import cloud.oruto.shader.bundle.ShaderTarget;
import cloud.oruto.shader.ir.ShaderType;
import cloud.oruto.shader.ui.OrutoUiShaders;
import cloud.oruto.spi.gpu.GpuBlendState;
import cloud.oruto.spi.gpu.GpuFilterMode;
import cloud.oruto.spi.gpu.GpuLoadAction;
import cloud.oruto.spi.gpu.GpuPipelineKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static cloud.oruto.gpu.vulkan.internal.VkCall.*;
import static cloud.oruto.gpu.vulkan.internal.VkUtil.*;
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
            if (result == 0) file.save(bytes.asSlice(0, size.get(JAVA_LONG, 0)));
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

    /// Also handles partial initialization failures.
    private void destroy() {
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
