package cloud.oruto.spi.external;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.output.*;

import cloud.oruto.base.geometry.*;
import cloud.oruto.base.resource.ExternalSurfaceId;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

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
    /// Mutable storage is never exposed to readers.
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
            boolean resize = arena == null || w != width || h != height || type != format;
            boolean all = resize || shared != null || alpha != premultiplied || dirty.isEmpty();
            if (resize) {
                if (arena != null) arena.close();
                arena = Arena.ofShared();
                stride = w * type.bytesPerPixel();
                staging = arena.allocate((long) stride * h, 8);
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
            release = discard();
            result = ++revision;
        }
        if (release != null) release.run();
        signal();
        return result;
    }

    /// Copies only the requested row span.
    private void copy(MemorySegment source, int pitch, int x, int y, int bytes, int rows) {
        if (bytes == stride && stride == pitch) {
            MemorySegment.copy(source, (long) y * pitch, staging, (long) y * stride, (long) rows * bytes);
        } else for (long row = y; row < y + rows; row++)
            MemorySegment.copy(source, row * pitch + x, staging, row * stride + x, bytes);
    }

    /// Freezes a consumed revision once. Outstanding snapshots survive resize and shutdown.
    public synchronized @Nullable ExternalPixelFrame pixelFrame() {
        if (closed || shared != null || arena == null) return null;
        if (pixels == null) {
            var snapshot = Arena.ofAuto().allocate(staging.byteSize(), 8).copyFrom(staging);
            pixels = new ExternalPixelFrame(revision, width, height, stride, format, premultiplied, snapshot, pending);
            pending.clear();
            full = false;
        }
        return pixels;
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
            pixels = null;
            pending.clear();
        }
        if (release != null) release.run();
        signal();
        return result;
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
            var data = Arena.ofAuto().allocate(size, 8).copyFrom(source.asSlice(0, size));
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
            overlay = null;
            release = discard();
            pending.clear();
            if (arena != null) arena.close();
        }
        if (release != null) release.run();
    }
}
