package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;

/// CPU shadow for transient vertex/uniform slices, or a persistent shared {@code MTLBuffer} for storage buffers.
@NotNullByDefault
public final class MetalBuffer implements GPUBuffer {
    /// Owning device.
    final MetalDevice device;
    /// Buffer policy.
    private final GPUBufferDescriptor descriptor;
    /// Persistent shared {@code MTLBuffer} when {@link GPUBufferUsage#STORAGE} is requested; {@code NULL} otherwise.
    MemorySegment nativeBuffer = MemorySegment.NULL;
    /// Mutable bytes for uploads, diagnostics, and transient draw copies (aliases {@link #nativeBuffer} when backed).
    MemorySegment shadow;
    /// Rejects stale uploads and draws.
    boolean closed;

    /// Reserves zero-initialized storage; storage buffers are backed directly by a shared {@code MTLBuffer}
    /// so compute writes persist across passes and encoders.
    @SuppressWarnings({"try", "restricted"})
    MetalBuffer(MetalDevice device, GPUBufferDescriptor descriptor) {
        this.device = device;
        this.descriptor = descriptor;
        if ((descriptor.usageMask() & GPUBufferUsage.STORAGE.mask()) != 0) {
            long bytes = descriptor.byteSize();
            long allocBytes = Math.max(16L, bytes);
            try (var ignored = pool()) {
                var created = ptr(device.device, "newBufferWithLength:options:", allocBytes, 0L);
                if (created.address() == 0) {
                    throw new IllegalStateException("Metal storage buffer allocation failed");
                }
                var contents = ptr(created, "contents");
                if (contents.address() == 0) {
                    release(created);
                    throw new IllegalStateException("Metal storage buffer is not mapped");
                }
                nativeBuffer = created;
                shadow = contents.reinterpret(bytes);
            }
        } else {
            shadow = MemorySegment.ofArray(new byte[Math.toIntExact(descriptor.byteSize())]);
        }
        device.live.add(this);
    }

    /// Returns whether this buffer owns a persistent native {@code MTLBuffer}.
    boolean hasNativeBuffer() { return nativeBuffer.address() != 0; }

    /// Capacity in bytes.
    @Override public long byteSize() { return descriptor.byteSize(); }

    /// Allowed uses.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Independent diagnostic copy. Drains pending GPU work first for persistent storage buffers.
    public byte[] snapshot() {
        if (closed) throw new IllegalStateException("Buffer is closed");
        if (hasNativeBuffer()) device.drain();
        return shadow.toArray(ValueLayout.JAVA_BYTE);
    }

    /// Preserves bytes outside the updated range. Drains pending GPU work first for persistent storage buffers.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        if (closed || !descriptor.hostWritable()) throw new IllegalStateException("Buffer is not writable");
        if (hasNativeBuffer()) device.drain();
        MemorySegment.copy(source, from, shadow, to, length);
    }

    /// Drops the shadow and releases any persistent native buffer without affecting encoded commands.
    @Override public void close() {
        if (closed) return;
        closed = true;
        shadow = MemorySegment.NULL;
        if (nativeBuffer.address() != 0) {
            release(nativeBuffer);
            nativeBuffer = MemorySegment.NULL;
        }
        device.live.remove(this);
    }
}
