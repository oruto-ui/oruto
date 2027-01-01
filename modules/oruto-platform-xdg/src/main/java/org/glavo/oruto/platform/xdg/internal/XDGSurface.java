package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.platform.xdg.internal.a11y.ATSPIBridge;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Common native window lifecycle and exclusive retained BGRA presentation.
@NotNullByDefault
public abstract class XDGSurface implements Surface, SoftwarePresentCapability, NativeHandleCapability,
        CursorCapability, OverlayCapability, TitlebarCapability, DropTargetCapability, HibernationCapability {
    /// Empty listener while the window is being configured.
    @NotNullByDefault
    private static final class Detached implements SurfaceEventListener {}
    /// No application is attached.
    private static final SurfaceEventListener EMPTY = new Detached();
    /// IDs are never reused.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Connection writer.
    protected final XDGEventLoop loop;
    /// Surface-local accessible object namespace.
    private final ATSPIBridge accessibility;
    /// Stable logical identity.
    private final long id = NEXT.incrementAndGet();
    /// Current client metrics.
    private volatile SurfaceMetrics metrics;
    /// Hidden windows support offscreen smoke frames until explicitly suspended.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Installed event sink.
    private SurfaceEventListener listener = EMPTY;
    /// Shared frame-pacing wakeup coordinator.
    private final PacedWakeupController pacingController = new PacedWakeupController();
    /// Active output refresh interval in nanoseconds.
    private volatile long displayIntervalNanos = 16_666_667L;
    /// Earliest next callback.
    private volatile long next;
    /// Requested client pointer.
    private CursorShape cursor = CursorShape.DEFAULT;
    /// Current decorations.
    private TitlebarMode titlebar = TitlebarMode.SYSTEM;
    /// Client titlebar map.
    private @Nullable BiFunction<Float, Float, NonClientHitRegion> hit;
    /// Incoming drag target.
    private @Nullable DropTargetHandler drop;
    /// Explicit input mask, overriding click-through.
    private @Nullable @Unmodifiable List<Rect> inputs;
    /// Default input transparency.
    private boolean transparent;
    /// Last software frame identity.
    /// Shared single-writer lease and monotonic sequence tracker.
    private final RetainedSoftwareFrameBase.LeaseState lease = new RetainedSoftwareFrameBase.LeaseState();
    /// Retained software image.
    private @Nullable Storage storage;
    /// Single-writer lease.
    private @Nullable Frame writer;

    /// Initializes the logical surface before native role creation.
    protected XDGSurface(XDGEventLoop loop, Size size, float scale) {
        this.loop = loop;
        accessibility = new ATSPIBridge(loop::post);
        metrics = geometry(size, scale);
    }

    /// Rounds each client extent once.
    private static SurfaceMetrics geometry(Size size, float scale) {
        return new SurfaceMetrics(size, new IntSize(Math.round(size.width() * scale),
                Math.round(size.height() * scale)), scale, Rect.EMPTY);
    }

    /// Publishes coherent scale and size changes.
    public final void updateMetrics(Size size, float scale) {
        var value = geometry(size, scale);
        if (value.equals(metrics) || isClosed()) return;
        metrics = value;
        listener.onMetricsChanged(value);
    }

    /// Installed application event sink.
    public final SurfaceEventListener events() { return listener; }
    /// Replaces the event sink.
    @Override public final void setEventListener(@Nullable SurfaceEventListener value) {
        listener = value == null ? EMPTY : value;
    }
    /// Native capabilities implemented by this surface.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.oruto.spi.nativeview.NativeViewHostCapability.class && this instanceof WindowSurface)
            return type.cast(this);
        if (type == WindowPlacementCapability.class && this instanceof WindowSurface) return type.cast(this);
        if (type == WindowBackdropCapability.class && this instanceof WindowBackdropCapability material)
            return type.cast(material);
        if (type == AccessibilityCapability.class) return type.cast(accessibility);
        return type == SoftwarePresentCapability.class || type == NativeHandleCapability.class
                || type == CursorCapability.class || type == OverlayCapability.class
                || type == DropTargetCapability.class || type == HibernationCapability.class
                || type == TitlebarCapability.class && this instanceof WindowSurface ? type.cast(this) : null;
    }
    /// Stable identity.
    @Override public final long surfaceId() { return id; }
    /// One native incarnation per surface.
    @Override public final long surfaceGeneration() { return id; }
    /// Presentation state.
    @Override public final SurfaceLifecycleState lifecycleState() { return state; }
    /// Client extent.
    @Override public final SurfaceMetrics metrics() { return metrics; }
    /// True after retirement.
    public final boolean isClosed() { return state == SurfaceLifecycleState.CLOSED; }
    /// Changes future callback cadence.
    @Override public void setFramePacing(FramePacingConfig value) {
        pacingController.setFramePacing(value);
        requestWakeup();
    }
    /// Updates the output refresh interval used for default composition pacing.
    protected final void updateDisplayIntervalNanos(long nanos) {
        displayIntervalNanos = Math.max(1_000_000L, nanos);
    }

    /// Returns the preferred composition interval derived from pacing or the active output refresh rate.
    @Override public long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(displayIntervalNanos);
    }

    /// Schedules one coalesced paint opportunity.
    @Override public void requestWakeup() {
        if (state != SurfaceLifecycleState.ACTIVE || !pacingController.requestWakeup()) return;
        loop.schedule(next, () -> {
            pacingController.clearPending();
            if (state != SurfaceLifecycleState.ACTIVE) return;
            long now = System.nanoTime();
            pacingController.markPresented(now);
            next = now + switch (pacingController.framePacing().mode()) {
                case UNCAPPED -> 0;
                case CAPPED -> 1_000_000_000L / pacingController.framePacing().maxFps();
                default -> displayIntervalNanos;
            };
            listener.onPaintRequested();
            if (pacingController.framePacing().mode() == FramePacingMode.CONTINUOUS_VSYNC) requestWakeup();
        });
    }

    /// Notifies the application once per transition.
    private void transition(SurfaceLifecycleState value) {
        if (isClosed() || state == value) return;
        state = value;
        listener.onLifecycleChanged(value);
    }
    /// Tracks native mapping transitions.
    public final void visible(boolean shown) {
        if (state != SurfaceLifecycleState.HIBERNATED) {
            transition(shown ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
            if (shown) requestWakeup();
        }
    }
    /// Releases software and native presentation storage after draining the presenter.
    @Override public final void hibernate() {
        if (isClosed() || state == SurfaceLifecycleState.HIBERNATED) return;
        try { transition(SurfaceLifecycleState.HIBERNATED); }
        finally { release(); trim(); }
    }
    /// Requests a complete fresh frame.
    @Override public final void resume() {
        if (state != SurfaceLifecycleState.HIBERNATED) return;
        transition(SurfaceLifecycleState.ACTIVE);
        requestWakeup();
    }
    /// Retires native handles after the application has released any swapchain.
    @Override public final void close() {
        loop.check();
        if (isClosed()) return;
        try { transition(SurfaceLifecycleState.CLOSED); }
        finally {
            accessibility.close();
            listener = EMPTY;
            release();
            destroy();
        }
    }

    /// Current pointer shape.
    public final CursorShape cursor() { return cursor; }
    /// Changes the native pointer if entered.
    @Override public void setCursor(CursorShape value) {
        cursor = Objects.requireNonNull(value);
        if (!isClosed()) cursorChanged(value);
    }
    /// Selects compositor or client decorations.
    @Override public void setTitlebarMode(TitlebarMode value) {
        titlebar = Objects.requireNonNull(value);
        if (!isClosed()) decorationChanged(value);
    }
    /// Selected decoration policy.
    @Override public TitlebarMode titlebarMode() { return titlebar; }
    /// No native buttons occupy the client area.
    @Override public Rect captionControlsInset() { return Rect.EMPTY; }
    /// Installs client titlebar hit testing.
    @Override public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> value) { hit = value; }
    /// Resolves a titlebar operation in client coordinates.
    public final NonClientHitRegion hit(float x, float y) {
        return titlebar == TitlebarMode.MERGED && hit != null ? hit.apply(x, y) : NonClientHitRegion.CLIENT;
    }
    /// Requests a stacking hint when the window manager permits it.
    @Override public void setAlwaysOnTop(boolean top) { if (!isClosed()) stackingChanged(top); }
    /// Sets full-window input transparency without discarding explicit regions.
    @Override public void setClickThrough(boolean value) { transparent = value; setInputRegions(inputs); }
    /// Replaces the logical input mask.
    @Override public void setInputRegions(@Nullable @Unmodifiable List<Rect> regions) {
        inputs = regions == null ? null : List.copyOf(regions);
        if (!isClosed()) inputChanged(inputs == null && transparent ? List.of() : inputs);
    }
    /// Updates the application drop target.
    @Override public void setDropHandler(@Nullable DropTargetHandler handler) { drop = handler; }
    /// Dispatches a drag sample on the platform thread.
    public final DropEffect drop(HostDropEvent event) {
        return drop == null || isClosed() ? DropEffect.NONE : drop.onDropEvent(event);
    }

    /// Native protocol cursor hook.
    protected abstract void cursorChanged(CursorShape value);
    /// Optional shell role decoration.
    protected void decorationChanged(TitlebarMode mode) {}
    /// Input mask where supported.
    protected void inputChanged(@Nullable @Unmodifiable List<Rect> regions) {}
    /// Window manager hint where supported.
    protected void stackingChanged(boolean top) {}
    /// Releases nonessential native storage.
    protected void trim() {}
    /// Retires native objects on the platform thread.
    protected abstract void destroy();
    /// Sends physical damage using a complete retained image.
    protected abstract long presentPixels(MemorySegment pixels, int width, int height, IntDamageRegion damage);

    /// Copies packed BGRA bands between equally sized images and reports the transferred bytes.
    public static long copyPixels(MemorySegment source, MemorySegment target, int width, IntDamageRegion area) {
        long bytes = area.totalPixels() * 4L;
        if (bytes == target.byteSize()) {
            MemorySegment.copy(source, 0, target, 0, bytes);
        } else {
            for (var r : area.rects()) {
                for (int y = r.y(); y < r.bottom(); y++) {
                    long offset = ((long) y * width + r.x()) * 4L;
                    MemorySegment.copy(source, offset, target, offset, r.width() * 4L);
                }
            }
        }
        return bytes;
    }

    /// Retains committed pixels separately from a potentially aborted write.
    @NotNullByDefault
    private static final class Storage {
        /// Both buffers may be touched by a render worker.
        final Arena arena = Arena.ofShared();
        /// Committed BGRA.
        final MemorySegment pixels;
        /// Exclusive renderer destination.
        final MemorySegment writable;
        /// Full extent.
        final IntRect bounds;
        /// Accumulated pending presentation.
        IntDamageRegion pending = IntDamageRegion.EMPTY;
        /// No baseline yet.
        boolean first = true;

        /// Allocates a matched pair.
        Storage(int width, int height) {
            bounds = new IntRect(0, 0, width, height);
            long bytes = Math.multiplyExact(4L * width, height);
            pixels = arena.allocate(bytes, 4);
            writable = arena.allocate(bytes, 4);
        }
    }

    /// Releases only after any outstanding lease has returned.
    private synchronized void release() {
        if (storage != null && writer == null) storage.arena.close();
        storage = null;
    }

    /// Acquires one exclusive software destination.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (state != SurfaceLifecycleState.ACTIVE || width <= 0 || height <= 0 || writer != null) return null;
        if (storage == null || storage.bounds.width() != width || storage.bounds.height() != height) {
            release();
            storage = new Storage(width, height);
        }
        lease.begin(width, height);
        writer = new Frame(storage, lease.pending());
        return writer;
    }

    /// Coalesces worker submissions while preserving the full latest image.
    private synchronized long flush(Storage image) {
        if (storage != image || image.pending.isEmpty() || state != SurfaceLifecycleState.ACTIVE) return 0;
        var damage = image.pending;
        image.pending = IntDamageRegion.EMPTY;
        return presentPixels(image.pixels, image.bounds.width(), image.bounds.height(), damage);
    }

    /// Retries deferred compositor damage without requesting a full expose.
    protected final synchronized void flushWaiting() {
        if (storage == null || storage.first || state != SurfaceLifecycleState.ACTIVE) return;
        if (!storage.pending.isEmpty()) flush(storage);
        else presentPixels(storage.pixels, storage.bounds.width(), storage.bounds.height(), IntDamageRegion.EMPTY);
    }

    /// Replays committed pixels after a native expose.
    protected final synchronized void repaint() {
        if (storage == null || storage.first) { requestWakeup(); return; }
        storage.pending = IntDamageRegion.of(storage.bounds);
        flush(storage);
    }

    /// Lease valid until close, including during a queued presentation.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Leased buffer pair.
        private final Storage image;
        /// Monotonic submission sequence.
        private final long number;
        /// Prevents duplicate submissions.
        private boolean presented;

        /// Opens a renderer lease.
        Frame(Storage image, long number) {
            this.image = image;
            this.number = number;
        }
        /// Writable BGRA.
        @Override public MemorySegment pixels() { return image.writable; }
        /// Physical width.
        @Override public int width() { return image.bounds.width(); }
        /// Physical height.
        @Override public int height() { return image.bounds.height(); }
        /// Packed rows.
        @Override public int strideBytes() { return width() * 4; }
        /// Native byte order.
        @Override public boolean bgraOrder() { return true; }
        /// Monotonic identifier.
        @Override public long frameId() { return number; }
        /// Submits the entire extent.
        @Override public void present() { present((IntRect) null); }
        /// Bytes copied synchronously for this submission.
        private long synced;
        /// Includes inline compositor copies when available.
        @Override public long lastSyncedBytes() { return synced; }
        /// Publishes a single changed rectangle.
        @Override public void present(@Nullable IntRect damage) {
            present(damage == null ? null : IntDamageRegion.of(damage));
        }
        /// Publishes only changed rows to the display thread.
        @Override public void present(@Nullable IntDamageRegion damage) {
            synchronized (XDGSurface.this) {
                if (writer != this || presented) throw new IllegalStateException("Inactive frame");
                presented = true;
                if (storage != image) return;
                var area = damage == null || image.first ? IntDamageRegion.of(image.bounds) : damage.intersect(image.bounds);
                if (area.isEmpty()) return;
                image.first = false;
                synced = copyPixels(image.writable, image.pixels, width(), area);
                boolean queued = !image.pending.isEmpty();
                image.pending = image.pending.unionBounded(area);
                if (loop.isPlatformThread()) synced += flush(image);
                else if (!queued) loop.post(() -> flush(image));
            }
        }
        /// Restores the committed baseline on abort.
        @Override public void close() {
            synchronized (XDGSurface.this) {
                if (writer != this) return;
                writer = null;
                if (presented) lease.commit();
                else lease.abort();
                if (storage != image) image.arena.close();
                else if (!presented) image.writable.copyFrom(image.pixels);
            }
        }
    }
}
