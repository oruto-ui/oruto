package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Device-owned {@code VkDescriptorSetLayout} mirroring a {@link GPUBindGroupLayoutDescriptor}.
@NotNullByDefault
final class VulkanBindGroupLayout implements GPUBindGroupLayout {
    /// Owning logical device.
    final VulkanDevice device;
    /// Portable layout description.
    private final GPUBindGroupLayoutDescriptor descriptor;
    /// Native {@code VkDescriptorSetLayout} handle.
    final long handle;
    /// Prevents use after close.
    boolean closed;

    /// Builds a Vulkan descriptor set layout from portable binding declarations.
    VulkanBindGroupLayout(VulkanDevice device, GPUBindGroupLayoutDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        var entries = descriptor.entries();
        try (var a = Arena.ofConfined()) {
            MemorySegment bindings = entries.isEmpty()
                    ? MemorySegment.NULL
                    : a.allocate(24L * entries.size(), 8);
            int offset = 0;
            for (var entry : entries) {
                i(bindings, offset, entry.binding());
                i(bindings, offset + 4, vkDescriptorType(entry.type()));
                i(bindings, offset + 8, 1); // descriptorCount
                i(bindings, offset + 12, vkStageFlags(entry.stageMask()));
                offset += 24;
            }
            var info = struct(a, 32, 32); // VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO
            i(info, 20, entries.size());
            ptr(info, 24, bindings);
            var out = a.allocate(JAVA_LONG);
            device.check(device.vk.call(CREATE_DESCRIPTOR_SET_LAYOUT, device.handle, info, 0L, out));
            handle = out.get(JAVA_LONG, 0);
        }
        device.live.add(this);
    }

    /// Maps portable binding type to {@code VkDescriptorType}.
    static int vkDescriptorType(GPUBindingType type) {
        return switch (type) {
            case SAMPLER, COMPARISON_SAMPLER -> 0; // VK_DESCRIPTOR_TYPE_SAMPLER
            case SAMPLED_TEXTURE, DEPTH_TEXTURE -> 2; // VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE
            case STORAGE_TEXTURE -> 3; // VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
            case UNIFORM_BUFFER -> 6; // VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
            case READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER -> 7; // VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
            case DYNAMIC_UNIFORM_BUFFER -> 8; // VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC
        };
    }

    /// Maps portable shader stage visibility bitmask to {@code VkShaderStageFlags}.
    static int vkStageFlags(int stageMask) {
        int flags = 0;
        if ((stageMask & GPUShaderStage.VERTEX_BIT) != 0) flags |= 0x1; // VK_SHADER_STAGE_VERTEX_BIT
        if ((stageMask & GPUShaderStage.FRAGMENT_BIT) != 0) flags |= 0x10; // VK_SHADER_STAGE_FRAGMENT_BIT
        if ((stageMask & GPUShaderStage.COMPUTE_BIT) != 0) flags |= 0x20; // VK_SHADER_STAGE_COMPUTE_BIT
        return flags;
    }

    /// Descriptor used to create this layout.
    @Override public GPUBindGroupLayoutDescriptor descriptor() { return descriptor; }

    /// Defers destruction until all in-flight submissions complete.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.releaseResource(this);
        device.dispose(() -> device.vk.call(DESTROY_DESCRIPTOR_SET_LAYOUT, device.handle, handle, 0L));
    }
}
