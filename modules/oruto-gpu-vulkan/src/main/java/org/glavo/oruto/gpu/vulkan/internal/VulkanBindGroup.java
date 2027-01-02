package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Device-owned {@code VkDescriptorSet} populated from a validated {@link GPUBindGroupDescriptor}.
@NotNullByDefault
final class VulkanBindGroup implements GPUBindGroup {
    /// Sampled texture binding tracked so command recording can ensure its required read-only image layout.
    @NotNullByDefault
    record TextureSlot(VulkanTexture texture, int requiredLayout) {}

    /// Owning logical device.
    final VulkanDevice device;
    /// Descriptor used to create this bind group.
    private final GPUBindGroupDescriptor descriptor;
    /// Owning descriptor pool handle.
    private final long pool;
    /// Allocated {@code VkDescriptorSet} handle.
    final long handle;
    /// Textures referenced by this bind group paired with their descriptor image layout.
    final List<TextureSlot> textures = new ArrayList<>();
    /// Prevents use after close.
    boolean closed;

    /// Allocates and immediately writes all resource descriptors for {@code descriptor}.
    VulkanBindGroup(VulkanDevice device, GPUBindGroupDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        var layout = device.bindGroupLayout(descriptor.layout());
        var layoutDesc = layout.descriptor();
        var entries = descriptor.entries();

        // Validate ownership of every referenced resource before allocating from the pool.
        for (var entry : entries) {
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding bb -> device.buffer(bb.buffer());
                case GPUBindGroupEntry.TextureBinding tb -> device.texture(tb.texture());
                case GPUBindGroupEntry.SamplerBinding sb -> device.sampler(sb.sampler());
            }
        }

        var alloc = device.descriptorPool.allocate(layout);
        pool = alloc.pool();
        handle = alloc.set();

        if (!entries.isEmpty()) {
            try (var a = Arena.ofConfined()) {
                var writes = a.allocate(64L * entries.size(), 8);
                for (int idx = 0; idx < entries.size(); idx++) {
                    var entry = entries.get(idx);
                    @Nullable GPUBindGroupLayoutEntry layoutEntry = layoutDesc.entry(entry.binding());
                    if (layoutEntry == null) {
                        throw new IllegalArgumentException("Missing layout entry for binding " + entry.binding());
                    }
                    int vkType = VulkanBindGroupLayout.vkDescriptorType(layoutEntry.type());
                    var w = writes.asSlice(idx * 64L, 64);
                    i(w, 0, 35); // VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET
                    put(w, 16, handle);
                    i(w, 24, entry.binding());
                    i(w, 32, 1);
                    i(w, 36, vkType);
                    switch (entry) {
                        case GPUBindGroupEntry.BufferBinding bb -> {
                            var buf = device.buffer(bb.buffer()).gpuBuffer();
                            MemorySegment info = a.allocateFrom(JAVA_LONG, buf.handle, bb.offsetBytes(), bb.sizeBytes());
                            ptr(w, 48, info); // pBufferInfo
                        }
                        case GPUBindGroupEntry.TextureBinding tb -> {
                            var tex = device.texture(tb.texture());
                            int imgLayout = requiredLayout(layoutEntry.type(), tex);
                            textures.add(new TextureSlot(tex, imgLayout));
                            MemorySegment info = a.allocateFrom(JAVA_LONG, 0L, tex.view, imgLayout);
                            ptr(w, 40, info); // pImageInfo
                        }
                        case GPUBindGroupEntry.SamplerBinding sb -> {
                            var sampler = device.sampler(sb.sampler());
                            MemorySegment info = a.allocateFrom(JAVA_LONG, sampler.handle, 0L, 0L);
                            ptr(w, 40, info); // pImageInfo
                        }
                    }
                }
                device.vk.updateDescriptorSets(device.handle, entries.size(), writes, 0, 0L);
            } catch (RuntimeException | Error failure) {
                device.descriptorPool.free(pool, handle);
                throw failure;
            }
        }
        device.live.add(this);
    }

    /// Chooses the descriptor {@code VkImageLayout} matching the binding type and texture aspect.
    private static int requiredLayout(GPUBindingType type, VulkanTexture tex) {
        if (type == GPUBindingType.STORAGE_TEXTURE) {
            return 1; // VK_IMAGE_LAYOUT_GENERAL
        }
        if (type == GPUBindingType.DEPTH_TEXTURE || tex.format == 126) {
            return 4; // VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL
        }
        return 5; // VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
    }

    /// Descriptor used to create this bind group.
    @Override public GPUBindGroupDescriptor descriptor() { return descriptor; }

    /// Defers freeing the descriptor set until all in-flight submissions referencing it complete.
    @Override public void close() {
        if (closed) return;
        closed = true;
        device.releaseResource(this);
        device.dispose(() -> device.descriptorPool.free(pool, handle));
    }
}
