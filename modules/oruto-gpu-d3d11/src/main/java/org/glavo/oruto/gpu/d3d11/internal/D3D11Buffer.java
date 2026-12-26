package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Dynamic vertex or index storage with discard uploads and preserved partial writes.
@SuppressWarnings("exports")
@NotNullByDefault
final class D3D11Buffer implements GpuBuffer {
    /// Owning immediate context.
    final D3D11Device device;
    /// Buffer lifetime.
    final Com buffer;
    /// Allocation parameters.
    private final GpuBufferDescriptor desc;
    /// Final D3D11 bind flags passed to CreateBuffer.
    final int bindFlags;
    /// Shadow storage for callers replacing subranges or reading non-zero uniform slices.
    private @org.jetbrains.annotations.Nullable MemorySegment shadow;

    /// Chooses bind flags for dynamic inputs.
    D3D11Buffer(D3D11Device device, GpuBufferDescriptor desc) {
        this.device = device;
        this.desc = desc;
        int size = Math.toIntExact(desc.byteSize());
        int usage = desc.usageMask(), bind = 0;
        if ((usage & (GpuBufferUsage.INSTANCE.mask() | GpuBufferUsage.VERTEX.mask())) != 0) bind |= 1;
        if ((usage & GpuBufferUsage.INDEX.mask()) != 0) bind |= 2;
        if ((usage & GpuBufferUsage.UNIFORM.mask()) != 0) bind |= 4;
        if ((usage & GpuBufferUsage.STORAGE_READ.mask()) != 0) bind |= 8;
        int width = size;
        if ((bind & 4) != 0) {
            if (bind == 4) width = Math.toIntExact((desc.byteSize() + 15L) & ~15L);
            // D3D11 forbids combining constant-buffer binding with other bind flags.
            else bind &= ~4;
        }
        bindFlags = bind;
        byteWidth = width;
        try (var arena = Arena.ofConfined()) {
            buffer = create(CreateBuffer, device.ptr(), ints(arena, byteWidth, 2, bindFlags, 0x10000, 0, 0), NULL);
        }
        device.live.add(this);
    }

    /// Declared capacity.
    @Override public long byteSize() { return desc.byteSize(); }
    /// Permitted bindings.
    @Override public int usageMask() { return desc.usageMask(); }

    /// Preserves untouched bytes across WRITE_DISCARD.
    @Override public void upload(MemorySegment source, long from, long to, long length) {
        if (!desc.hostWritable()) throw new IllegalStateException("Buffer is not host writable");
        java.util.Objects.checkFromIndexSize(to, length, byteSize());
        java.util.Objects.checkFromIndexSize(from, length, source.byteSize());
        if (length == 0) return;
        boolean needsUniformShadow = (desc.usageMask() & GpuBufferUsage.UNIFORM.mask()) != 0
                && (desc.byteSize() > Gpu3dPipelineKind.UNIFORM_SIZE_BYTES || (bindFlags & 4) == 0);
        if (shadow == null && (length != byteSize() || needsUniformShadow)) {
            shadow = preserve();
        }
        if (shadow != null) MemorySegment.copy(source, from, shadow, to, length);
        {
            var mapped = device.scratch;
            Map.check(device.context(), buffer.ptr(), 0, 4, 0, mapped);
            try {
                MemorySegment.copy(shadow == null ? source : shadow, shadow == null ? from : 0,
                        mapped(mapped, byteSize()), 0, byteSize());
                written = true;
            } finally {
                Unmap.run(device.context(), buffer.ptr(), 0);
            }
        }
    }

    /// Returns a CPU-readable slice of this buffer for dynamic constant-buffer staging.
    MemorySegment cpuSlice(long offset, long length) {
        if (shadow == null) shadow = preserve();
        return shadow.asSlice(offset, length);
    }

    /// Retires the native buffer.
    @Override public void close() {
        if (storage != null && storage.scope().isAlive()) storage.close();
        buffer.close();
        device.live.remove(this);
    }

    /// Padded device allocation.
    private final int byteWidth;
    /// Indicates a prior full upload when the first partial write arrives.
    private boolean written;
    /// Lifetime of partial update storage.
    private @org.jetbrains.annotations.Nullable Arena storage;

    /// Reads back once when switching from full discard writes to partial updates.
    private MemorySegment preserve() {
        if (storage == null) storage = Arena.ofShared();
        var bytes = storage.allocate(byteSize());
        if (!written) return bytes;
        try (var arena = Arena.ofConfined();
             var read = create(CreateBuffer, device.ptr(), ints(arena, byteWidth, 3, 0, 0x20000, 0, 0), NULL)) {
            CopyResource.run(device.context(), read.ptr(), buffer.ptr());
            Map.check(device.context(), read.ptr(), 0, 1, 0, device.scratch);
            try {
                bytes.copyFrom(mapped(device.scratch, byteSize()));
            } finally {
                Unmap.run(device.context(), read.ptr(), 0);
            }
        }
        return bytes;
    }
}
