package org.glavo.oruto.platform.web;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.protocol.WebRasterEncoder;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareCopyRect;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRefreshHint;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retained surface with one outstanding frame, adaptive Planar+LZ4/Deflate encoding,
/// parallel multi-rectangle batching, and safe {@code CopyRect} scroll blits per viewer.
@NotNullByDefault
final class WebFrames extends RetainedSoftwareFrameBase implements SoftwarePresentCapability {
    /// Unified Opcode 1 frame header length in bytes.
    static final int HEADER = WebRasterEncoder.FRAME_HEADER_BYTES;
    /// Gap-pixel budget traded to avoid redundant rectangle entries in one batch.
    private static final long MERGE_OVERHEAD_PIXELS = 4096L;
    /// Maximum number of rectangles sent in one atomic Opcode 1 batch.
    private static final int MAX_BATCH_RECTS = 8;
    /// Minimum covered-to-bounds ratio that collapses a multi-rect batch to its bounding box.
    private static final double BOUND_COLLAPSE_RATIO = 0.70;
    /// Total dirty-pixel threshold at or above which multi-rectangle batches encode in parallel.
    static final long PARALLEL_MIN_PIXELS = 16_384L;
    /// Maximum number of worker tasks encoding a single frame batch concurrently.
    private static final int MAX_ENCODE_WORKERS = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors()));
    /// EWMA smoothing factor for viewer throughput estimates.
    private static final double EWMA_ALPHA = 0.35;
    /// Throughput ceiling below which {@code AUTO} switches large rects to {@code PLANAR_DEFLATE} (1.5 MiB/s).
    static final double LOW_BANDWIDTH_BYTES_PER_SEC = 1.5 * 1024.0 * 1024.0;
    /// Throughput floor at which {@code AUTO} returns to {@code PLANAR_LZ4} (2.5 MiB/s).
    static final double RECOVERY_BANDWIDTH_BYTES_PER_SEC = 2.5 * 1024.0 * 1024.0;
    /// Consecutive multi-frame ACK backlogs required to activate compact mode in {@code AUTO}.
    static final int BACKLOG_COMPACT_THRESHOLD = 3;
    /// Minimum encoded packet size eligible for EWMA throughput sampling so tiny packets do not measure pure RTT.
    private static final long MIN_THROUGHPUT_SAMPLE_BYTES = 4096L;
    /// Fast ACK latency ceiling below which small packets decay temporary backlog counts.
    private static final long FAST_ACK_NANOS = 50_000_000L;
    /// Daemon counter for the shared raster encode pool.
    private static final AtomicInteger WORKER_IDS = new AtomicInteger();
    /// Shared bounded daemon executor for parallel multi-rectangle encoding.
    private static final ExecutorService ENCODE_EXECUTOR = Executors.newFixedThreadPool(
            MAX_ENCODE_WORKERS,
            r -> {
                var t = new Thread(r, "oruto-web-raster-enc-" + WORKER_IDS.incrementAndGet());
                t.setDaemon(true);
                return t;
            });

    /// Active surface identity.
    final long surfaceId;
    /// Configured raster compression mode.
    final WebRasterCompressionMode compressionMode;
    /// Deflate compression level (`0..9`) used strictly when {@code PLANAR_DEFLATE} is active.
    final int deflateLevel;
    /// Reusable per-worker encoder pool avoiding steady-state scratch allocation.
    private final ConcurrentLinkedQueue<WebRasterEncoder> encoderPool = new ConcurrentLinkedQueue<>();
    /// Outstanding acknowledgments by tab.
    private final Map<Connection, Stream> viewers = new HashMap<>();
    /// Most recently presented extent.
    private IntRect full = IntRect.EMPTY;
    /// Last accepted pixels, isolated from an in-progress render.
    private byte[] retained = new byte[0];
    /// Writable surface, recycled after each successful presentation.
    private byte[] writable = new byte[0];
    /// Packed rows owned by the active drain worker until encoding completes.
    private byte[] scratch = new byte[0];
    /// At most one drain worker per surface, even with several slow viewers.
    private boolean encoding;
    /// Suppresses raster replay until the first complete software repaint.
    private boolean gpu;
    /// Latest accepted frame version.
    private long version;
    /// Monotonic packet sequence shared across streamed regions.
    private long nextRegionPacketId;
    /// Whether backing storage is suspended.
    private boolean suspended;
    /// Rejects later acquisitions.
    private boolean closed;

    /// Keeps transport backpressure, baseline version, and adaptive codec state independent per viewer.
    @NotNullByDefault
    private static final class Stream {
        /// Zero while ready for a frame.
        long outstanding;
        /// Damage accumulated since the last transmission.
        IntDamageRegion pending = IntDamageRegion.EMPTY;
        /// Pending safe scroll blits valid only against {@link #lastVersion}.
        @Unmodifiable List<SoftwareCopyRect> copyRects = List.of();
        /// Packets split from a single submission require distinct acknowledgments.
        long lastPacket;
        /// Exact accepted frame version present (or in flight) on this viewer's canvas.
        long lastVersion;
        /// Whether the next transmission replaces the entire canvas.
        boolean reset;
        /// Whether the viewer advertised native {@code DecompressionStream("deflate-raw")} support.
        boolean deflateRaw;
        /// Monotonic send timestamp for the currently outstanding packet.
        long lastSentNanos;
        /// Encoded wire size of the currently outstanding packet.
        long lastSentBytes;
        /// Exponentially weighted viewer throughput in bytes per second.
        double ewmaBytesPerSec;
        /// Repeated multi-frame backlog counter triggering compact mode under congestion.
        int ackBacklogCount;
        /// Hysteresis state selecting {@code PLANAR_DEFLATE} for large rects in {@code AUTO} mode.
        boolean compactActive;
    }

    /// Initializes one retained stream with the given compression policy.
    WebFrames(long surfaceId, WebRasterCompressionMode compressionMode, int deflateLevel) {
        this.surfaceId = surfaceId;
        this.compressionMode = compressionMode;
        this.deflateLevel = deflateLevel;
    }

    /// Bounds client-directed memory requests before the renderer sees them.
    static boolean valid(int width, int height) {
        return width > 0 && height > 0 && width <= 16384 && height <= 16384 && (long) width * height <= 16777216;
    }

    /// Selects the wire encoding for a single rectangle given mode, client support, and congestion state.
    static int selectEncoding(WebRasterCompressionMode mode, int pixelCount,
                              boolean deflateRaw, boolean compactActive) {
        if (pixelCount <= WebRasterEncoder.TINY_RECT_MAX_PIXELS) {
            return WebRasterEncoder.ENCODING_RAW_RGBA;
        }
        return switch (mode) {
            case FAST -> WebRasterEncoder.ENCODING_PLANAR_LZ4;
            case COMPACT -> deflateRaw
                    ? WebRasterEncoder.ENCODING_PLANAR_DEFLATE
                    : WebRasterEncoder.ENCODING_PLANAR_LZ4;
            case AUTO -> compactActive && deflateRaw && pixelCount >= WebRasterEncoder.DEFLATE_MIN_PIXELS
                    ? WebRasterEncoder.ENCODING_PLANAR_DEFLATE
                    : WebRasterEncoder.ENCODING_PLANAR_LZ4;
        };
    }

    /// Borrows a reusable {@link WebRasterEncoder} from this surface's pool.
    WebRasterEncoder borrowEncoder() {
        @Nullable WebRasterEncoder enc = encoderPool.poll();
        return enc != null ? enc : new WebRasterEncoder();
    }

    /// Returns a borrowed {@link WebRasterEncoder} to this surface's pool.
    void returnEncoder(WebRasterEncoder encoder) {
        encoderPool.offer(encoder);
    }

    /// Acquires the sole writer without blocking on a pending client acknowledgment.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (closed || gpu || suspended || isLeased() || !valid(width, height)) return null;
        var bounds = new IntRect(0, 0, width, height);
        if (!bounds.equals(full) || writable.length != retained.length) {
            writable = bounds.equals(full) ? retained.clone() : new byte[width * height * 4];
        }
        beginLease(width, height);
        return new Lease(bounds, pendingSequence(), MemorySegment.ofArray(writable), bounds.equals(full) && version > 0);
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
        /// Whether {@link #data} was initialized from the exact previous retained frame.
        private final boolean hasPreviousBaseline;
        /// Whether the lease is retired.
        private boolean released;
        /// Whether the pixels were accepted.
        private boolean submitted;
        /// Bytes retained on this submission.
        private long synced;

        /// Captures geometry independently of subsequent resizing.
        Lease(IntRect bounds, long id, MemorySegment data, boolean hasPreviousBaseline) {
            this.bounds = bounds;
            this.id = id;
            this.data = data;
            this.hasPreviousBaseline = hasPreviousBaseline;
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
        /// Supports in-place scroll blits when acquired from a valid retained baseline.
        @Override public boolean supportsCopyRect() { return hasPreviousBaseline && !released && !submitted; }
        /// Submits the entire surface.
        @Override public void present() { present((IntRect) null); }
        /// Reports writes to the committed image.
        @Override public long lastSyncedBytes() { return synced; }
        /// Submits one rectangle.
        @Override public void present(@Nullable IntRect damage) {
            present(damage == null ? null : IntDamageRegion.of(damage));
        }
        /// Copies only completed rows, never exposing a partial write to a joining tab.
        @Override public void present(@Nullable IntDamageRegion damage) {
            present(damage, List.of());
        }
        /// Submits post-blit damage along with optional preceding in-place copy blits.
        @Override public void present(@Nullable IntDamageRegion damage,
                                      @Unmodifiable List<SoftwareCopyRect> copyRects) {
            submit(damage, copyRects);
        }
        /// Submits exact post-blit writes with a refresh hint and optional copy blits.
        @Override public void presentExact(@Nullable IntDamageRegion damage,
                                           SoftwareRefreshHint hint,
                                           @Unmodifiable List<SoftwareCopyRect> copyRects) {
            submit(damage, copyRects);
        }

        /// Applies optional scroll blits and post-blit dirty rows atomically under the frame monitor.
        private void submit(@Nullable IntDamageRegion damage, @Unmodifiable List<SoftwareCopyRect> copyRects) {
            synchronized (WebFrames.this) {
                if (released || submitted || closed) throw new IllegalStateException("Inactive frame");
                if (gpu || suspended || id != pendingSequence()) return;
                long previousVersion = version;
                boolean resized = !bounds.equals(full);
                boolean reset = resized || damage == null;
                var area = reset ? IntDamageRegion.of(bounds) : damage.intersect(bounds);
                List<SoftwareCopyRect> validCopies = List.of();
                if (!resized && !reset && !copyRects.isEmpty() && hasPreviousBaseline) {
                    var filtered = new ArrayList<SoftwareCopyRect>(copyRects.size());
                    for (var cr : copyRects) {
                        if (!cr.isEmpty() && cr.within(width(), height())) filtered.add(cr);
                    }
                    if (!filtered.isEmpty()) validCopies = List.copyOf(filtered);
                }
                if (resized) retained = new byte[writable.length];
                full = bounds;
                submitted = true;
                if (area.isEmpty() && validCopies.isEmpty()) return;
                version = id;
                synced = area.totalPixels() * 4L;
                if (!validCopies.isEmpty()) {
                    applyCopyRects(retained, strideBytes(), validCopies);
                }
                for (var tile : area.rects()) {
                    for (int y = tile.y(); y < tile.bottom(); y++) {
                        int at = y * strideBytes() + tile.x() * 4;
                        System.arraycopy(writable, at, retained, at, tile.width() * 4);
                    }
                }
                for (var entry : viewers.entrySet()) {
                    var stream = entry.getValue();
                    boolean syncedViewer = !validCopies.isEmpty()
                            && stream.outstanding == 0
                            && !stream.reset
                            && stream.pending.isEmpty()
                            && stream.copyRects.isEmpty()
                            && stream.lastVersion == previousVersion
                            && !reset;
                    if (syncedViewer) {
                        stream.copyRects = validCopies;
                        stream.pending = area;
                    } else {
                        if (stream.outstanding != 0) {
                            stream.ackBacklogCount = Math.min(6, stream.ackBacklogCount + 1);
                            if (stream.ackBacklogCount >= BACKLOG_COMPACT_THRESHOLD) {
                                stream.compactActive = true;
                            }
                        }
                        if (!stream.copyRects.isEmpty()) {
                            for (var oldCr : stream.copyRects) {
                                stream.pending = stream.pending.unionBounded(IntDamageRegion.of(oldCr.destinationRect()));
                            }
                            stream.copyRects = List.of();
                        }
                        if (!validCopies.isEmpty()) {
                            for (var cr : validCopies) {
                                stream.pending = stream.pending.unionBounded(IntDamageRegion.of(cr.destinationRect()));
                            }
                        }
                        stream.pending = stream.pending.unionBounded(area);
                        stream.reset |= reset;
                    }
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

    /// Executes overlapping-safe in-place copy blits on a packed RGBA8 backing buffer.
    private static void applyCopyRects(byte[] buffer, int strideBytes, List<SoftwareCopyRect> copyRects) {
        for (var cr : copyRects) {
            int rowBytes = cr.width() * 4;
            if (cr.dstY() > cr.srcY()) {
                for (int row = cr.height() - 1; row >= 0; row--) {
                    int srcOff = (cr.srcY() + row) * strideBytes + cr.srcX() * 4;
                    int dstOff = (cr.dstY() + row) * strideBytes + cr.dstX() * 4;
                    System.arraycopy(buffer, srcOff, buffer, dstOff, rowBytes);
                }
            } else {
                for (int row = 0; row < cr.height(); row++) {
                    int srcOff = (cr.srcY() + row) * strideBytes + cr.srcX() * 4;
                    int dstOff = (cr.dstY() + row) * strideBytes + cr.dstX() * 4;
                    System.arraycopy(buffer, srcOff, buffer, dstOff, rowBytes);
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

    /// Records viewer-advertised codec capabilities independently of GPU negotiation.
    synchronized void updateClientCaps(Connection peer, boolean deflateRaw) {
        @Nullable var stream = viewers.get(peer);
        if (stream != null) stream.deflateRaw = deflateRaw;
    }

    /// Reports whether {@code AUTO} adaptive mode currently selects {@code PLANAR_DEFLATE} for a viewer.
    synchronized boolean isCompactActive(Connection peer) {
        @Nullable var stream = viewers.get(peer);
        return stream != null && stream.compactActive;
    }

    /// Returns the EWMA throughput in bytes per second observed for a viewer.
    synchronized double ewmaBytesPerSec(Connection peer) {
        @Nullable var stream = viewers.get(peer);
        return stream == null ? 0.0 : stream.ewmaBytesPerSec;
    }

    /// Ignores duplicate or stale acknowledgments and updates EWMA throughput estimates.
    synchronized void acknowledge(Connection peer, long id) {
        acknowledge(peer, id, System.nanoTime());
    }

    /// Updates throughput and hysteresis state using an explicit monotonic ACK timestamp.
    synchronized void acknowledge(Connection peer, long id, long nowNanos) {
        @Nullable var stream = viewers.get(peer);
        if (stream == null || id == 0 || id != stream.outstanding) return;
        if (stream.lastSentBytes > 0 && stream.lastSentNanos > 0) {
            long elapsedNanos = Math.max(1L, nowNanos - stream.lastSentNanos);
            if (stream.lastSentBytes >= MIN_THROUGHPUT_SAMPLE_BYTES) {
                double sample = stream.lastSentBytes * 1_000_000_000.0 / elapsedNanos;
                stream.ewmaBytesPerSec = stream.ewmaBytesPerSec == 0.0
                        ? sample
                        : stream.ewmaBytesPerSec * (1.0 - EWMA_ALPHA) + sample * EWMA_ALPHA;
                if (stream.ewmaBytesPerSec < LOW_BANDWIDTH_BYTES_PER_SEC) {
                    stream.compactActive = true;
                } else if (stream.ewmaBytesPerSec >= RECOVERY_BANDWIDTH_BYTES_PER_SEC) {
                    if (stream.ackBacklogCount > 0) stream.ackBacklogCount--;
                    if (stream.ackBacklogCount == 0) stream.compactActive = false;
                }
            } else if (elapsedNanos < FAST_ACK_NANOS && stream.ackBacklogCount > 0) {
                // Small well-compressed frames completed promptly without congestion.
                stream.ackBacklogCount--;
                if (stream.ackBacklogCount == 0
                        && (stream.ewmaBytesPerSec == 0.0 || stream.ewmaBytesPerSec >= RECOVERY_BANDWIDTH_BYTES_PER_SEC)) {
                    stream.compactActive = false;
                }
            }
        }
        stream.outstanding = 0;
        schedule(stream);
    }

    /// Overrides the send timestamp for deterministic congestion testing.
    synchronized void overrideLastSendForTest(Connection peer, long sentNanos, long sentBytes) {
        @Nullable var stream = viewers.get(peer);
        if (stream == null) return;
        stream.lastSentNanos = sentNanos;
        stream.lastSentBytes = sentBytes;
    }

    /// Schedules a bounded drain. Additional publications only expand pending damage.
    private void schedule(Stream stream) {
        if (encoding || stream.outstanding != 0 || full.isEmpty() || gpu || suspended || closed) return;
        if (!stream.reset && stream.pending.isEmpty() && stream.copyRects.isEmpty()) return;
        encoding = true;
        Thread.startVirtualThread(this::drain);
    }

    /// The worker owns the packed rows until compression completes.
    @NotNullByDefault
    private record Snapshot(Connection peer, Stream stream, long id, IntRect size,
                            @Unmodifiable List<SoftwareCopyRect> copyRects,
                            IntRect @Unmodifiable [] rects, int @Unmodifiable [] offsets,
                            boolean reset, boolean deflateRaw, boolean compactActive, byte[] rows) {}

    /// Copies only damaged rows under the publication lock.
    private synchronized @Nullable Snapshot take() {
        if (closed || suspended || gpu || full.isEmpty()) return null;
        for (var entry : viewers.entrySet()) {
            var stream = entry.getValue();
            if (stream.outstanding != 0) continue;
            var pending = stream.pending;
            var copyRects = stream.copyRects;
            if (!stream.reset && pending.isEmpty() && copyRects.isEmpty()) continue;
            IntRect[] rects;
            if (stream.reset) {
                rects = new IntRect[]{full};
                copyRects = List.of();
            } else if (pending.isEmpty()) {
                rects = new IntRect[0];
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
            stream.lastVersion = version;
            var snapshot = new Snapshot(entry.getKey(), stream, stream.lastPacket, full,
                    copyRects, rects, offsets, stream.reset, stream.deflateRaw, stream.compactActive, scratch);
            stream.pending = IntDamageRegion.EMPTY;
            stream.copyRects = List.of();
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
                        frame.stream.lastSentNanos = System.nanoTime();
                        frame.stream.lastSentBytes = bytes.length;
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

    /// Encodes a snapshot as a unified Opcode 1 packet, fanning out multi-rect batches in parallel when large.
    private byte @Unmodifiable [] packet(Snapshot frame) {
        var base = MemorySegment.ofArray(frame.rows);
        long totalPixels = 0L;
        for (var r : frame.rects) totalPixels += (long) r.width() * r.height();
        if (frame.rects.length > 1 && totalPixels >= PARALLEL_MIN_PIXELS) {
            return encodeBatchParallel(surfaceId, frame.id, frame.size.width(), frame.size.height(),
                    frame.reset, frame.copyRects, frame.rects, frame.offsets, base,
                    compressionMode, deflateLevel, frame.deflateRaw, frame.compactActive);
        }
        return encodeBatchSerial(surfaceId, frame.id, frame.size.width(), frame.size.height(),
                frame.reset, frame.copyRects, frame.rects, frame.offsets, base,
                compressionMode, deflateLevel, frame.deflateRaw, frame.compactActive);
    }

    /// Encodes all dirty rectangles serially on the caller thread.
    byte @Unmodifiable [] encodeBatchSerial(long sid, long frameId, int width, int height, boolean reset,
                                            @Unmodifiable List<SoftwareCopyRect> copyRects,
                                            IntRect @Unmodifiable [] rects, int @Unmodifiable [] offsets,
                                            MemorySegment base, WebRasterCompressionMode mode, int level,
                                            boolean deflateRaw, boolean compactActive) {
        var encoder = borrowEncoder();
        try {
            var encoded = new ArrayList<WebRasterEncoder.EncodedRect>(rects.length);
            for (int i = 0; i < rects.length; i++) {
                var r = rects[i];
                int encoding = selectEncoding(mode, r.width() * r.height(), deflateRaw, compactActive);
                encoded.add(encoder.encodeRect(base, offsets[i], r.width() * 4,
                        r.x(), r.y(), r.width(), r.height(), encoding, level));
            }
            return WebRasterEncoder.assemblePacket(sid, frameId, width, height, reset, copyRects, encoded);
        } finally {
            returnEncoder(encoder);
        }
    }

    /// Encodes multiple dirty rectangles concurrently using pooled encoders and assembles in deterministic order.
    byte @Unmodifiable [] encodeBatchParallel(long sid, long frameId, int width, int height, boolean reset,
                                              @Unmodifiable List<SoftwareCopyRect> copyRects,
                                              IntRect @Unmodifiable [] rects, int @Unmodifiable [] offsets,
                                              MemorySegment base, WebRasterCompressionMode mode, int level,
                                              boolean deflateRaw, boolean compactActive) {
        int count = rects.length;
        var futures = new ArrayList<CompletableFuture<WebRasterEncoder.EncodedRect>>(count);
        for (int i = 0; i < count; i++) {
            final int idx = i;
            final var r = rects[idx];
            final int off = offsets[idx];
            final int enc = selectEncoding(mode, r.width() * r.height(), deflateRaw, compactActive);
            futures.add(CompletableFuture.supplyAsync(() -> {
                var encoder = borrowEncoder();
                try {
                    return encoder.encodeRect(base, off, r.width() * 4,
                            r.x(), r.y(), r.width(), r.height(), enc, level);
                } finally {
                    returnEncoder(encoder);
                }
            }, ENCODE_EXECUTOR));
        }
        var encoded = new ArrayList<WebRasterEncoder.EncodedRect>(count);
        for (int i = 0; i < count; i++) {
            encoded.add(futures.get(i).join());
        }
        return WebRasterEncoder.assemblePacket(sid, frameId, width, height, reset, copyRects, encoded);
    }

    /// Invalidates queued raster frames on either side of a device transition.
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
        version = 0L;
        for (var stream : viewers.values()) {
            stream.outstanding = 0;
            stream.pending = IntDamageRegion.EMPTY;
            stream.copyRects = List.of();
            stream.lastVersion = 0L;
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

    /// Returns whether any viewer currently advertises {@code deflateRaw} and is eligible for compact encoding.
    synchronized boolean shouldUseDeflateForRegion(int pixelCount) {
        if (viewers.isEmpty()) return false;
        boolean allDeflateRaw = true;
        boolean anyCompact = false;
        for (var stream : viewers.values()) {
            if (!stream.deflateRaw) allDeflateRaw = false;
            if (stream.compactActive) anyCompact = true;
        }
        if (!allDeflateRaw) return false;
        return selectEncoding(compressionMode, pixelCount, true, anyCompact)
                == WebRasterEncoder.ENCODING_PLANAR_DEFLATE;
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

    /// Copies a completed streamed region into retained backing storage and broadcasts its unified Opcode 1 packet.
    synchronized void deliverRegionPacket(IntRect rect, MemorySegment pixels, int strideBytes,
                                          int frameWidth, int frameHeight, boolean reset, long packetId,
                                          byte @Unmodifiable [] packet) {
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
        // Drop any cached writable clone so the next acquireFrame copies fresh region-streamed pixels.
        if (!isLeased()) {
            writable = new byte[0];
        }
        boolean fullReset = reset && rect.equals(full);
        for (var entry : viewers.entrySet()) {
            var stream = entry.getValue();
            if (!stream.reset || fullReset) {
                stream.lastVersion = packetId;
                stream.copyRects = List.of();
                stream.pending = stream.pending.subtract(rect);
                if (fullReset) stream.reset = false;
            }
            stream.lastSentNanos = System.nanoTime();
            stream.lastSentBytes = packet.length;
            entry.getKey().binary(packet);
        }
    }

    /// Marks a streamed region frame complete so subsequent scroll frames can emit {@code CopyRect}.
    synchronized void markRegionFrameComplete(long lastPacketId, boolean wasFullFrame) {
        if (closed || gpu || suspended || lastPacketId <= 0L) return;
        for (var stream : viewers.values()) {
            if (stream.lastVersion == lastPacketId) {
                if (wasFullFrame) {
                    stream.reset = false;
                    stream.pending = IntDamageRegion.EMPTY;
                }
                stream.copyRects = List.of();
            }
        }
    }

    /// Retires backing storage, releases pooled native deflaters, and clears all tab bindings.
    synchronized void close() {
        closed = true;
        viewers.clear();
        for (@Nullable WebRasterEncoder encoder; (encoder = encoderPool.poll()) != null;) {
            encoder.close();
        }
        retained = writable = scratch = new byte[0];
    }
}
