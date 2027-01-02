package org.glavo.oruto.spi.gpu;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Multi-frame fence-synchronized ring buffer for stall-free dynamic uniform, vertex, index, or instance uploads.
/// When all base slices remain in flight or a burst frame exceeds the active slice capacity, an overflow slice is
/// allocated on demand so in-flight GPU memory is never overwritten; completed overflow slices are retired on
/// subsequent {@link #beginFrame()} calls.
@NotNullByDefault
public final class MappableRingBuffer implements AutoCloseable {
    /// Permitted buffer usages for dynamic ring uploads.
    private static final int ALLOWED_USAGE_MASK =
            GPUBufferUsage.UNIFORM.mask()
                    | GPUBufferUsage.VERTEX.mask()
                    | GPUBufferUsage.INDEX.mask()
                    | GPUBufferUsage.INSTANCE.mask();

    /// Default number of rotating frame slices.
    public static final int DEFAULT_FRAME_COUNT = 3;

    /// One sub-allocated region inside a ring slice, ready for direct CPU writes prior to {@link #flush()}.
    @NotNullByDefault
    public record RingAllocation(GPUBuffer buffer, int offsetBytes, MemorySegment mapped) {
        /// Rejects null handles or negative offsets.
        public RingAllocation {
            Objects.requireNonNull(buffer, "buffer");
            Objects.requireNonNull(mapped, "mapped");
            if (offsetBytes < 0) {
                throw new IllegalArgumentException("offsetBytes must be non-negative: " + offsetBytes);
            }
        }
    }

    /// Backing GPU buffer and CPU staging memory for one ring slice.
    @NotNullByDefault
    private static final class Slice {
        /// Device buffer receiving uploaded dirty byte ranges.
        final GPUBuffer buffer;
        /// Shared arena owning {@link #staging}.
        final Arena arena;
        /// CPU-writable staging storage mirroring {@link #buffer}.
        final MemorySegment staging;
        /// Capacity of this slice in bytes.
        final int capacityBytes;
        /// Whether this slice is a temporary overflow allocation eligible for retirement once completed.
        final boolean overflow;
        /// Fence value that must complete before this slice may be reused or retired.
        long inFlightFence;
        /// Current allocation cursor within the active frame.
        int writtenBytes;
        /// Start of un-uploaded bytes written during the active frame.
        int dirtyStartBytes;

        /// Allocates a new slice with matching GPU and CPU staging storage.
        Slice(GPUDevice device, int usageMask, int capacityBytes, boolean overflow, String label) {
            this.capacityBytes = capacityBytes;
            this.overflow = overflow;
            this.arena = Arena.ofShared();
            try {
                this.staging = arena.allocate(capacityBytes);
                this.buffer = device.createBuffer(new GPUBufferDescriptor(capacityBytes, usageMask, true, label));
            } catch (Throwable t) {
                arena.close();
                throw t;
            }
        }

        /// Releases the backing GPU buffer and CPU staging arena.
        void close() {
            try {
                buffer.close();
            } finally {
                arena.close();
            }
        }
    }

    /// Owning GPU device used for buffer creation and fence queries.
    private final GPUDevice device;
    /// Buffer usage mask applied to all slices.
    private final int usageMask;
    /// Default byte capacity of each base slice.
    private final int sliceCapacityBytes;
    /// Number of persistent base slices.
    private final int frameCount;
    /// Debug label prefix assigned to allocated buffers.
    private final String label;
    /// All live slices (persistent base slices followed by any active/in-flight overflow slices).
    private final List<Slice> slices = new ArrayList<>();
    /// Slices written during the currently open frame.
    private final List<Slice> frameUsedSlices = new ArrayList<>();
    /// Round-robin cursor into the base slice range.
    private int nextBaseIndex;
    /// Monotonic counter for labeling overflow slices.
    private int overflowSequence;
    /// Currently active slice while inside a frame, or {@code null} outside a frame.
    private @Nullable Slice activeSlice;
    /// Whether {@link #beginFrame()} has been called without a matching {@link #endFrame(long)}.
    private boolean inFrame;
    /// Whether {@link #close()} has already released this ring buffer.
    private boolean closed;

    /// Creates a ring buffer with {@code frameCount} persistent slices of {@code sliceCapacityBytes} each.
    public MappableRingBuffer(
            GPUDevice device,
            int usageMask,
            int sliceCapacityBytes,
            int frameCount,
            String label
    ) {
        this.device = Objects.requireNonNull(device, "device");
        this.label = Objects.requireNonNull(label, "label");
        GPUBufferUsage.validate(usageMask);
        if ((usageMask & ALLOWED_USAGE_MASK) == 0) {
            throw new IllegalArgumentException(
                    "MappableRingBuffer usageMask must include UNIFORM, VERTEX, INDEX, or INSTANCE");
        }
        if (sliceCapacityBytes <= 0) {
            throw new IllegalArgumentException("sliceCapacityBytes must be positive: " + sliceCapacityBytes);
        }
        if (frameCount < 2) {
            throw new IllegalArgumentException("frameCount must be at least 2: " + frameCount);
        }
        this.usageMask = usageMask;
        this.sliceCapacityBytes = sliceCapacityBytes;
        this.frameCount = frameCount;
        try {
            for (int i = 0; i < frameCount; i++) {
                slices.add(new Slice(device, usageMask, sliceCapacityBytes, false, label + "[" + i + "]"));
            }
        } catch (Throwable t) {
            close();
            throw t;
        }
    }

    /// Creates a triple-buffered ring buffer using {@link #DEFAULT_FRAME_COUNT} slices.
    public MappableRingBuffer(GPUDevice device, int usageMask, int sliceCapacityBytes, String label) {
        this(device, usageMask, sliceCapacityBytes, DEFAULT_FRAME_COUNT, label);
    }

    /// Retires completed overflow slices and acquires an idle slice for the next frame.
    /// If all persistent base slices remain in flight, allocates an overflow slice so GPU reads are never clobbered.
    public void beginFrame() {
        ensureOpen();
        if (inFrame) {
            throw new IllegalStateException("MappableRingBuffer.beginFrame() called while a frame is already active");
        }
        long completed = device.completedFence();
        // Close and remove overflow slices whose GPU work has completed.
        for (int i = slices.size() - 1; i >= frameCount; i--) {
            Slice candidate = slices.get(i);
            if (candidate.overflow && candidate.inFlightFence <= completed) {
                slices.remove(i);
                candidate.close();
            }
        }
        // Select an idle persistent base slice in round-robin order.
        @Nullable Slice selected = null;
        for (int offset = 0; offset < frameCount; offset++) {
            int index = (nextBaseIndex + offset) % frameCount;
            Slice candidate = slices.get(index);
            if (candidate.inFlightFence <= completed) {
                selected = candidate;
                nextBaseIndex = (index + 1) % frameCount;
                break;
            }
        }
        // Never overwrite an in-flight slice when the GPU lags behind all base slices.
        if (selected == null) {
            selected = allocateOverflowSlice(sliceCapacityBytes);
        }
        selected.writtenBytes = 0;
        selected.dirtyStartBytes = 0;
        activeSlice = selected;
        frameUsedSlices.clear();
        frameUsedSlices.add(selected);
        inFrame = true;
    }

    /// Sub-allocates {@code byteSize} bytes aligned to power-of-two {@code alignment} from the active frame slice.
    /// Automatically allocates an overflow slice when the active slice cannot satisfy the request.
    public RingAllocation allocate(int byteSize, int alignment) {
        ensureOpen();
        ensureInFrame();
        if (byteSize <= 0) {
            throw new IllegalArgumentException("byteSize must be positive: " + byteSize);
        }
        if (alignment < 1 || (alignment & (alignment - 1)) != 0) {
            throw new IllegalArgumentException("alignment must be a positive power of two: " + alignment);
        }
        Slice current = Objects.requireNonNull(activeSlice);
        long mask = alignment - 1L;
        long alignedOffset = (current.writtenBytes + mask) & ~mask;
        if (alignedOffset + byteSize > current.capacityBytes) {
            long doubled = Math.min((long) sliceCapacityBytes * 2L, Integer.MAX_VALUE);
            int overflowCapacity = (int) Math.max(doubled, byteSize);
            current = allocateOverflowSlice(overflowCapacity);
            current.writtenBytes = 0;
            current.dirtyStartBytes = 0;
            activeSlice = current;
            frameUsedSlices.add(current);
            alignedOffset = 0L;
        }
        int offset = (int) alignedOffset;
        // Skip dead alignment padding when all prior allocations have already been flushed.
        if (current.dirtyStartBytes == current.writtenBytes) {
            current.dirtyStartBytes = offset;
        }
        current.writtenBytes = offset + byteSize;
        return new RingAllocation(current.buffer, offset, current.staging.asSlice(offset, byteSize));
    }

    /// Uploads only newly written byte ranges for all slices used in the current frame.
    /// Safe to invoke multiple times before {@link #endFrame(long)}.
    public void flush() {
        ensureOpen();
        if (!inFrame) {
            return;
        }
        for (var slice : frameUsedSlices) {
            if (slice.writtenBytes > slice.dirtyStartBytes) {
                long length = slice.writtenBytes - slice.dirtyStartBytes;
                slice.buffer.upload(slice.staging, slice.dirtyStartBytes, slice.dirtyStartBytes, length);
                slice.dirtyStartBytes = slice.writtenBytes;
            }
        }
    }

    /// Flushes pending writes and associates all slices used during this frame with {@code submittedFence}.
    public void endFrame(long submittedFence) {
        ensureOpen();
        ensureInFrame();
        flush();
        for (var slice : frameUsedSlices) {
            slice.inFlightFence = submittedFence;
        }
        frameUsedSlices.clear();
        activeSlice = null;
        inFrame = false;
    }

    /// Number of currently live slices, including any active or in-flight overflow slices.
    public int sliceCount() {
        return slices.size();
    }

    /// Index of the currently active slice within live slices, or {@code -1} outside an active frame.
    public int activeSliceIndex() {
        return activeSlice == null ? -1 : slices.indexOf(activeSlice);
    }

    /// Total capacity in bytes across all currently live slices.
    public long totalAllocatedBytes() {
        long total = 0L;
        for (var slice : slices) {
            total += slice.capacityBytes;
        }
        return total;
    }

    /// Idempotently closes all backing GPU buffers and staging arenas.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        inFrame = false;
        activeSlice = null;
        frameUsedSlices.clear();
        for (var slice : slices) {
            slice.close();
        }
        slices.clear();
    }

    /// Allocates and tracks a temporary overflow slice.
    private Slice allocateOverflowSlice(int capacityBytes) {
        int id = overflowSequence++;
        Slice overflow = new Slice(device, usageMask, capacityBytes, true, label + "[overflow-" + id + "]");
        slices.add(overflow);
        return overflow;
    }

    /// Throws when the ring buffer has been closed.
    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("MappableRingBuffer is closed");
        }
    }

    /// Throws when called outside {@link #beginFrame()} / {@link #endFrame(long)}.
    private void ensureInFrame() {
        if (!inFrame) {
            throw new IllegalStateException("MappableRingBuffer is not inside an active frame");
        }
    }
}
