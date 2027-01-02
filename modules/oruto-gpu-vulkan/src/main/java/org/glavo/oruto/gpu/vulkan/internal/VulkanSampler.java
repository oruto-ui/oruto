package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Device-owned {@code VkSampler} supporting filtering, addressing, anisotropy, and PCF depth comparison.
@NotNullByDefault
final class VulkanSampler implements GPUSampler {
    /// Owning logical device.
    final VulkanDevice device;
    /// Portable sampler configuration.
    private final GPUSamplerDescriptor descriptor;
    /// Native {@code VkSampler} handle.
    final long handle;
    /// Prevents use after close.
    boolean closed;

    /// Creates a native sampler clamping anisotropy to device capabilities and enabling compare ops when requested.
    VulkanSampler(VulkanDevice device, GPUSamplerDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 80, 31); // VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO
            i(info, 20, vkFilter(descriptor.magFilter()));
            i(info, 24, vkFilter(descriptor.minFilter()));
            i(info, 28, descriptor.mipFilter() == GPUFilterMode.LINEAR ? 1 : 0);
            i(info, 32, vkAddressMode(descriptor.addressU()));
            i(info, 36, vkAddressMode(descriptor.addressV()));
            i(info, 40, vkAddressMode(descriptor.addressW()));
            boolean enableAniso = device.anisotropyEnabled && descriptor.maxAnisotropy() > 1.0f;
            i(info, 48, enableAniso ? 1 : 0);
            f(info, 52, enableAniso ? Math.min(descriptor.maxAnisotropy(), device.maxSamplerAnisotropy) : 1.0f);
            @Nullable GPUCompareOp compare = descriptor.compareOp();
            if (compare != null) {
                i(info, 56, 1); // compareEnable = VK_TRUE
                i(info, 60, VulkanPipelines.vkCompareOp(compare));
            }
            f(info, 64, 0.0f); // minLod
            f(info, 68, 1000.0f); // maxLod = VK_LOD_CLAMP_NONE
            var out = a.allocate(JAVA_LONG);
            device.check(device.vk.call(CREATE_SAMPLER, device.handle, info, 0L, out));
            handle = out.get(JAVA_LONG, 0);
        }
        device.live.add(this);
    }

    /// Maps portable filter mode to {@code VkFilter}.
    private static int vkFilter(GPUFilterMode mode) {
        return mode == GPUFilterMode.LINEAR ? 1 : 0;
    }

    /// Maps portable address mode to {@code VkSamplerAddressMode}.
    private static int vkAddressMode(GPUAddressMode mode) {
        return switch (mode) {
            case REPEAT -> 0;
            case MIRRORED_REPEAT -> 1;
            case CLAMP_TO_EDGE -> 2;
        };
    }

    /// Descriptor used to create this sampler.
    @Override public GPUSamplerDescriptor descriptor() { return descriptor; }

    /// Defers destruction of the native sampler until all in-flight submissions complete.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.releaseResource(this);
        device.dispose(() -> device.vk.call(DESTROY_SAMPLER, device.handle, handle, 0L));
    }
}
