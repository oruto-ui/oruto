package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.function.LongFunction;
import java.util.concurrent.atomic.AtomicInteger;

/// Single-producer-stream mailbox. Frame notifications run outside the lock on the publishing thread.
@NotNullByDefault
public final class ExternalSurfaceChannel implements AutoCloseable {
    /// Allocates stable identities without allocating any pixel storage.
    public ExternalSurfaceChannel() {}

    /// Process-wide surface namespace.
    private static final AtomicLong IDS = new AtomicLong();
    /// Persistent view and popup identities.
    private final ExternalSurfaceId view = new ExternalSurfaceId(IDS.incrementAndGet()),
            popup = new ExternalSurfaceId(IDS.incrementAndGet());
    /// Owner of native staging rows, absent for array-backed storage.
    private @Nullable Arena arena;
    /// Tight staging rows.
    private MemorySegment staging = MemorySegment.NULL;
    /// Staging geometry.
    private int width, height, stride;
    /// Current storage format.
    private GPUTextureFormat format = GPUTextureFormat.RGBA8_UNORM;
    /// Current alpha encoding.
    private boolean premultiplied;
    /// Full update pending, lifecycle and transfer state.
    private boolean full, closed, claimed;
    /// Damage since last snapshot.
    private final ArrayList<IntRect> pending = new ArrayList<>();
    /// Independent monotonic view and popup revisions.
    private long revision, popupRevision;
    /// Cached immutable read snapshot.
    private @Nullable ExternalPixelFrame pixels;
    /// Latest GPU descriptor.
    private @Nullable ExternalSharedFrame shared;
    /// Retains a multi-reader texture until the mailbox and all rendering leases let go.
    private @Nullable SharedSnapshot retained;
    /// Latest offscreen hardware 3D descriptor.
    private @Nullable External3DFrame frame3d;
    /// Latest planar YUV (`NV12` or `P010`) descriptor for zero-copy hardware underlay offload.
    private @Nullable ExternalPlanarYUVFrame planarYUV;
    /// Lazy software pixel fallback supplier for the active 3D or planar YUV revision.
    private @Nullable Supplier<@Nullable ExternalPixelFrame> fallback3d;
    /// Visible popup.
    private @Nullable ExternalPopupFrame overlay;
    /// Repaint notification.
    private volatile @Nullable Runnable listener;

    /// Primary surface.
    public ExternalSurfaceId viewId() { return view; }
    /// Popup surface.
    public ExternalSurfaceId popupId() { return popup; }
    /// Zero before first publication.
    public synchronized long viewRevision() { return revision; }
    /// Replaces the notification callback.
    public synchronized void setFrameAvailableListener(@Nullable Runnable value) {
        if (value != null) check();
        listener = value;
    }
    /// Rejects writes after shutdown.
    private void check() { if (closed) throw new IllegalStateException("Closed external surface"); }
    /// Signals without holding the producer lock.
    private void signal() {
        @Nullable var callback = listener;
        if (callback != null) callback.run();
    }

    /// Copies borrowed rows before returning. A resize or encoding switch forces a full upload.
    public long submitPixels(int w, int h, int pitch, GPUTextureFormat type, boolean alpha,
                             MemorySegment source, @Unmodifiable List<IntRect> dirty) {
        ExternalPixelFrame.validate(w, h, pitch, type, source, dirty);
        long result;
        @Nullable Runnable release;
        synchronized (this) {
            check();
            boolean resize = w != width || h != height || type != format;
            boolean all = resize || shared != null || retained != null || frame3d != null || planarYUV != null || alpha != premultiplied || dirty.isEmpty();
            if (resize) {
                int newStride = w * type.bytesPerPixel();
                long size = (long) newStride * h;
                @Nullable var nextArena = requiresNativeStorage(source, size) ? Arena.ofShared() : null;
                MemorySegment nextStaging;
                try {
                    nextStaging = nextArena == null ? heapStorage(source, size) : nextArena.allocate(size, 8);
                } catch (RuntimeException | Error ex) {
                    if (nextArena != null) nextArena.close();
                    throw ex;
                }
                if (arena != null) arena.close();
                arena = nextArena;
                staging = nextStaging;
                stride = newStride;
                width = w;
                height = h;
                format = type;
            }
            if (all) {
                copy(source, pitch, 0, 0, stride, h);
                full = true;
                pending.clear();
            } else {
                int bytes = format.bytesPerPixel();
                for (int i = 0; i < dirty.size(); i++) {
                    var r = dirty.get(i);
                    copy(source, pitch, r.x() * bytes, r.y(), r.width() * bytes, r.height());
                    if (!full && !pending.contains(r)) pending.add(r);
                    if (pending.size() > 64) { pending.clear(); full = true; }
                }
            }
            premultiplied = alpha;
            pixels = null;
            frame3d = null;
            planarYUV = null;
            fallback3d = null;
            release = discard();
            result = ++revision;
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Keeps native buffers and spans too large for a byte array off the heap.
    private static boolean requiresNativeStorage(MemorySegment source, long size) {
        return source.isNative() || size > Integer.MAX_VALUE - 8L;
    }

    /// Matches packed integer pixels to avoid converting between primitive arrays during bulk copies.
    private static MemorySegment heapStorage(MemorySegment source, long size) {
        if (size % Integer.BYTES == 0 && source.heapBase().orElse(null) instanceof int[]) {
            return MemorySegment.ofArray(new int[(int) size / Integer.BYTES]);
        }
        return MemorySegment.ofArray(new byte[(int) size]);
    }

    /// Copies rows into an independently owned snapshot with the source's storage kind.
    private static MemorySegment snapshot(MemorySegment source) {
        long size = source.byteSize();
        var copy = requiresNativeStorage(source, size)
                ? Arena.ofAuto().allocate(size, 8) : heapStorage(source, size);
        return copy.copyFrom(source);
    }

    /// Copies only the requested row span.
    private void copy(MemorySegment source, int pitch, int x, int y, int bytes, int rows) {
        if (bytes == stride && stride == pitch) {
            MemorySegment.copy(source, (long) y * pitch, staging, (long) y * stride, (long) rows * bytes);
        } else for (long row = y; row < y + rows; row++)
            MemorySegment.copy(source, row * pitch + x, staging, row * stride + x, bytes);
    }

    /// Freezes a consumed revision once. Outstanding snapshots survive resize and shutdown.
    public @Nullable ExternalPixelFrame pixelFrame() {
        @Nullable Supplier<@Nullable ExternalPixelFrame> lazySupplier;
        @Nullable SharedSnapshot snapshot;
        long lazyRevision;
        synchronized (this) {
            if (closed || shared != null) return null;
            if (pixels != null) return pixels;
            snapshot = retained;
            lazySupplier = fallback3d;
            lazyRevision = revision;
            if (snapshot != null) {
                snapshot.retain();
            } else if (frame3d == null && planarYUV == null) {
                if (width == 0) return null;
                pixels = new ExternalPixelFrame(revision, width, height, stride, format, premultiplied,
                        snapshot(staging), pending);
                pending.clear();
                full = false;
                return pixels;
            }
        }
        if (snapshot != null) {
            try { return snapshot.pixels(); }
            finally { snapshot.release(); }
        }
        if (lazySupplier == null) return null;
        @Nullable var generated = lazySupplier.get();
        if (generated == null) return null;
        synchronized (this) {
            if (closed || shared != null) return null;
            if (pixels != null) return pixels;
            if (revision != lazyRevision) return null;
            pixels = generated;
            return generated;
        }
    }

    /// Drops unpublished GPU frames. The importing renderer owns claimed callbacks.
    private @Nullable Runnable discard() {
        @Nullable var callback = shared == null || claimed ? null : shared.onGPURelease();
        if (retained != null) {
            callback = retained::release;
            retained = null;
        }
        shared = null;
        claimed = false;
        return callback;
    }

    /// Publishes a borrowed shared texture without touching its pixels.
    public long submitSharedTexture(SharedTextureDescriptor descriptor, boolean alpha, @Nullable Runnable callback) {
        Objects.requireNonNull(descriptor);
        @Nullable Runnable release;
        long result;
        synchronized (this) {
            check();
            release = discard();
            result = ++revision;
            shared = new ExternalSharedFrame(result, descriptor, alpha, callback);
            frame3d = null;
            planarYUV = null;
            fallback3d = null;
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Publishes a shareable texture with a lazy software fallback. Both suppliers run outside
    /// the mailbox lock on a consuming thread. The descriptor must be ready for cross-device use
    /// when returned. Ownership transfers on submission, including rejection by a closed mailbox.
    /// The final release can run on any thread after replacement or shutdown.
    public long submitSharedTexture(Supplier<SharedTextureDescriptor> descriptor, boolean alpha,
                                    Runnable release, LongFunction<ExternalPixelFrame> readback) {
        Objects.requireNonNull(descriptor);
        Objects.requireNonNull(release);
        Objects.requireNonNull(readback);
        @Nullable Runnable previous;
        long result;
        try {
            synchronized (this) {
                check();
                var next = new SharedSnapshot(revision + 1, descriptor, alpha, release, readback);
                previous = discard();
                result = ++revision;
                retained = next;
                frame3d = null;
                planarYUV = null;
                fallback3d = null;
                pixels = null;
                pending.clear();
            }
        } catch (RuntimeException | Error failure) {
            release.run();
            throw failure;
        }
        if (previous != null) previous.run();
        signal();
        return result;
    }

    /// One mailbox reference plus an independent reference per reader, including concurrent CPU captures.
    @NotNullByDefault
    private static final class SharedSnapshot {
        /// Publication identity for both representations.
        private final long revision;
        /// Waits for producer completion on the first import.
        private final Supplier<SharedTextureDescriptor> descriptor;
        /// Pixel alpha convention.
        private final boolean alpha;
        /// Returns the texture to its producer.
        private final Runnable recycle;
        /// Creates immutable pixels only on demand.
        private final LongFunction<ExternalPixelFrame> readback;
        /// Outstanding mailbox and consumer references.
        private final AtomicInteger references = new AtomicInteger(1);
        /// Shared immutable snapshot for this revision.
        private @Nullable ExternalPixelFrame pixels;

        /// Adopts the initial mailbox reference.
        SharedSnapshot(long revision, Supplier<SharedTextureDescriptor> descriptor, boolean alpha,
                       Runnable recycle, LongFunction<ExternalPixelFrame> readback) {
            this.revision = revision;
            this.descriptor = descriptor;
            this.alpha = alpha;
            this.recycle = recycle;
            this.readback = readback;
        }

        /// Pins the texture while the mailbox still owns it.
        void retain() { references.incrementAndGet(); }

        /// Retires one reader or the mailbox itself.
        void release() {
            if (references.decrementAndGet() == 0) recycle.run();
        }

        /// Freezes the GPU result once for all software readers.
        synchronized ExternalPixelFrame pixels() {
            if (pixels != null) return pixels;
            // A late fallback call must never access a texture that has returned to the pool.
            if (references.getAndUpdate(n -> n == 0 ? 0 : n + 1) == 0)
                throw new IllegalStateException("Released shared texture");
            try {
                pixels = Objects.requireNonNull(readback.apply(revision));
                return pixels;
            } finally { release(); }
        }

        /// Transfers the reader reference to the renderer on successful synchronization.
        ExternalSharedFrame acquire() {
            try {
                return new ExternalSharedFrame(revision, descriptor.get(), alpha, this::release, this::pixels);
            } catch (RuntimeException | Error failure) {
                release();
                throw failure;
            }
        }
    }

    /// Publishes an offscreen hardware Z-buffered 3D frame with an optional lazy software pixel fallback.
    public long submit3D(int w, int h, External3DProducer producer,
                         @Nullable Supplier<@Nullable ExternalPixelFrame> pixelFallback) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Invalid 3D frame dimensions");
        Objects.requireNonNull(producer);
        @Nullable Runnable release;
        long result;
        synchronized (this) {
            check();
            release = discard();
            result = ++revision;
            frame3d = new External3DFrame(result, w, h, producer);
            planarYUV = null;
            fallback3d = pixelFallback;
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Publishes a planar YUV (`NV12`/`P010`) frame with an optional lazy RGBA fallback supplier.
    /// Consumers assigned a hardware YUV plane read {@link #planarYUVFrame()} directly without
    /// triggering {@code pixelFallback}.
    public long submitPlanarYUV(PlaneBufferHandle.PlanarYUVBuffer buffer,
                                @Nullable Supplier<@Nullable ExternalPixelFrame> pixelFallback) {
        Objects.requireNonNull(buffer, "buffer");
        @Nullable Runnable release;
        long result;
        synchronized (this) {
            check();
            release = discard();
            result = ++revision;
            planarYUV = new ExternalPlanarYUVFrame(result, buffer, pixelFallback);
            frame3d = null;
            fallback3d = pixelFallback;
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Latest planar YUV frame descriptor, or {@code null} when inactive or closed.
    public synchronized @Nullable ExternalPlanarYUVFrame planarYUVFrame() {
        return closed ? null : planarYUV;
    }

    /// Latest offscreen hardware 3D frame descriptor, or null when inactive or closed.
    public synchronized @Nullable External3DFrame frame3D() {
        return closed ? null : frame3d;
    }

    /// Transfers release responsibility to the GPU consumer. Each retained texture read
    /// obtains its own lease, even when several renderers request the same revision.
    public @Nullable ExternalSharedFrame sharedFrame() {
        SharedSnapshot snapshot;
        synchronized (this) {
            if (retained == null) {
                claimed = shared != null;
                return shared;
            }
            snapshot = retained;
            snapshot.retain();
        }
        return snapshot.acquire();
    }

    /// Copies a borrowed popup independently of the main view.
    public long submitPopupPixels(Rect bounds, int w, int h, int pitch, GPUTextureFormat type,
                                  boolean alpha, MemorySegment source) {
        ExternalPixelFrame.validate(w, h, pitch, type, source, List.of());
        long result;
        synchronized (this) {
            check();
            long size = (h - 1L) * pitch + (long) w * type.bytesPerPixel();
            var data = snapshot(source.asSlice(0, size));
            overlay = new ExternalPopupFrame(++popupRevision, bounds, w, h, pitch, type, alpha, data);
            result = popupRevision;
        }
        signal();
        return result;
    }

    /// Current popup or null while hidden.
    public synchronized @Nullable ExternalPopupFrame popupFrame() { return overlay; }
    /// Hides the popup.
    public void clearPopup() {
        synchronized (this) { if (overlay == null) return; overlay = null; }
        signal();
    }

    /// Releases staging storage and unclaimed frames.
    @Override public void close() {
        @Nullable Runnable release;
        synchronized (this) {
            if (closed) return;
            closed = true;
            listener = null;
            pixels = null;
            frame3d = null;
            planarYUV = null;
            fallback3d = null;
            overlay = null;
            release = discard();
            pending.clear();
            staging = MemorySegment.NULL;
            if (arena != null) arena.close();
        }
        if (release != null) release.run();
    }
}
