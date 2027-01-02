package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.CREATE_PIPELINE_LAYOUT;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.DESTROY_PIPELINE_LAYOUT;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.i;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.ptr;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.struct;

/// Device-owned programmable compute {@code VkPipeline} and {@code VkPipelineLayout}.
@NotNullByDefault
final class VulkanComputePipeline implements GPUComputePipeline {
    /// Owning logical device.
    final VulkanDevice device;
    /// Descriptor used to create this compute pipeline.
    private final GPUComputePipelineDescriptor descriptor;
    /// Pipeline layout owned by this handle and destroyed safely on retirement.
    final long layout;
    /// Cached {@code VkPipeline} handle owned by {@link VulkanPipelines}.
    final long handle;
    /// Prevents use after close.
    boolean closed;

    /// Builds the pipeline layout from {@code descriptor.bindGroupLayouts()} and compiles or fetches the pipeline.
    VulkanComputePipeline(VulkanDevice device, GPUComputePipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        var setLayouts = descriptor.bindGroupLayouts();
        long[] nativeSetLayouts = new long[setLayouts.size()];
        for (int idx = 0; idx < setLayouts.size(); idx++) {
            nativeSetLayouts[idx] = device.bindGroupLayout(setLayouts.get(idx)).handle;
        }
        try (var a = Arena.ofConfined()) {
            var layoutInfo = struct(a, 48, 30); // VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO
            i(layoutInfo, 20, nativeSetLayouts.length);
            ptr(layoutInfo, 24, nativeSetLayouts.length == 0
                    ? MemorySegment.NULL
                    : a.allocateFrom(JAVA_LONG, nativeSetLayouts));
            var out = a.allocate(JAVA_LONG);
            device.check(device.vk.call(CREATE_PIPELINE_LAYOUT, device.handle, layoutInfo, 0L, out));
            layout = out.get(JAVA_LONG, 0);
        }
        try {
            handle = device.pipelines.computePipeline(descriptor, layout);
        } catch (RuntimeException | Error failure) {
            device.vk.call(DESTROY_PIPELINE_LAYOUT, device.handle, layout, 0L);
            throw failure;
        }
        device.live.add(this);
    }

    /// Descriptor used to create this compute pipeline.
    @Override public GPUComputePipelineDescriptor descriptor() { return descriptor; }

    /// Defers destruction of the owned {@code VkPipelineLayout}; the cached {@code VkPipeline} is retired with the device.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.releaseResource(this);
        device.dispose(() -> device.vk.call(DESTROY_PIPELINE_LAYOUT, device.handle, layout, 0L));
    }
}
