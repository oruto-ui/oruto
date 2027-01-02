package org.glavo.oruto.platform.web;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.web.internal.protocol.WebRasterEncoder;
import org.glavo.oruto.spi.surface.AsyncSoftwareRegionRing;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegion;
import org.glavo.oruto.spi.surface.SoftwareRegionConstraints;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Two-slot ping-pong region presenter for {@link WebWindowSurface}.
///
/// While the CPU renderer rasterizes dirty region {@code N + 1} into the spare slot, a dedicated
/// background worker encodes region {@code N} directly from the off-heap slot into a unified
/// Opcode 1 ({@code PLANAR_LZ4} / {@code PLANAR_DEFLATE} / {@code RAW_RGBA}) WebSocket packet.
@NotNullByDefault
final class WebRegionStreamer implements SoftwareRegionPresentCapability, AutoCloseable {
    /// Two reusable slots enable raster/encode overlap without unbounded memory growth.
    static final int SLOT_COUNT = 2;
    /// Default bounded capacity per off-heap region buffer (2 MiB).
    static final int DEFAULT_MAX_REGION_BYTES = 2 * 1024 * 1024;

    /// Retained backing store and viewer transport owner.
    private final WebFrames frames;
    /// Per-slot byte limit.
    private final int maxRegionBytes;
    /// Constraints published to each streamed session.
    private final SoftwareRegionConstraints constraints;
    /// Optional hook invoked during async region consumption for deterministic testing.
    private final @Nullable AsyncSoftwareRegionRing.RegionConsumer consumerOverride;
    /// Reusable encoder owned exclusively by the ring consumer thread.
    private final WebRasterEncoder regionEncoder = new WebRasterEncoder();
    /// Lazily initialized 2-slot ring shared across frames.
    private @Nullable AsyncSoftwareRegionRing ring;
    /// Monotonic frame identifier counter.
    private long frameSequence;
    /// True while a session is open.
    private boolean sessionActive;
    /// Current session frame width.
    private int currentWidth;
    /// Current session frame height.
    private int currentHeight;
    /// Whether the current frame resizes the backing store.
    private boolean currentReset;
    /// Whether the current frame began with a full baseline reset.
    private boolean frameWasReset;
    /// Highest packet identifier emitted during the active frame session.
    private long lastPacketId;
    /// Cumulative bytes encoded across regions in the current frame.
    private long syncedBytes;
    /// Last recorded frame size for detecting resizes.
    private int lastWidth;
    /// Last recorded frame height for detecting resizes.
    private int lastHeight;
    /// Whether storage has been permanently retired.
    private boolean closed;

    /// Creates a standard 2-slot streamer backed by {@link WebRasterEncoder} and {@link WebFrames}.
    WebRegionStreamer(WebFrames frames) {
        this(frames, DEFAULT_MAX_REGION_BYTES, null);
    }

    /// Creates a 2-slot streamer with explicit capacity and an optional test consumer hook.
    WebRegionStreamer(WebFrames frames, int maxRegionBytes,
                      @Nullable AsyncSoftwareRegionRing.RegionConsumer consumerOverride) {
        this.frames = Objects.requireNonNull(frames, "frames");
        this.maxRegionBytes = maxRegionBytes;
        this.consumerOverride = consumerOverride;
        this.constraints = new SoftwareRegionConstraints(
                maxRegionBytes, 0, 0, SoftwarePixelLayout.RGBA8_UNORM, false, false, true,
                0L, 0, 1, 1, 0, 0, SLOT_COUNT);
    }

    /// Starts a 2-slot async region session, or returns {@code null} when unavailable.
    @Override
    public synchronized @Nullable SoftwareRegionSession beginFrame(int physicalWidth, int physicalHeight) {
        if (closed || sessionActive || frames.isRegionBlocked() || !WebFrames.valid(physicalWidth, physicalHeight)) {
            return null;
        }
        if (ring == null) {
            AsyncSoftwareRegionRing.RegionConsumer consumer = consumerOverride != null
                    ? consumerOverride
                    : this::encodeAndDeliver;
            ring = new AsyncSoftwareRegionRing(
                    SLOT_COUNT, maxRegionBytes, SoftwarePixelLayout.RGBA8_UNORM, consumer,
                    "oruto-web-region-" + frames.surfaceId);
        }
        long id = ++frameSequence;
        currentWidth = physicalWidth;
        currentHeight = physicalHeight;
        currentReset = physicalWidth != lastWidth || physicalHeight != lastHeight;
        frameWasReset = currentReset;
        lastPacketId = 0L;
        syncedBytes = 0L;
        sessionActive = true;
        return new Session(id, physicalWidth, physicalHeight, ring);
    }

    /// Encodes a completed region directly from its strided off-heap segment as a unified Opcode 1 packet.
    private void encodeAndDeliver(IntRect rect, MemorySegment pixels, int strideBytes, SoftwarePixelLayout layout) {
        int width;
        int height;
        boolean reset;
        synchronized (this) {
            width = currentWidth;
            height = currentHeight;
            reset = currentReset;
            currentReset = false;
        }
        long packetId = frames.beginRegionPacket(width, height);
        if (packetId < 0L) return;
        int pixelCount = Math.multiplyExact(rect.width(), rect.height());
        int encoding = pixelCount <= WebRasterEncoder.TINY_RECT_MAX_PIXELS
                ? WebRasterEncoder.ENCODING_RAW_RGBA
                : frames.shouldUseDeflateForRegion(pixelCount)
                        ? WebRasterEncoder.ENCODING_PLANAR_DEFLATE
                        : WebRasterEncoder.ENCODING_PLANAR_LZ4;
        byte[] packet = regionEncoder.encodeSingleFrame(
                frames.surfaceId, packetId, width, height, reset, rect,
                pixels, 0L, strideBytes, encoding, frames.deflateLevel);
        frames.deliverRegionPacket(rect, pixels, strideBytes, width, height, reset, packetId, packet);
        synchronized (this) {
            lastPacketId = packetId;
            syncedBytes += (long) rect.width() * rect.height() * 4L;
        }
    }

    /// Drops cached dimensions on hibernation so resume emits a fresh baseline.
    synchronized void hibernate() {
        lastWidth = 0;
        lastHeight = 0;
    }

    /// Allows subsequent frames after resume.
    synchronized void resume() {
        // State is gated by WebFrames.isRegionBlocked().
    }

    /// Closes the underlying ping-pong ring and frees its off-heap arena.
    @Override
    public void close() {
        @Nullable AsyncSoftwareRegionRing toClose;
        synchronized (this) {
            if (closed) return;
            closed = true;
            toClose = ring;
            ring = null;
        }
        if (toClose != null) {
            toClose.close();
        }
        regionEncoder.close();
    }

    /// One streamed frame bound to the shared 2-slot ring.
    @NotNullByDefault
    private final class Session implements SoftwareRegionSession {
        /// Monotonic frame identifier.
        private final long frameId;
        /// Physical frame width.
        private final int width;
        /// Physical frame height.
        private final int height;
        /// Shared 2-slot ring backing this session.
        private final AsyncSoftwareRegionRing ring;
        /// Whether {@link #commitFrame(IntDamageRegion)} has run.
        private boolean committed;
        /// Whether {@link #close()} has run.
        private boolean sessionClosed;

        /// Binds a frame session to {@code ring}.
        Session(long frameId, int width, int height, AsyncSoftwareRegionRing ring) {
            this.frameId = frameId;
            this.width = width;
            this.height = height;
            this.ring = ring;
        }

        @Override public long frameId() { return frameId; }
        @Override public int width() { return width; }
        @Override public int height() { return height; }
        @Override public SoftwareRegionConstraints constraints() { return constraints; }
        @Override public int maxInFlightRegions() { return SLOT_COUNT; }

        /// Acquires the next free ring slot, returning {@code null} when closed or invalidated.
        @Override
        public @Nullable SoftwareRegion acquireRegion(IntRect physicalBounds) {
            if (sessionClosed || committed || frames.isRegionBlocked()) return null;
            return ring.acquire(physicalBounds);
        }

        /// Drains both in-flight slots and propagates any async encoding/transport failure.
        @Override
        public void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage) {
            if (sessionClosed || committed) {
                throw new IllegalStateException("Inactive region session");
            }
            ring.drain();
            committed = true;
            long completedPacketId;
            boolean wasFull;
            synchronized (WebRegionStreamer.this) {
                completedPacketId = lastPacketId;
                wasFull = frameWasReset || totalPhysicalDamage == null;
                lastWidth = width;
                lastHeight = height;
            }
            frames.markRegionFrameComplete(completedPacketId, wasFull);
        }

        /// Returns cumulative uncompressed region bytes delivered during this frame.
        @Override
        public long lastSyncedBytes() {
            synchronized (WebRegionStreamer.this) {
                return syncedBytes;
            }
        }

        /// Releases session ownership without masking any failure already thrown by {@link #commitFrame}.
        @Override
        public void close() {
            synchronized (WebRegionStreamer.this) {
                if (sessionClosed) return;
                sessionClosed = true;
                sessionActive = false;
            }
            if (!committed && ring.failure() == null) {
                ring.drain();
            }
        }
    }
}
