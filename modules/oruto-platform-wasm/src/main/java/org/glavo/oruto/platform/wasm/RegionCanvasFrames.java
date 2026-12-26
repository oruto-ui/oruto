package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegion;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.glavo.oruto.spi.surface.SoftwareRegionSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;

/// Streams into a retaining canvas through one reusable RGBA transfer buffer.
@NotNullByDefault
final class RegionCanvasFrames {
    /// Maximum packed bytes per upload.
    static final int BUDGET = 256 * 1024;
    /// Default gap-pixel budget (two 32x32 tiles) traded to cut redundant Canvas 2D transfers.
    static final long MERGE_OVERHEAD_PIXELS = 2048L;
    /// Browser thread owner.
    private final WasmPlatformHost host;
    /// Consumes the borrowed bytes before returning.
    private final WasmPlatformHost.RegionSink sink;
    /// Heap storage, allocated on first write.
    private MemorySegment buffer = MemorySegment.NULL;
    /// Valid until close or a change of canvas generation.
    private @Nullable Session current;
    /// Next successful begin receives a new identifier, including after aborts.
    private long sequence;
    /// A partially uploaded frame cannot be used as a retained baseline.
    private boolean needsFullRepaint = true;

    /// Binds the receiving canvas without allocating pixels.
    RegionCanvasFrames(WasmPlatformHost host, WasmPlatformHost.RegionSink sink) {
        this.host = host;
        this.sink = sink;
    }

    /// Whether an exclusive writer still owns the canvas.
    boolean leased() { return current != null; }

    /// Opens the next frame on a nonempty canvas.
    SoftwareRegionSession begin(IntSize size) {
        if (leased()) throw new IllegalStateException("Canvas frame already leased");
        return current = new Session(size);
    }

    /// Retires outstanding leases and forgets both storage and retained damage.
    void release() {
        current = null;
        buffer = MemorySegment.NULL;
        needsFullRepaint = true;
    }

    /// A single canvas generation and its sequential writes.
    @NotNullByDefault
    private final class Session implements SoftwareRegionSession {
        /// Monotonic request identifier.
        private final long id = ++sequence;
        /// Canvas extent at acquisition.
        private final IntSize size;
        /// Retention is fixed at frame entry.
        private final SoftwareRegionConstraints limits = new SoftwareRegionConstraints(BUDGET, 0, 0,
                SoftwarePixelLayout.RGBA8_UNORM, false, false, !needsFullRepaint, MERGE_OVERHEAD_PIXELS, 0);
        /// The single pending transfer.
        private @Nullable Lease lease;
        /// Number of payload bytes delivered to the sink.
        private long synced;
        /// Whether all writes were accepted.
        private boolean committed;
        /// A failed upload prevents committing this frame.
        private boolean failed;

        /// Captures the extent until invalidation.
        Session(IntSize size) { this.size = size; }

        /// Frame sequence number.
        @Override public long frameId() { return id; }
        /// Full canvas width.
        @Override public int width() { return size.width(); }
        /// Full canvas height.
        @Override public int height() { return size.height(); }
        /// Transfer limits at acquisition.
        @Override public SoftwareRegionConstraints constraints() { return limits; }
        /// Bytes synchronously uploaded.
        @Override public long lastSyncedBytes() { return synced; }

        /// Requires the previous transfer to have finished.
        private void checkOpen() {
            host.checkThread();
            if (committed || failed || lease != null) throw new IllegalStateException("Canvas session not writable");
        }

        /// Borrows only the requested span of the shared transfer buffer.
        @Override public @Nullable SoftwareRegion acquireRegion(IntRect rect) {
            host.checkThread();
            if (current != this) return null;
            checkOpen();
            long pixels = (long) rect.width() * rect.height();
            if (rect.isEmpty() || rect.x() < 0 || rect.y() < 0 || rect.right() > width() || rect.bottom() > height()
                    || ((rect.x() | rect.y()) & 31) != 0 || pixels > BUDGET / 4) {
                throw new IllegalArgumentException("Invalid canvas region");
            }
            if (buffer.byteSize() == 0) {
                buffer = MemorySegment.ofArray(new byte[(int) Math.min(BUDGET / 4, size.pixelCount()) * 4]);
            }
            return lease = new Lease(rect);
        }

        /// Makes the uploaded canvas the baseline for future sparse transfers.
        @Override public void commitFrame(@Nullable IntDamageRegion damage) {
            checkOpen();
            if (current != this) throw new IllegalStateException("Canvas session invalidated");
            committed = true;
            if (synced != 0) needsFullRepaint = false;
        }

        /// Aborted synchronous writes require a full repaint on the next frame.
        @Override public void close() {
            host.checkThread();
            if (current != this) return;
            if (!committed) needsFullRepaint = true;
            current = null;
            lease = null;
        }

        /// Exclusive write access ending on upload or close.
        @NotNullByDefault
        private final class Lease implements SoftwareRegion {
            /// Physical destination.
            private final IntRect bounds;
            /// Prevents repeated submission and writes after upload.
            private boolean submitted;

            /// Leases a rectangle of the session's transfer storage.
            Lease(IntRect bounds) { this.bounds = bounds; }

            /// Physical canvas rectangle.
            @Override public IntRect bounds() { return bounds; }
            /// Packed RGBA rows.
            @Override public int strideBytes() { return bounds.width() * 4; }
            /// Red-first, premultiplied pixels.
            @Override public SoftwarePixelLayout pixelLayout() { return limits.pixelLayout(); }

            /// Checks generation and exclusive ownership before every borrow.
            @Override public MemorySegment pixels() {
                host.checkThread();
                if (current != Session.this || lease != this || submitted) {
                    throw new IllegalStateException("Inactive canvas region");
                }
                return buffer.asSlice(0, (long) strideBytes() * bounds.height());
            }

            /// Uploads the region synchronously before the next borrow.
            @Override public void present() {
                var pixels = pixels();
                submitted = true;
                failed = true;
                sink.onRegion(id, width(), height(), bounds, strideBytes(), pixels.asReadOnly());
                synced += pixels.byteSize();
                failed = false;
            }

            /// Retires this write without invalidating any subsequent lease.
            @Override public void close() {
                host.checkThread();
                if (lease == this) lease = null;
            }
        }
    }
}
