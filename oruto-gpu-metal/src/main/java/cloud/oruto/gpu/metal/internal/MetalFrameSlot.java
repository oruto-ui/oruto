package cloud.oruto.gpu.metal.internal;

import cloud.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import static cloud.oruto.gpu.metal.internal.MetalObjc.*;

/// One submission owns all of its allocations through command completion.
@NotNullByDefault
final class MetalFrameSlot implements AutoCloseable {
    /// Strong reference used to poll the fence.
    final MemorySegment command;
    /// Submission-local uniform and instance allocations.
    final Stream uniforms, instances;
    /// Copies held until retirement.
    final List<MetalTexture> snapshots = new ArrayList<>();
    /// Shared memory slabs including those outgrown by the current frame.
    private final List<MemorySegment> slabs = new ArrayList<>();
    /// Native allocator.
    private final MetalDevice device;

    /// Creates a retained command buffer inside the encoder's autorelease pool.
    MetalFrameSlot(MetalDevice device) {
        this.device = device;
        uniforms = new Stream();
        instances = new Stream();
        var next = ptr(device.queue, "commandBuffer");
        if (next.address() == 0) throw new GpuDeviceLostException("Metal command buffer unavailable");
        command = retain(next);
    }

    /// Append-only shared buffer. Previously bound slices remain valid after growth.
    @NotNullByDefault
    final class Stream {
        /// Active buffer.
        MemorySegment buffer = MemorySegment.NULL;
        /// CPU mapping borrowed from the active slab.
        private MemorySegment mapping = MemorySegment.NULL;
        /// Offset of the latest allocation.
        long offset;
        /// First unallocated byte.
        private long used;

        /// Reserves a naturally aligned span; callers use 256-byte uniforms and 64-byte instances.
        @SuppressWarnings("restricted")
        MemorySegment allocate(long bytes) {
            if (bytes > mapping.byteSize() - used) {
                long size = Math.max(bytes, Math.max(65536, mapping.byteSize() * 2));
                buffer = ptr(device.device, "newBufferWithLength:options:", size, 0L);
                if (buffer.address() == 0) throw new IllegalStateException("Metal shared buffer allocation failed");
                slabs.add(buffer);
                var contents = ptr(buffer, "contents");
                if (contents.address() == 0) throw new IllegalStateException("Metal shared buffer is not mapped");
                mapping = contents.reinterpret(size);
                used = 0;
            }
            offset = used;
            used += bytes;
            return mapping.asSlice(offset, bytes);
        }
    }

    /// Retires all references after cancellation or fence completion.
    @Override public void close() {
        for (var copy : snapshots) copy.close();
        for (var slab : slabs) release(slab);
        release(command);
    }
}
