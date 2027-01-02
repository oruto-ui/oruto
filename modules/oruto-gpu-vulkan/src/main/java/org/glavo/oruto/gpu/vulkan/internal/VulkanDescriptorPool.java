package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.GPUBindingType;
import java.lang.foreign.Arena;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Growable descriptor pool allocator supporting individual {@code vkFreeDescriptorSets} release.
@NotNullByDefault
final class VulkanDescriptorPool implements AutoCloseable {
    /// {@code VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT}.
    private static final int FREE_DESCRIPTOR_SET_BIT = 1;
    /// {@code VK_ERROR_OUT_OF_POOL_MEMORY}.
    private static final long ERROR_OUT_OF_POOL_MEMORY = -1000069000L;
    /// {@code VK_ERROR_FRAGMENTED_POOL}.
    private static final long ERROR_FRAGMENTED_POOL = -12L;
    /// Default set capacity per created pool.
    private static final int DEFAULT_MAX_SETS = 128;

    /// Allocation result tying a descriptor set to its owning pool.
    @NotNullByDefault
    record Allocation(long pool, long set) {}

    /// Owning logical device.
    private final VulkanDevice device;
    /// All live {@code VkDescriptorPool} handles owned by this allocator.
    private final List<Long> pools = new ArrayList<>();
    /// Prevents allocation after close.
    private boolean closed;

    /// Creates an empty growable descriptor pool allocator for {@code device}.
    VulkanDescriptorPool(VulkanDevice device) {
        this.device = device;
    }

    /// Allocates one descriptor set matching {@code layout}, creating a new pool if existing pools are full.
    Allocation allocate(VulkanBindGroupLayout layout) {
        if (closed) throw new IllegalStateException("Descriptor pool is closed");
        try (var a = Arena.ofConfined()) {
            var setLayoutArr = a.allocateFrom(JAVA_LONG, layout.handle);
            var out = a.allocate(JAVA_LONG);
            for (int idx = pools.size() - 1; idx >= 0; idx--) {
                long pool = pools.get(idx);
                long result = tryAllocate(a, pool, setLayoutArr, out);
                if (result == 0L) {
                    return new Allocation(pool, out.get(JAVA_LONG, 0));
                }
                if (result != ERROR_OUT_OF_POOL_MEMORY && result != ERROR_FRAGMENTED_POOL) {
                    device.check(result);
                }
            }
            long newPool = createPool(a, layout);
            pools.add(newPool);
            long result = tryAllocate(a, newPool, setLayoutArr, out);
            device.check(result);
            return new Allocation(newPool, out.get(JAVA_LONG, 0));
        }
    }

    /// Attempts to allocate one set from {@code pool} without throwing on pool exhaustion.
    private long tryAllocate(Arena a, long pool, java.lang.foreign.MemorySegment setLayoutArr,
                             java.lang.foreign.MemorySegment out) {
        var alloc = struct(a, 40, 34); // VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO
        put(alloc, 16, pool);
        i(alloc, 24, 1);
        ptr(alloc, 32, setLayoutArr);
        return device.vk.call(ALLOCATE_DESCRIPTOR_SETS, device.handle, alloc, out);
    }

    /// Creates a new pool sized at least for both baseline headroom and the requested layout's counts.
    private long createPool(Arena a, VulkanBindGroupLayout layout) {
        int samplers = 256;
        int sampledImages = 256;
        int storageImages = 64;
        int uniformBuffers = 256;
        int storageBuffers = 128;
        int dynamicUniforms = 128;

        int reqSamplers = 0;
        int reqSampledImages = 0;
        int reqStorageImages = 0;
        int reqUniformBuffers = 0;
        int reqStorageBuffers = 0;
        int reqDynamicUniforms = 0;
        for (var entry : layout.descriptor().entries()) {
            switch (entry.type()) {
                case SAMPLER, COMPARISON_SAMPLER -> reqSamplers++;
                case SAMPLED_TEXTURE, DEPTH_TEXTURE -> reqSampledImages++;
                case STORAGE_TEXTURE -> reqStorageImages++;
                case UNIFORM_BUFFER -> reqUniformBuffers++;
                case READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER -> reqStorageBuffers++;
                case DYNAMIC_UNIFORM_BUFFER -> reqDynamicUniforms++;
            }
        }
        samplers = Math.max(samplers, reqSamplers);
        sampledImages = Math.max(sampledImages, reqSampledImages);
        storageImages = Math.max(storageImages, reqStorageImages);
        uniformBuffers = Math.max(uniformBuffers, reqUniformBuffers);
        storageBuffers = Math.max(storageBuffers, reqStorageBuffers);
        dynamicUniforms = Math.max(dynamicUniforms, reqDynamicUniforms);

        var sizes = a.allocateFrom(JAVA_INT,
                0, samplers,        // VK_DESCRIPTOR_TYPE_SAMPLER
                2, sampledImages,   // VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE
                3, storageImages,   // VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
                6, uniformBuffers,  // VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
                7, storageBuffers,  // VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
                8, dynamicUniforms  // VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC
        );
        var info = struct(a, 40, 33); // VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO
        i(info, 16, FREE_DESCRIPTOR_SET_BIT);
        i(info, 20, DEFAULT_MAX_SETS);
        i(info, 24, 6);
        ptr(info, 32, sizes);
        var out = a.allocate(JAVA_LONG);
        device.check(device.vk.call(CREATE_DESCRIPTOR_POOL, device.handle, info, 0L, out));
        return out.get(JAVA_LONG, 0);
    }

    /// Returns a retired descriptor set to its owning pool.
    void free(long pool, long set) {
        if (closed || pool == 0L || set == 0L) return;
        try (var a = Arena.ofConfined()) {
            device.vk.call(FREE_DESCRIPTOR_SETS, device.handle, pool, 1, a.allocateFrom(JAVA_LONG, set));
        }
    }

    /// Destroys every allocated descriptor pool after device teardown has retired all sets.
    @Override public void close() {
        if (closed) return;
        closed = true;
        for (long pool : pools) {
            device.vk.call(DESTROY_DESCRIPTOR_POOL, device.handle, pool, 0L);
        }
        pools.clear();
    }
}
