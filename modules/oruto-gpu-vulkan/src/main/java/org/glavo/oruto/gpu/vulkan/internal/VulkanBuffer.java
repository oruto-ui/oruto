package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shadow bytes are retained for legacy ring-copied draws, with a lazily allocated coherent {@code VkBuffer}
/// backing direct programmable bind-group, vertex, and index bindings.
@NotNullByDefault
public final class VulkanBuffer implements GPUBuffer {
    /// Owning device.
    final VulkanDevice device;
    /// Allocation policy.
    private final GPUBufferDescriptor descriptor;
    /// Persistent partial-upload contents for legacy paths.
    final MemorySegment shadow;
    /// Lazily allocated coherent GPU buffer for direct programmable pipeline binding.
    private @Nullable MappedBuffer gpuBuffer;
    /// Prevents further uploads and draws.
    boolean closed;

    /// Reserves the requested shadow storage.
    VulkanBuffer(VulkanDevice device, GPUBufferDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        shadow = MemorySegment.ofArray(new byte[Math.toIntExact(descriptor.byteSize())]);
        device.live.add(this);
    }

    /// Maps portable buffer usage flags to Vulkan {@code VkBufferUsageFlags}.
    static int vkBufferUsage(int usageMask) {
        int flags = 0;
        if ((usageMask & (GPUBufferUsage.VERTEX.mask() | GPUBufferUsage.INSTANCE.mask())) != 0) {
            flags |= 0x80; // VK_BUFFER_USAGE_VERTEX_BUFFER_BIT
        }
        if ((usageMask & GPUBufferUsage.INDEX.mask()) != 0) {
            flags |= 0x40; // VK_BUFFER_USAGE_INDEX_BUFFER_BIT
        }
        if ((usageMask & GPUBufferUsage.UNIFORM.mask()) != 0) {
            flags |= 0x10; // VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT
        }
        if ((usageMask & (GPUBufferUsage.STORAGE_READ.mask() | GPUBufferUsage.STORAGE.mask())) != 0) {
            flags |= 0x20; // VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
        }
        return flags == 0 ? 0x80 : flags;
    }

    /// Returns the coherent GPU buffer backing this handle, allocating and populating it on first programmable use.
    MappedBuffer gpuBuffer() {
        device.ensureOpen();
        if (closed) throw new IllegalStateException("Closed buffer");
        @Nullable MappedBuffer existing = gpuBuffer;
        if (existing != null) {
            return existing;
        }
        var created = new MappedBuffer(device, descriptor.byteSize(), vkBufferUsage(descriptor.usageMask()));
        MemorySegment.copy(shadow, 0L, created.pixels, 0L, descriptor.byteSize());
        gpuBuffer = created;
        return created;
    }

    /// Capacity in bytes.
    @Override public long byteSize() { return descriptor.byteSize(); }

    /// Allowed uses.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Returns an independent diagnostic copy.
    public byte[] snapshot() { return shadow.toArray(ValueLayout.JAVA_BYTE); }

    /// Replaces only the specified subrange in shadow storage and any live coherent GPU buffer.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        device.ensureOpen();
        if (closed || !descriptor.hostWritable()) throw new IllegalStateException("Buffer is not writable");
        MemorySegment.copy(source, from, shadow, to, length);
        @Nullable MappedBuffer existing = gpuBuffer;
        if (existing != null) {
            MemorySegment.copy(source, from, existing.pixels, to, length);
        }
    }

    /// Retires the shadow and defers destruction of any backing GPU buffer until prior submissions complete.
    @Override public void close() {
        if (closed) return;
        closed = true;
        @Nullable MappedBuffer existing = gpuBuffer;
        gpuBuffer = null;
        device.releaseResource(this);
        if (existing != null) {
            device.dispose(existing);
        }
    }
}
