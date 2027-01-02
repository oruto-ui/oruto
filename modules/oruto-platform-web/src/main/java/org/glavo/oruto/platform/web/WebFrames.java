package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retained surface with one outstanding frame and one accumulated region per viewer.
@NotNullByDefault
final class WebFrames extends RetainedSoftwareFrameBase implements SoftwarePresentCapability {
    /// Opcode 1 header: opcode + two 64-bit identities + six 32-bit dimensions + flags.
    static final int HEADER = 1 + 2 * Long.BYTES + 6 * Integer.BYTES + 1;
    /// Opcode 3 batch header: opcode + two 64-bit identities + two 32-bit dimensions + flags + rect count.
    private static final int BATCH_HEADER = 1 + 2 * Long.BYTES + 2 * Integer.BYTES + 1 + Short.BYTES;
    /// Opcode 3 per-rectangle entry header: x, y, width, height, and PNG payload length.
    private static final int ENTRY_HEADER = 5 * Integer.BYTES;
    /// Gap-pixel budget traded to avoid redundant PNG entries in a batch.
    private static final long MERGE_OVERHEAD_PIXELS = 4096L;
    /// Maximum number of rectangles sent in one atomic Opcode 3 batch.
    private static final int MAX_BATCH_RECTS = 8;
    /// Minimum covered-to-bounds ratio that collapses a multi-rect batch to its bounding box.
    private static final double BOUND_COLLAPSE_RATIO = 0.70;
    /// Explicit pure-Java PNG codec registry.
    static final ImageCodecRegistry CODECS =
            ImageCodecRegistry.builder().register(new org.glavo.oruto.image.png.PNGImageCodecProvider()).build();
    /// Active surface identity.
    final long surfaceId;
    /// Per-host encoder settings.
    final EncodeOptions options;
    /// Outstanding acknowledgments by tab.
    private final Map<Connection, Stream> viewers = new HashMap<>();
    /// Most recently presented extent.
    private IntRect full = IntRect.EMPTY;
    /// Last accepted pixels, isolated from an in-progress render.
    private byte[] retained = new byte[0];
    /// Writable surface, recycled after each successful presentation.
    private byte[] writable = new byte[0];
    /// Packed rows for subrectangle encoding.
    private byte[] scratch = new byte[0];
    /// At most one encoder per surface, even with several slow viewers.
    private boolean encoding;
    /// Suppresses raster replay until the first complete software repaint.
    private boolean gpu;
    /// Latest accepted frame.
    private long version;
    /// Monotonic packet sequence shared across streamed regions.
    private long nextRegionPacketId;
    /// Whether backing storage is suspended.
    private boolean suspended;
    /// Rejects later acquisitions.
    private boolean closed;

    /// Keeps transport backpressure independent across tabs and popups.
    @NotNullByDefault
    private static final class Stream {
        /// Zero while ready for a frame.
        long outstanding;
        /// Damage accumulated since the last transmission.
        IntDamageRegion pending = IntDamageRegion.EMPTY;
        /// Packets split from a single submission require distinct acknowledgments.
        long lastPacket;
        /// Whether the next transmission replaces the entire canvas.
        boolean reset;
    }

    /// Initializes one retained stream.
    WebFrames(long surfaceId, int compression) {
        this.surfaceId = surfaceId;
        options = EncodeOptions.builder().compressionLevel(compression).preserveMetadata(false).build();
    }

    /// Bounds client-directed memory requests before the renderer sees them.
    static boolean valid(int width, int height) {
        return width > 0 && height > 0 && width <= 16384 && height <= 16384 && (long) width * height <= 16777216;
    }

    /// Acquires the sole writer without blocking on a pending client acknowledgment.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (closed || gpu || suspended || isLeased() || !valid(width, height)) return null;
        var bounds = new IntRect(0, 0, width, height);
        if (!bounds.equals(full) || writable.length != retained.length) {
            writable = bounds.equals(full) ? retained.clone() : new byte[width * height * 4];
        }
        beginLease(width, height);
        return new Lease(bounds, pendingSequence(), MemorySegment.ofArray(writable));
    }

    /// A lease may be submitted once. Closing without submission restores the previous backing.
    @NotNullByDefault
    private final class Lease implements SoftwareFrame {
        /// Geometry at acquisition.
        private final IntRect bounds;
        /// Submission identity.
        private final long id;
        /// Writable pixels for this geometry.
        private final MemorySegment data;
        /// Whether the lease is retired.
        private boolean released;
        /// Whether the pixels were accepted.
        private boolean submitted;

        /// Captures geometry independently of subsequent resizing.
        Lease(IntRect bounds, long id, MemorySegment data) {
            this.bounds = bounds;
            this.id = id;
            this.data = data;
        }

        /// Writable RGBA data.
        @Override public MemorySegment pixels() {
            if (released || submitted) throw new IllegalStateException("Inactive frame");
            return data;
        }
        /// Physical width.
        @Override public int width() { return bounds.width(); }
        /// Physical height.
        @Override public int height() { return bounds.height(); }
        /// Bytes per row.
        @Override public int strideBytes() { return width() * 4; }
        /// RGBA channel order.
        @Override public boolean bgraOrder() { return false; }
        /// Monotonic identity.
        @Override public long frameId() { return id; }
        /// Submits the entire surface.
        @Override public void present() { present((IntRect) null); }

        /// Bytes retained on this submission.
        private long synced;
        /// Reports writes to the committed image.
        @Override public long lastSyncedBytes() { return synced; }
        /// Submits one rectangle.
        @Override public void present(@Nullable IntRect damage) {
            present(damage == null ? null : IntDamageRegion.of(damage));
        }
        /// Copies only completed rows, never exposing a partial write to a joining tab.
        @Override public void present(@Nullable IntDamageRegion damage) {
            synchronized (WebFrames.this) {
                if (released || submitted || closed) throw new IllegalStateException("Inactive frame");
                if (gpu || suspended || id != pendingSequence()) return;
                boolean resized = !bounds.equals(full);
                boolean reset = resized || damage == null;
                var area = reset ? IntDamageRegion.of(bounds) : damage.intersect(bounds);
                if (resized) retained = new byte[writable.length];
                full = bounds;
                submitted = true;
                if (area.isEmpty()) return;
                version = id;
                synced = area.totalPixels() * 4L;
                for (var tile : area.rects()) {
                    for (int y = tile.y(); y < tile.bottom(); y++) {
                        int at = y * strideBytes() + tile.x() * 4;
                        System.arraycopy(writable, at, retained, at, tile.width() * 4);
                    }
                }
                for (var entry : viewers.entrySet()) {
                    var stream = entry.getValue();
                    stream.pending = stream.pending.unionBounded(area);
                    stream.reset |= reset;
                    schedule(stream);
                }
            }
        }

        /// Discards any unpublished writes.
        @Override public void close() {
            synchronized (WebFrames.this) {
                if (released) return;
                released = true;
                if (submitted) commitLease();
                else {
                    abortLease();
                    writable = new byte[0];
                }
            }
        }
    }

    /// Provides a complete baseline before incremental updates.
    synchronized void attach(Connection peer) {
        var stream = new Stream();
        viewers.put(peer, stream);
        stream.reset = true;
        schedule(stream);
    }

    /// Releases the tab's pending region.
    synchronized void detach(Connection peer) { viewers.remove(peer); }

    /// Ignores duplicate or stale acknowledgments.
    synchronized void acknowledge(Connection peer, long id) {
        @Nullable var stream = viewers.get(peer);
        if (stream == null || id == 0 || id != stream.outstanding) return;
        stream.outstanding = 0;
        schedule(stream);
    }

    /// Schedules a bounded drain. Additional publications only expand pending damage.
    private void schedule(Stream stream) {
        if (encoding || stream.outstanding != 0 || full.isEmpty() || gpu || suspended || closed) return;
        if (!stream.reset && stream.pending.isEmpty()) return;
        encoding = true;
        Thread.startVirtualThread(this::drain);
    }

    /// The worker owns the packed rows until compression completes.
    @NotNullByDefault
    private record Snapshot(Connection peer, Stream stream, long id, IntRect size,
                            IntRect @Unmodifiable [] rects, int @Unmodifiable [] offsets,
                            boolean reset, byte[] rows) {}

    /// Copies only damaged rows under the publication lock.
    private synchronized @Nullable Snapshot take() {
        if (closed || suspended || gpu || full.isEmpty()) return null;
        for (var entry : viewers.entrySet()) {
            var stream = entry.getValue();
            if (stream.outstanding != 0) continue;
            var pending = stream.pending;
            if (!stream.reset && pending.isEmpty()) continue;
            IntRect[] rects;
            if (stream.reset) {
                rects = new IntRect[]{full};
            } else {
                var merged = pending.coalesceForTransfer(MERGE_OVERHEAD_PIXELS, MAX_BATCH_RECTS);
                var bounds = merged.bounds();
                if (merged.size() > 1 && merged.totalPixels() >= BOUND_COLLAPSE_RATIO * bounds.width() * bounds.height()) {
                    rects = new IntRect[]{bounds};
                } else {
                    rects = merged.rects().toArray(IntRect[]::new);
                }
            }
            int[] offsets = new int[rects.length];
            int totalBytes = 0;
            for (int i = 0; i < rects.length; i++) {
                offsets[i] = totalBytes;
                totalBytes = Math.addExact(totalBytes,
                        Math.multiplyExact(Math.multiplyExact(rects[i].width(), rects[i].height()), 4));
            }
            if (scratch.length < totalBytes) scratch = new byte[totalBytes];
            for (int i = 0; i < rects.length; i++) {
                var r = rects[i];
                int stride = r.width() * 4;
                int base = offsets[i];
                for (int row = 0; row < r.height(); row++) {
                    int at = ((row + r.y()) * full.width() + r.x()) * 4;
                    System.arraycopy(retained, at, scratch, base + row * stride, stride);
                }
            }
            stream.lastPacket = Math.max(version, stream.lastPacket + 1);
            var snapshot = new Snapshot(entry.getKey(), stream, stream.lastPacket, full,
                    rects, offsets, stream.reset, scratch);
            stream.pending = IntDamageRegion.EMPTY;
            stream.reset = false;
            stream.outstanding = stream.lastPacket;
            return snapshot;
        }
        return null;
    }

    /// Compresses outside the lock. Only the nonblocking queue handoff races a mode switch.
    private void drain() {
        try {
            for (@Nullable Snapshot frame; (frame = take()) != null;) {
                var bytes = packet(frame);
                synchronized (this) {
                    if (viewers.get(frame.peer) == frame.stream && frame.stream.outstanding == frame.id) {
                        frame.peer.binary(bytes);
                    }
                }
            }
        } finally {
            synchronized (this) {
                encoding = false;
                for (var stream : viewers.values()) schedule(stream);
            }
        }
    }

    /// Encodes top-down rows as Opcode 1 (single rectangle) or Opcode 3 (atomic multi-rectangle batch).
    private byte @Unmodifiable [] packet(Snapshot frame) {
        var base = MemorySegment.ofArray(frame.rows);
        if (frame.rects.length == 1) {
            var tile = frame.rects[0];
            long byteLen = (long) tile.width() * tile.height() * 4;
            try (var pixels = PixelBuffer.wrapBorrowed(base.asSlice(frame.offsets[0], byteLen),
                    tile.width(), tile.height(), tile.width() * 4,
                    PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
                var png = CODECS.encodeToBytes(ImageFormat.PNG, pixels, options);
                return ByteBuffer.allocate(HEADER + png.length).put((byte) 1).putLong(surfaceId).putLong(frame.id)
                        .putInt(frame.size.width()).putInt(frame.size.height()).putInt(tile.x()).putInt(tile.y())
                        .putInt(tile.width()).putInt(tile.height()).put((byte) (frame.reset ? 1 : 0)).put(png).array();
            }
        }
        int count = frame.rects.length;
        byte[][] pngs = new byte[count][];
        int totalSize = BATCH_HEADER;
        for (int i = 0; i < count; i++) {
            var r = frame.rects[i];
            long byteLen = (long) r.width() * r.height() * 4;
            try (var pixels = PixelBuffer.wrapBorrowed(base.asSlice(frame.offsets[i], byteLen),
                    r.width(), r.height(), r.width() * 4,
                    PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
                pngs[i] = CODECS.encodeToBytes(ImageFormat.PNG, pixels, options);
            }
            totalSize = Math.addExact(totalSize, Math.addExact(ENTRY_HEADER, pngs[i].length));
        }
        var buffer = ByteBuffer.allocate(totalSize);
        buffer.put((byte) 3).putLong(surfaceId).putLong(frame.id)
                .putInt(frame.size.width()).putInt(frame.size.height())
                .put((byte) (frame.reset ? 1 : 0)).putShort((short) count);
        for (int i = 0; i < count; i++) {
            var r = frame.rects[i];
            buffer.putInt(r.x()).putInt(r.y()).putInt(r.width()).putInt(r.height())
                    .putInt(pngs[i].length).put(pngs[i]);
        }
        return buffer.array();
    }

    /// Invalidates queued PNGs on either side of a device transition.
    synchronized void gpuActive(boolean active) {
        if (gpu == active) return;
        gpu = active;
        invalidate();
    }

    /// Abandons all baselines and acknowledgements without retaining viewer pixels.
    private void invalidate() {
        advanceSequence();
        full = IntRect.EMPTY;
        retained = writable = scratch = new byte[0];
        for (var stream : viewers.values()) {
            stream.outstanding = 0;
            stream.pending = IntDamageRegion.EMPTY;
            stream.reset = true;
        }
    }

    /// Drops all retained pixels and invalidates any outstanding writer.
    synchronized void hibernate() {
        suspended = true;
        invalidate();
    }

    /// Allows lazy allocation on the first resumed presentation.
    synchronized void resume() { suspended = false; }

    /// Returns whether region streaming is currently blocked by closure, suspension, or active GPU mode.
    synchronized boolean isRegionBlocked() {
        return closed || gpu || suspended;
    }

    /// Reserves the next monotonic packet ID and captures whether the frame resizes the backing store.
    synchronized long beginRegionPacket(int frameWidth, int frameHeight) {
        if (closed || gpu || suspended) return -1L;
        nextRegionPacketId = Math.max(nextRegionPacketId, version) + 1;
        version = nextRegionPacketId;
        var nextFull = new IntRect(0, 0, frameWidth, frameHeight);
        if (!nextFull.equals(full)) {
            retained = new byte[Math.multiplyExact(Math.multiplyExact(frameWidth, frameHeight), 4)];
            full = nextFull;
        }
        return nextRegionPacketId;
    }

    /// Copies a completed streamed region into retained backing storage and broadcasts its encoded packet.
    synchronized void deliverRegionPacket(IntRect rect, MemorySegment pixels, int strideBytes,
                                          int frameWidth, int frameHeight, byte @Unmodifiable [] packet) {
        if (closed || gpu || suspended) return;
        var nextFull = new IntRect(0, 0, frameWidth, frameHeight);
        if (!nextFull.equals(full)) {
            retained = new byte[Math.multiplyExact(Math.multiplyExact(frameWidth, frameHeight), 4)];
            full = nextFull;
        }
        int dstRowBytes = frameWidth * 4;
        int copyBytes = rect.width() * 4;
        var retainedSegment = MemorySegment.ofArray(retained);
        for (int row = 0; row < rect.height(); row++) {
            MemorySegment.copy(pixels, (long) row * strideBytes,
                    retainedSegment, (long) (rect.y() + row) * dstRowBytes + rect.x() * 4L, copyBytes);
        }
        for (var peer : viewers.keySet()) {
            peer.binary(packet);
        }
    }

    /// Retires backing storage and all tab bindings.
    synchronized void close() {
        closed = true;
        viewers.clear();
        retained = writable = scratch = new byte[0];
    }
}
