package org.glavo.oruto.spi.external;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/// Single-producer-stream mailbox. Callbacks run outside the lock on the publishing thread.
@NotNullByDefault
@SuppressWarnings("exports")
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
    private GpuTextureFormat format = GpuTextureFormat.RGBA8_UNORM;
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
    /// Latest offscreen hardware 3D descriptor.
    private @Nullable External3dFrame frame3d;
    /// Lazy software pixel fallback supplier for the active 3D revision.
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
    public long submitPixels(int w, int h, int pitch, GpuTextureFormat type, boolean alpha,
                             MemorySegment source, @Unmodifiable List<IntRect> dirty) {
        ExternalPixelFrame.validate(w, h, pitch, type, source, dirty);
        long result;
        @Nullable Runnable release;
        synchronized (this) {
            check();
            boolean resize = w != width || h != height || type != format;
            boolean all = resize || shared != null || frame3d != null || alpha != premultiplied || dirty.isEmpty();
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
        long lazyRevision;
        synchronized (this) {
            if (closed || shared != null) return null;
            if (pixels != null) return pixels;
            if (frame3d != null) {
                lazySupplier = fallback3d;
                lazyRevision = revision;
            } else {
                if (width == 0) return null;
                pixels = new ExternalPixelFrame(revision, width, height, stride, format, premultiplied,
                        snapshot(staging), pending);
                pending.clear();
                full = false;
                return pixels;
            }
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
        @Nullable var callback = shared == null || claimed ? null : shared.onGpuRelease();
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
            fallback3d = null;
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Publishes an offscreen hardware Z-buffered 3D frame with an optional lazy software pixel fallback.
    public long submit3d(int w, int h, External3dProducer producer,
                         @Nullable Supplier<@Nullable ExternalPixelFrame> pixelFallback) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Invalid 3D frame dimensions");
        Objects.requireNonNull(producer);
        @Nullable Runnable release;
        long result;
        synchronized (this) {
            check();
            release = discard();
            result = ++revision;
            frame3d = new External3dFrame(result, w, h, producer);
            fallback3d = pixelFallback;
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Latest offscreen hardware 3D frame descriptor, or null when inactive or closed.
    public synchronized @Nullable External3dFrame frame3d() {
        return closed ? null : frame3d;
    }

    /// Transfers release responsibility to the GPU consumer for the current revision.
    public synchronized @Nullable ExternalSharedFrame sharedFrame() {
        claimed = shared != null;
        return shared;
    }

    /// Copies a borrowed popup independently of the main view.
    public long submitPopupPixels(Rect bounds, int w, int h, int pitch, GpuTextureFormat type,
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
