package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;

/// CPU shadow with immutable submission slices copied at draw time.
@NotNullByDefault
public final class MetalBuffer implements GpuBuffer {
    /// Owning device.
    final MetalDevice device;
    /// Buffer policy.
    private final GpuBufferDescriptor descriptor;
    /// Mutable bytes for future draws.
    MemorySegment shadow;
    /// Rejects stale uploads and draws.
    boolean closed;

    /// Reserves zero-initialized storage.
    MetalBuffer(MetalDevice device, GpuBufferDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        shadow = MemorySegment.ofArray(new byte[Math.toIntExact(descriptor.byteSize())]);
        device.live.add(this);
    }

    /// Capacity in bytes.
    @Override public long byteSize() { return descriptor.byteSize(); }

    /// Allowed uses.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Independent diagnostic copy.
    public byte[] snapshot() { return shadow.toArray(ValueLayout.JAVA_BYTE); }

    /// Preserves bytes outside the updated range.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        if (closed || !descriptor.hostWritable()) throw new IllegalStateException("Buffer is not writable");
        MemorySegment.copy(source, from, shadow, to, length);
    }

    /// Drops the shadow without affecting encoded commands.
    @Override public void close() {
        closed = true;
        shadow = MemorySegment.NULL;
        device.live.remove(this);
    }
}
