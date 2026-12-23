package cloud.oruto.platform.web;

import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.image.*;
import cloud.oruto.platform.web.internal.net.Connection;
import cloud.oruto.spi.surface.SoftwareFrame;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retained surface with one outstanding frame and one accumulated rectangle per viewer.
@NotNullByDefault
final class WebFrames implements SoftwarePresentCapability {
    /// Opcode + two 64-bit identities + six 32-bit dimensions + flags.
    private static final int HEADER = 1 + 2 * Long.BYTES + 6 * Integer.BYTES + 1;
    /// Reusable PNG codec registry.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.withBuiltins();
    /// Active surface identity.
    private final long surfaceId;
    /// Per-host encoder settings.
    private final EncodeOptions options;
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
    /// Next lease sequence.
    private long sequence;
    /// Latest accepted frame.
    private long version;
    /// Exclusive writer.
    private boolean leased;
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
        IntRect pending = IntRect.EMPTY;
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
        if (closed || suspended || leased || !valid(width, height)) return null;
        var bounds = new IntRect(0, 0, width, height);
        if (!bounds.equals(full) || writable.length != retained.length) {
            writable = bounds.equals(full) ? retained.clone() : new byte[width * height * 4];
        }
        leased = true;
        return new Lease(bounds, ++sequence, MemorySegment.ofArray(writable));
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
        @Override public void present() { present(null); }

        /// Copies only completed rows, never exposing a partial write to a joining tab.
        @Override public void present(@Nullable IntRect damage) {
            synchronized (WebFrames.this) {
                if (released || submitted || closed) throw new IllegalStateException("Inactive frame");
                if (suspended || id != sequence) return;
                boolean resized = !bounds.equals(full);
                boolean reset = resized || damage == null;
                IntRect tile = reset ? bounds : bounds.intersect(damage);
                if (resized) retained = new byte[writable.length];
                full = bounds;
                submitted = true;
                if (tile.isEmpty()) return;
                version = id;
                for (int y = tile.y(); y < tile.bottom(); y++) {
                    int at = y * strideBytes() + tile.x() * 4;
                    System.arraycopy(writable, at, retained, at, tile.width() * 4);
                }
                for (var entry : viewers.entrySet()) {
                    var stream = entry.getValue();
                    stream.pending = stream.pending.union(tile);
                    stream.reset |= reset;
                    send(entry.getKey(), stream);
                }
            }
        }

        /// Discards any unpublished writes.
        @Override public void close() {
            synchronized (WebFrames.this) {
                if (released) return;
                released = true;
                leased = false;
                if (!submitted) writable = new byte[0];
            }
        }
    }

    /// Provides a complete baseline before incremental updates.
    synchronized void attach(Connection peer) {
        var stream = new Stream();
        viewers.put(peer, stream);
        stream.reset = true;
        send(peer, stream);
    }

    /// Releases the tab's pending rectangle.
    synchronized void detach(Connection peer) { viewers.remove(peer); }

    /// Ignores duplicate or stale acknowledgments.
    synchronized void acknowledge(Connection peer, long id) {
        @Nullable var stream = viewers.get(peer);
        if (stream == null || id == 0 || id != stream.outstanding) return;
        stream.outstanding = 0;
        send(peer, stream);
    }

    /// Encodes one rectangle from the latest committed backing.
    private void send(Connection peer, Stream stream) {
        if (stream.outstanding != 0 || full.isEmpty()) return;
        var tile = stream.reset ? full : stream.pending;
        if (tile.isEmpty()) return;
        peer.binary(packet(tile, stream.reset));
        stream.outstanding = version;
        stream.pending = IntRect.EMPTY;
        stream.reset = false;
    }

    /// Encodes top-down rows after the fixed big-endian header.
    private byte @Unmodifiable [] packet(IntRect tile, boolean reset) {
        int stride = tile.width() * 4;
        int length = stride * tile.height();
        if (scratch.length < length) scratch = new byte[length];
        for (int row = 0; row < tile.height(); row++) {
            int at = ((row + tile.y()) * full.width() + tile.x()) * 4;
            System.arraycopy(retained, at, scratch, row * stride, stride);
        }
        try (var pixels = PixelBuffer.wrapBorrowed(MemorySegment.ofArray(scratch), tile.width(), tile.height(),
                stride, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB)) {
            var png = CODECS.encodeToBytes(ImageFormat.PNG, pixels, options);
            return ByteBuffer.allocate(HEADER + png.length).put((byte) 1).putLong(surfaceId).putLong(version)
                    .putInt(full.width()).putInt(full.height()).putInt(tile.x()).putInt(tile.y())
                    .putInt(tile.width()).putInt(tile.height()).put((byte) (reset ? 1 : 0)).put(png).array();
        }
    }

    /// Drops all retained pixels and invalidates any outstanding writer.
    synchronized void hibernate() {
        suspended = true;
        ++sequence;
        full = IntRect.EMPTY;
        retained = writable = scratch = new byte[0];
    }

    /// Allows lazy allocation on the first resumed presentation.
    synchronized void resume() { suspended = false; }

    /// Retires backing storage and all tab bindings.
    synchronized void close() {
        closed = true;
        viewers.clear();
        retained = writable = scratch = new byte[0];
    }
}
