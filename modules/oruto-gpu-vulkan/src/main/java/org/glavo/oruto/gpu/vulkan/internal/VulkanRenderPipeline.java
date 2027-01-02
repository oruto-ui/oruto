package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Device-owned programmable {@code VkPipeline} and {@code VkPipelineLayout}.
@NotNullByDefault
final class VulkanRenderPipeline implements GPURenderPipeline {
    /// Owning logical device.
    final VulkanDevice device;
    /// Descriptor used to create this pipeline.
    private final GPURenderPipelineDescriptor descriptor;
    /// Pipeline layout owned by this handle and destroyed safely on retirement.
    final long layout;
    /// Cached {@code VkPipeline} handle owned by {@link VulkanPipelines}.
    final long handle;
    /// Prevents use after close.
    boolean closed;

    /// Builds the pipeline layout from {@code descriptor.bindGroupLayouts()} and compiles/fetches the pipeline.
    VulkanRenderPipeline(VulkanDevice device, GPURenderPipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        if (descriptor.bindGroupLayouts().size() > device.capabilities().maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Pipeline bind group count " + descriptor.bindGroupLayouts().size()
                            + " exceeds maxBindGroups " + device.capabilities().maxBindGroups());
        }
        if (descriptor.colorFormats().size() > device.capabilities().maxColorAttachments()) {
            throw new IllegalArgumentException(
                    "Pipeline color format count " + descriptor.colorFormats().size()
                            + " exceeds maxColorAttachments " + device.capabilities().maxColorAttachments());
        }
        var setLayouts = descriptor.bindGroupLayouts();
        long[] nativeSetLayouts = new long[setLayouts.size()];
        for (int i = 0; i < setLayouts.size(); i++) {
            nativeSetLayouts[i] = device.bindGroupLayout(setLayouts.get(i)).handle;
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
            handle = device.pipelines.programmablePipeline(descriptor, layout);
        } catch (RuntimeException | Error failure) {
            device.vk.call(DESTROY_PIPELINE_LAYOUT, device.handle, layout, 0L);
            throw failure;
        }
        device.live.add(this);
    }

    /// Descriptor used to create this pipeline.
    @Override public GPURenderPipelineDescriptor descriptor() { return descriptor; }

    /// Defers destruction of the owned {@code VkPipelineLayout}; the cached {@code VkPipeline} is retired with the device.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.releaseResource(this);
        device.dispose(() -> device.vk.call(DESTROY_PIPELINE_LAYOUT, device.handle, layout, 0L));
    }
}
