package cloud.oruto.gpu.d3d11.internal;

import cloud.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import static cloud.oruto.gpu.d3d11.internal.Call.*;
import static cloud.oruto.gpu.d3d11.internal.Com.*;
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
    /// Shadow storage for callers replacing subranges.
    private final MemorySegment shadow;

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
        int byteWidth = size;
        if ((bind & 4) != 0) {
            if (bind == 4) byteWidth = Math.toIntExact((desc.byteSize() + 15L) & ~15L);
            // D3D11 forbids combining constant-buffer binding with other bind flags.
            else bind &= ~4;
        }
        shadow = MemorySegment.ofArray(new byte[size]);
        try (var arena = Arena.ofConfined()) {
            buffer = create(CreateBuffer, device.ptr(), ints(arena, byteWidth, 2, bind, 0x10000, 0, 0), NULL);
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
        MemorySegment.copy(source, from, shadow, to, length);
        try (var arena = Arena.ofConfined()) {
            var mapped = arena.allocate(16, 8);
            Map.check(device.context(), buffer.ptr(), 0, 4, 0, mapped);
            try {
                MemorySegment.copy(shadow, 0, mapped(mapped, byteSize()), 0, byteSize());
            } finally {
                Unmap.run(device.context(), buffer.ptr(), 0);
            }
        }
    }

    /// Retires the native buffer.
    @Override public void close() {
        buffer.close();
        device.live.remove(this);
    }
}
