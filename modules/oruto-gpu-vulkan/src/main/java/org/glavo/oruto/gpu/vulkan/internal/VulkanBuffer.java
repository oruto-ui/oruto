package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Shadow bytes are copied into submission-owned storage before each draw.
@NotNullByDefault
public final class VulkanBuffer implements GpuBuffer {
    /// Owning device.
    final VulkanDevice device;
    /// Allocation policy.
    private final GpuBufferDescriptor descriptor;
    /// Persistent partial-upload contents.
    final MemorySegment shadow;
    /// Prevents further uploads and draws.
    boolean closed;

    /// Reserves the requested shadow storage.
    VulkanBuffer(VulkanDevice device, GpuBufferDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        shadow = MemorySegment.ofArray(new byte[Math.toIntExact(descriptor.byteSize())]);
        device.live.add(this);
    }

    /// Capacity in bytes.
    @Override public long byteSize() { return descriptor.byteSize(); }

    /// Allowed uses.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Returns an independent diagnostic copy.
    public byte[] snapshot() { return shadow.toArray(ValueLayout.JAVA_BYTE); }

    /// Replaces only the specified subrange.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        device.ensureOpen();
        if (closed || !descriptor.hostWritable()) throw new IllegalStateException("Buffer is not writable");
        MemorySegment.copy(source, from, shadow, to, length);
    }

    /// Retires the shadow without affecting previously recorded draws.
    @Override public void close() {
        closed = true;
        device.releaseResource(this);
    }
}
