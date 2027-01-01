package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;

/// Retained packed RGBA pixels with one exclusive, discardable write lease.
@NotNullByDefault
final class CanvasFrames extends RetainedSoftwareFrameBase {
    /// Owner of all writes and callbacks.
    private final WasmPlatformHost host;
    /// Synchronous receiver of the visible frame.
    private final RawFrameSink sink;
    /// Previous successful frame, used for rollback and clean pixels.
    private byte[] retained = new byte[0];
    /// Storage exposed to the current writer.
    private byte[] staging = new byte[0];
    /// Exclusive lease until closed or invalidated.
    private @Nullable Lease current;

    /// Binds the sink without allocating a pixel buffer.
    CanvasFrames(WasmPlatformHost host, RawFrameSink sink) {
        this.host = host;
        this.sink = sink;
    }

    /// Borrows retained pixels at a positive extent, stable until release.
    SoftwareFrame acquire(IntSize size) {
        if (current != null || isLeased()) throw new IllegalStateException("Canvas frame already leased");
        if (staging.length == 0) {
            int bytes = Math.multiplyExact(Math.toIntExact(size.pixelCount()), 4);
            retained = new byte[bytes];
            staging = new byte[bytes];
        }
        beginLease(size.width(), size.height());
        return current = new Lease(size, pendingSequence());
    }

    /// Whether an exclusive writer still owns the canvas.
    boolean leased() { return current != null; }

    /// Invalidates outstanding work and releases both buffers.
    void release() {
        current = null;
        if (isLeased()) abortLease();
        if (staging.length != 0) retained = staging = new byte[0];
    }

    /// Candidate frame for one canvas extent.
    @NotNullByDefault
    private final class Lease implements SoftwareFrame {
        /// Candidate submission sequence.
        private final long id;
        /// Extent at acquisition time.
        private final IntSize size;
        /// Borrowed pixels for this frame.
        private final MemorySegment pixels = MemorySegment.ofArray(staging);
        /// Rejects double presentation, including from the sink itself.
        private boolean submitted;
        /// Whether the sink accepted the pixels.
        private boolean committed;
        /// Number of bytes copied to maintain retained pixels.
        private long synced;

        /// Borrows the current staging buffer.
        Lease(IntSize size, long id) {
            this.size = size;
            this.id = id;
        }

        /// Physical width.
        @Override public int width() { return size.width(); }

        /// Physical height.
        @Override public int height() { return size.height(); }

        /// Packed RGBA row pitch.
        @Override public int strideBytes() { return width() * 4; }

        /// The canvas expects red first.
        @Override public boolean bgraOrder() { return false; }

        /// Submission sequence within the canvas.
        @Override public long frameId() { return id; }

        /// Bytes copied by the submission.
        @Override public long lastSyncedBytes() { return synced; }

        /// Rejects closed, submitted or superseded frames.
        private void checkWritable() {
            host.checkThread();
            if (current != this || submitted) throw new IllegalStateException("Inactive canvas frame");
        }

        /// Writable pixels until submission or retirement.
        @Override public MemorySegment pixels() {
            checkWritable();
            return pixels;
        }

        /// Sends the entire canvas.
        @Override public void present() { present((IntDamageRegion) null); }

        /// Sends a rectangular update, preserving pixels outside the rectangle.
        @Override public void present(@Nullable IntRect damage) {
            present(damage == null ? null : IntDamageRegion.of(damage));
        }

        /// Sends one coherent snapshot, preserving clean gaps within sparse damage.
        @Override public void present(@Nullable IntDamageRegion damage) {
            submit(damage, false);
        }

        /// Retains only the changed pixels when the writer preserved the rest.
        @Override public void presentExact(@Nullable IntDamageRegion damage) {
            submit(damage, true);
        }

        /// Publishes a coherent snapshot before advancing the retained baseline.
        private void submit(@Nullable IntDamageRegion damage, boolean exact) {
            checkWritable();
            submitted = true;
            @Nullable IntRect bounds = null;
            if (damage != null) {
                var extent = IntRect.ofSize(size);
                damage = damage.intersect(extent);
                bounds = damage.bounds();
                if (!exact) copy(IntDamageRegion.of(extent).subtract(damage), retained, staging);
            }
            if (bounds == null || !bounds.isEmpty()) {
                sink.onFrame(id, width(), height(), strideBytes(), false, pixels.asReadOnly(), bounds);
            }
            if (current != this) return;
            if (damage == null) {
                System.arraycopy(staging, 0, retained, 0, staging.length);
                synced = staging.length;
            } else {
                copy(damage, staging, retained);
            }
            commitLease();
            committed = true;
        }

        /// Copies exactly the specified rows between packed frames.
        private void copy(IntDamageRegion region, byte[] source, byte[] destination) {
            for (var rect : region.rects()) {
                int offset = rect.y() * strideBytes() + rect.x() * 4;
                for (int y = 0; y < rect.height(); y++, offset += strideBytes()) {
                    System.arraycopy(source, offset, destination, offset, rect.width() * 4);
                }
            }
            synced += region.totalPixels() * 4;
        }

        /// Rolls back abandoned writes and failed submissions.
        @Override public void close() {
            host.checkThread();
            if (current != this) return;
            current = null;
            if (!committed) {
                if (isLeased()) abortLease();
                System.arraycopy(retained, 0, staging, 0, staging.length);
            }
        }
    }
}
