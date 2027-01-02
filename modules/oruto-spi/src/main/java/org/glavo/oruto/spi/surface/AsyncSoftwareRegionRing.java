package org.glavo.oruto.spi.surface;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bounded single-writer, multi-slot ring buffer that decouples CPU region rasterization from
/// an asynchronous transport, DMA, or compression consumer.
///
/// With {@code slotCount == 1}, {@link SoftwareRegion#present()} executes the consumer synchronously
/// on the caller thread without spawning a worker. With {@code slotCount >= 2}, a single daemon
/// worker consumes presented regions in FIFO order while the writer immediately acquires the next
/// free ping-pong slot, applying backpressure only when all slots are in flight.
@NotNullByDefault
public final class AsyncSoftwareRegionRing implements AutoCloseable {
    /// Consumes one finished region payload before the slot returns to the free pool.
    @FunctionalInterface
    public interface RegionConsumer {
        /// Processes {@code pixels} covering {@code bounds} using {@code strideBytes} and {@code layout}.
        /// Storage is valid strictly until this method returns.
        void consume(IntRect bounds, MemorySegment pixels, int strideBytes, SoftwarePixelLayout layout) throws Exception;
    }

    /// Reusable slot holding one off-heap transfer buffer and its pre-allocated lease wrapper.
    @NotNullByDefault
    private final class Slot {
        /// Fixed-capacity off-heap buffer owned by the ring's shared arena.
        final MemorySegment buffer;
        /// Pre-allocated lease reused across frames for zero steady-state allocation.
        final Lease lease;
        /// Physical bounds of the active or queued region.
        IntRect bounds = IntRect.EMPTY;
        /// Slice of {@link #buffer} sized exactly for {@link #bounds} and {@link #strideBytes}.
        MemorySegment slice = MemorySegment.NULL;
        /// Row stride in bytes for the active or queued region.
        int strideBytes;

        /// Allocates a slot backed by {@code buffer}.
        Slot(int index, MemorySegment buffer) {
            this.buffer = buffer;
            this.lease = new Lease(index);
        }
    }

    /// Reusable single-writer lease mapped to a fixed ring slot.
    @NotNullByDefault
    private final class Lease implements SoftwareRegion {
        /// Index into {@link #slots}.
        private final int slotIndex;
        /// Whether {@link #present()} has been called for this acquisition.
        private boolean submitted;
        /// Whether {@link #close()} has been called for this acquisition.
        private boolean released;

        /// Creates a reusable lease bound to {@code slotIndex}.
        Lease(int slotIndex) {
            this.slotIndex = slotIndex;
        }

        /// Re-arms this lease for a new acquisition under {@link #lock}.
        void reset() {
            submitted = false;
            released = false;
        }

        /// Returns the physical bounds of this region.
        @Override
        public IntRect bounds() {
            return slots[slotIndex].bounds;
        }

        /// Returns the writable slice for this region while the lease is active.
        @Override
        public MemorySegment pixels() {
            lock.lock();
            try {
                if (released || submitted) {
                    throw new IllegalStateException("Region lease is no longer active");
                }
                return slots[slotIndex].slice;
            } finally {
                lock.unlock();
            }
        }

        /// Returns the row stride in bytes for this region.
        @Override
        public int strideBytes() {
            return slots[slotIndex].strideBytes;
        }

        /// Returns the agreed pixel layout for this ring.
        @Override
        public SoftwarePixelLayout pixelLayout() {
            return pixelLayout;
        }

        /// Transfers read ownership to the consumer, returning immediately when another slot is free.
        @Override
        public void present() {
            IntRect bounds;
            MemorySegment slice;
            int stride;
            boolean runSync;
            lock.lock();
            try {
                if (released || submitted) {
                    throw new IllegalStateException("Region lease is no longer active");
                }
                submitted = true;
                writerActive = false;
                if (asyncFailure != null) {
                    pushFreeLocked(slotIndex);
                    notFull.signalAll();
                    rethrowFailureLocked();
                    return;
                }
                if (closed) {
                    pushFreeLocked(slotIndex);
                    notFull.signalAll();
                    return;
                }
                if (slotCount == 1) {
                    Slot slot = slots[slotIndex];
                    bounds = slot.bounds;
                    slice = slot.slice;
                    stride = slot.strideBytes;
                    inFlight++;
                    runSync = true;
                } else {
                    pushPendingLocked(slotIndex);
                    inFlight++;
                    notEmpty.signal();
                    return;
                }
            } finally {
                lock.unlock();
            }
            if (runSync) {
                @Nullable Throwable failure = null;
                try {
                    consumer.consume(bounds, slice, stride, pixelLayout);
                } catch (Throwable t) {
                    failure = t;
                } finally {
                    lock.lock();
                    try {
                        pushFreeLocked(slotIndex);
                        inFlight--;
                        if (failure != null && asyncFailure == null) {
                            asyncFailure = failure;
                        }
                        notFull.signalAll();
                        if (inFlight == 0) {
                            drained.signalAll();
                        }
                    } finally {
                        lock.unlock();
                    }
                }
                if (failure != null) {
                    throwUnchecked(failure);
                }
            }
        }

        /// No-op after {@link #present()}; otherwise discards unwritten data and frees the slot immediately.
        @Override
        public void close() {
            lock.lock();
            try {
                if (released) return;
                released = true;
                if (!submitted) {
                    writerActive = false;
                    pushFreeLocked(slotIndex);
                    notFull.signal();
                }
            } finally {
                lock.unlock();
            }
        }
    }

    /// Maximum number of concurrent slots ({@code >= 1}).
    private final int slotCount;
    /// Fixed byte capacity per slot buffer.
    private final int maxSlotBytes;
    /// Agreed pixel layout for all leased regions.
    private final SoftwarePixelLayout pixelLayout;
    /// Downstream synchronous or asynchronous consumer.
    private final RegionConsumer consumer;
    /// Shared arena owning all off-heap slot buffers until {@link #close()}.
    private final Arena arena;
    /// Pre-allocated ring slots.
    private final Slot[] slots;
    /// Guard for ring indices, single-writer state, and failure propagation.
    private final ReentrantLock lock = new ReentrantLock();
    /// Signaled when a slot returns to the free pool, fails, or closes.
    private final Condition notFull = lock.newCondition();
    /// Signaled when a submitted slot enters the pending queue or closes.
    private final Condition notEmpty = lock.newCondition();
    /// Signaled when {@link #inFlight} drops to zero.
    private final Condition drained = lock.newCondition();
    /// Circular queue of free slot indices.
    private final int[] freeRing;
    /// Head index of {@link #freeRing}.
    private int freeHead;
    /// Tail index of {@link #freeRing}.
    private int freeTail;
    /// Number of available slots in {@link #freeRing}.
    private int freeCount;
    /// Circular queue of submitted slot indices waiting for the consumer worker.
    private final int[] pendingRing;
    /// Head index of {@link #pendingRing}.
    private int pendingHead;
    /// Tail index of {@link #pendingRing}.
    private int pendingTail;
    /// Number of queued slots in {@link #pendingRing}.
    private int pendingCount;
    /// Number of slots currently queued or actively executing inside {@link #consumer}.
    private int inFlight;
    /// Enforces the single-writer invariant across {@link #acquire(IntRect, int)} and {@link #drain()}.
    private boolean writerActive;
    /// First uncaught failure reported by {@link #consumer}.
    private @Nullable Throwable asyncFailure;
    /// Whether this ring has been permanently closed.
    private boolean closed;
    /// Background FIFO consumer thread when {@link #slotCount} is at least {@code 2}.
    private final @Nullable Thread worker;

    /// Creates a ring with a default worker thread name when {@code slotCount >= 2}.
    public AsyncSoftwareRegionRing(int slotCount, int maxSlotBytes,
                                   SoftwarePixelLayout pixelLayout, RegionConsumer consumer) {
        this(slotCount, maxSlotBytes, pixelLayout, consumer, "oruto-region-ring");
    }

    /// Creates a bounded ring backed by {@code slotCount} reusable off-heap buffers.
    public AsyncSoftwareRegionRing(int slotCount, int maxSlotBytes, SoftwarePixelLayout pixelLayout,
                                   RegionConsumer consumer, String workerName) {
        if (slotCount < 1) {
            throw new IllegalArgumentException("slotCount must be >= 1, got " + slotCount);
        }
        if (maxSlotBytes < 1) {
            throw new IllegalArgumentException("maxSlotBytes must be >= 1, got " + maxSlotBytes);
        }
        this.slotCount = slotCount;
        this.maxSlotBytes = maxSlotBytes;
        this.pixelLayout = Objects.requireNonNull(pixelLayout, "pixelLayout");
        this.consumer = Objects.requireNonNull(consumer, "consumer");
        Objects.requireNonNull(workerName, "workerName");

        this.arena = Arena.ofShared();
        this.slots = new Slot[slotCount];
        this.freeRing = new int[slotCount];
        this.pendingRing = new int[slotCount];
        try {
            for (int i = 0; i < slotCount; i++) {
                slots[i] = new Slot(i, arena.allocate(maxSlotBytes, 16));
                freeRing[i] = i;
            }
            this.freeCount = slotCount;
        } catch (Throwable t) {
            arena.close();
            throw t;
        }
        if (slotCount >= 2) {
            this.worker = Thread.ofPlatform()
                    .name(workerName)
                    .daemon(true)
                    .start(this::runWorker);
        } else {
            this.worker = null;
        }
    }

    /// Maximum number of regions that may be in flight simultaneously.
    public int slotCount() {
        return slotCount;
    }

    /// Fixed byte capacity of each slot buffer.
    public int maxSlotBytes() {
        return maxSlotBytes;
    }

    /// Agreed pixel layout for regions leased from this ring.
    public SoftwarePixelLayout pixelLayout() {
        return pixelLayout;
    }

    /// Current number of submitted regions awaiting or executing inside the consumer.
    public int inFlightCount() {
        lock.lock();
        try {
            return inFlight;
        } finally {
            lock.unlock();
        }
    }

    /// Acquires the next free slot with tightly packed row stride.
    public @Nullable SoftwareRegion acquire(IntRect bounds) {
        return acquire(bounds, pixelLayout.packedRowBytes(bounds.width()));
    }

    /// Acquires the next free slot with explicit {@code strideBytes}, waiting only when all slots are in flight.
    /// Returns {@code null} if the ring has been closed.
    public @Nullable SoftwareRegion acquire(IntRect bounds, int strideBytes) {
        Objects.requireNonNull(bounds, "bounds");
        if (bounds.isEmpty()) {
            throw new IllegalArgumentException("Region bounds must not be empty");
        }
        int minRowBytes = pixelLayout.packedRowBytes(bounds.width());
        if (strideBytes < minRowBytes) {
            throw new IllegalArgumentException("strideBytes (" + strideBytes + ") < packedRowBytes (" + minRowBytes + ")");
        }
        long requiredBytes = (long) strideBytes * bounds.height();
        if (requiredBytes > maxSlotBytes) {
            throw new IllegalArgumentException("Region payload (" + requiredBytes
                    + " bytes) exceeds maxSlotBytes (" + maxSlotBytes + ")");
        }

        lock.lock();
        try {
            rethrowFailureLocked();
            if (closed) return null;
            if (writerActive) {
                throw new IllegalStateException("Previous region lease is still active");
            }
            while (freeCount == 0 && !closed && asyncFailure == null) {
                try {
                    notFull.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for a free region slot", e);
                }
            }
            rethrowFailureLocked();
            if (closed) return null;
            int index = popFreeLocked();
            Slot slot = slots[index];
            slot.bounds = bounds;
            slot.strideBytes = strideBytes;
            slot.slice = slot.buffer.asSlice(0, requiredBytes);
            slot.lease.reset();
            writerActive = true;
            return slot.lease;
        } finally {
            lock.unlock();
        }
    }

    /// Waits for all submitted regions to finish processing and propagates any asynchronous failure.
    public void drain() {
        lock.lock();
        try {
            if (writerActive) {
                throw new IllegalStateException("Cannot drain while a region lease is active");
            }
            boolean interrupted = false;
            while (inFlight > 0) {
                try {
                    drained.await();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            rethrowFailureLocked();
        } finally {
            lock.unlock();
        }
    }

    /// Returns whether an asynchronous failure has been recorded by the consumer.
    public @Nullable Throwable failure() {
        lock.lock();
        try {
            return asyncFailure;
        } finally {
            lock.unlock();
        }
    }

    /// Stops accepting new regions, waits for the background worker to drain safely, and frees native storage.
    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) return;
            closed = true;
            notEmpty.signalAll();
            notFull.signalAll();
        } finally {
            lock.unlock();
        }
        if (worker != null && Thread.currentThread() != worker) {
            boolean interrupted = false;
            while (true) {
                try {
                    worker.join();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        arena.close();
    }

    /// Background FIFO consumer loop that releases slots immediately after {@link #consumer} returns.
    private void runWorker() {
        while (true) {
            int slotIndex;
            IntRect bounds;
            MemorySegment slice;
            int stride;
            lock.lock();
            try {
                while (pendingCount == 0 && !closed) {
                    try {
                        notEmpty.await();
                    } catch (InterruptedException ignored) {
                        // Loop re-checks closed/pendingCount so the worker never exits with unreleased slots.
                    }
                }
                if (pendingCount == 0 && closed) {
                    return;
                }
                slotIndex = popPendingLocked();
                Slot slot = slots[slotIndex];
                bounds = slot.bounds;
                slice = slot.slice;
                stride = slot.strideBytes;
            } finally {
                lock.unlock();
            }

            @Nullable Throwable failure = null;
            try {
                consumer.consume(bounds, slice, stride, pixelLayout);
            } catch (Throwable t) {
                failure = t;
            }

            lock.lock();
            try {
                pushFreeLocked(slotIndex);
                inFlight--;
                if (failure != null && asyncFailure == null) {
                    asyncFailure = failure;
                }
                notFull.signalAll();
                if (inFlight == 0) {
                    drained.signalAll();
                }
            } finally {
                lock.unlock();
            }
        }
    }

    /// Pushes a slot index onto the free circular queue while holding {@link #lock}.
    private void pushFreeLocked(int index) {
        freeRing[freeTail] = index;
        freeTail = (freeTail + 1) % slotCount;
        freeCount++;
    }

    /// Pops a slot index from the free circular queue while holding {@link #lock}.
    private int popFreeLocked() {
        int index = freeRing[freeHead];
        freeHead = (freeHead + 1) % slotCount;
        freeCount--;
        return index;
    }

    /// Pushes a slot index onto the pending circular queue while holding {@link #lock}.
    private void pushPendingLocked(int index) {
        pendingRing[pendingTail] = index;
        pendingTail = (pendingTail + 1) % slotCount;
        pendingCount++;
    }

    /// Pops a slot index from the pending circular queue while holding {@link #lock}.
    private int popPendingLocked() {
        int index = pendingRing[pendingHead];
        pendingHead = (pendingHead + 1) % slotCount;
        pendingCount--;
        return index;
    }

    /// Rethrows {@link #asyncFailure} if present while holding {@link #lock}.
    private void rethrowFailureLocked() {
        if (asyncFailure != null) {
            throwUnchecked(asyncFailure);
        }
    }

    /// Propagates runtime/error failures directly and wraps checked exceptions concisely.
    private static void throwUnchecked(Throwable failure) {
        if (failure instanceof RuntimeException re) throw re;
        if (failure instanceof Error err) throw err;
        if (failure instanceof IOException io) throw new UncheckedIOException(io);
        throw new IllegalStateException("Async region transfer failed", failure);
    }
}
