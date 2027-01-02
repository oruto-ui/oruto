package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/// A retaining display with one confined or shared buffer, or two alternating DMA buffers.
@NotNullByDefault
final class RegionRecorder implements SoftwareRegionSession {
    /// Physical canvas dimensions.
    private final int width, height;
    /// Required transfer limits.
    private final SoftwareRegionConstraints constraints;
    /// Simulated display memory independent of transfer storage.
    final byte[] image;
    /// Submitted rectangles, in order of acquisition.
    final List<IntRect> acquired = new ArrayList<>();
    /// Optional native storage confined to the calling thread.
    private final @Nullable Arena arena;
    /// Current transfer buffers.
    private final MemorySegment[] buffers;
    /// Last pending transfer per buffer.
    private final CompletableFuture<?>[] pending;
    /// Last committed coverage.
    @Nullable IntDamageRegion damage;
    /// Whether commit completed.
    boolean committed;
    /// Whether the session closed.
    boolean closed;
    /// Whether storage is still borrowed.
    boolean leased;
    /// Simulates invalidation on the second borrow.
    boolean invalidate;
    /// Simulates an upload failure on the second submission.
    boolean failUpload;
    /// Number of bytes delivered to the display.
    private long synced;

    /// Creates a bounded transfer pool for one frame.
    RegionRecorder(int width, int height, SoftwareRegionConstraints constraints, boolean confined, boolean async) {
        this.width = width;
        this.height = height;
        this.constraints = constraints;
        image = new byte[constraints.pixelLayout().packedRowBytes(width) * height];
        arena = confined ? Arena.ofConfined() : null;
        buffers = new MemorySegment[async ? 2 : 1];
        pending = new CompletableFuture<?>[buffers.length];
        for (int i = 0; i < buffers.length; i++) {
            int size = constraints.maxRegionBytes();
            buffers[i] = arena == null ? MemorySegment.ofArray(new byte[size]) : arena.allocate(size);
            pending[i] = CompletableFuture.completedFuture(null);
        }
    }

    /// Single frame under test.
    @Override public long frameId() { return 1; }
    /// Display width.
    @Override public int width() { return width; }
    /// Display height.
    @Override public int height() { return height; }
    /// Transfer limits.
    @Override public SoftwareRegionConstraints constraints() { return constraints; }
    /// Cumulative payload size.
    @Override public long lastSyncedBytes() { return synced; }

    /// Checks every request for disjointness, alignment, size, and exclusive use.
    @Override public @Nullable SoftwareRegion acquireRegion(IntRect rect) {
        assertFalse(closed || committed || leased);
        if (invalidate && acquired.size() == 1) return null;
        assertEquals(0, rect.x() % constraints.alignX());
        assertEquals(0, rect.y() % constraints.alignY());
        assertTrue(rect.right() == width || rect.right() % constraints.alignX() == 0);
        assertTrue(rect.bottom() == height || rect.bottom() % constraints.alignY() == 0);
        assertTrue(!rect.isEmpty() && rect.right() <= width && rect.bottom() <= height);
        assertTrue(constraints.maxRegionWidth() == 0 || rect.width() <= constraints.maxRegionWidth());
        assertTrue(constraints.maxRegionHeight() == 0 || rect.height() <= constraints.maxRegionHeight());
        for (var other : acquired) assertTrue(other.intersect(rect).isEmpty());
        int index = acquired.size() % buffers.length;
        pending[index].join();
        acquired.add(rect);
        leased = true;
        return new Lease(rect, index);
    }

    /// One possibly padded region.
    @NotNullByDefault
    private final class Lease implements SoftwareRegion {
        /// Physical destination.
        private final IntRect rect;
        /// Alternating transfer buffer.
        private final int index;
        /// Stride including optional padding.
        private final int stride;
        /// Current transfer span.
        private final MemorySegment pixels;
        /// Prevents duplicate submissions.
        private boolean submitted;

        /// Poisons storage to detect skipped pixels or use before transfer completion.
        Lease(IntRect rect, int index) {
            this.rect = rect;
            this.index = index;
            int bytes = pixelLayout().packedRowBytes(rect.width());
            assertTrue((long) bytes * rect.height() <= constraints.maxRegionBytes());
            stride = (bytes + 4L) * rect.height() <= constraints.maxRegionBytes() ? bytes + 4 : bytes;
            pixels = buffers[index].asSlice(0, (long) stride * rect.height()).fill((byte) 73);
        }

        /// Requested rectangle.
        @Override public IntRect bounds() { return rect; }
        /// Borrowed span.
        @Override public MemorySegment pixels() { return pixels; }
        /// Physical row spacing.
        @Override public int strideBytes() { return stride; }
        /// Agreed format.
        @Override public SoftwarePixelLayout pixelLayout() { return constraints.pixelLayout(); }

        /// Submits synchronously or schedules a background copy before returning.
        @Override public void present() {
            assertTrue(leased && !submitted);
            submitted = true;
            if (failUpload && acquired.size() == 2) throw new IllegalStateException("Transfer failed");
            synced += (long) pixelLayout().packedRowBytes(rect.width()) * rect.height();
            if (buffers.length == 1) transfer();
            else pending[index] = CompletableFuture.runAsync(this::transfer);
        }

        /// Copies packed rows into their final destination.
        private void transfer() {
            var layout = pixelLayout();
            int rowBytes = layout.packedRowBytes(rect.width());
            int dstStride = layout.packedRowBytes(width);
            int dstXBytes = layout.isSubByte()
                    ? (rect.x() / layout.requiredXAlignment())
                    : rect.x() * layout.bytesPerPixel();
            for (int y = 0; y < rect.height(); y++) {
                MemorySegment.copy(pixels, (long) y * stride, MemorySegment.ofArray(image),
                        (long) (rect.y() + y) * dstStride + dstXBytes, rowBytes);
            }
        }

        /// Allows a new lease even when a transfer is pending.
        @Override public void close() { leased = false; }
    }

    /// Waits for the final transfers before marking the frame complete.
    @Override public void commitFrame(@Nullable IntDamageRegion damage) {
        assertFalse(leased || closed || committed);
        CompletableFuture.allOf(pending).join();
        this.damage = damage;
        committed = true;
    }

    /// Drains abandoned transfers and releases native storage.
    @Override public void close() {
        assertFalse(leased);
        CompletableFuture.allOf(pending).join();
        if (arena != null) arena.close();
        closed = true;
    }
}
