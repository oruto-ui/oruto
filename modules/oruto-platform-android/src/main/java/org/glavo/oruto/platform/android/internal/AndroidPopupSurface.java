package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// In-window software overlay surface representing an anchored popup inside an Android Activity viewport.
@NotNullByDefault
final class AndroidPopupSurface implements PopupSurface, SoftwarePresentCapability {
    /// No-op listener installed when detached.
    private static final SurfaceEventListener EMPTY = new DetachedListener();

    /// Listener used before attachment and after teardown.
    @NotNullByDefault
    private static final class DetachedListener implements SurfaceEventListener {}

    /// Monotonic identifier source shared across Android surfaces.
    private static final AtomicLong NEXT_ID = new AtomicLong(2L);
    /// Owning top-level window surface.
    private final AndroidWindowSurface owner;
    /// Shared platform event loop.
    private final AndroidEventLoop loop;
    /// Stable logical surface identity.
    private final long id = NEXT_ID.getAndIncrement();
    /// Pending paint coalescing flag.
    private final AtomicBoolean wakeupRequested = new AtomicBoolean();
    /// Guards backing storage and active frame lease.
    private final Object frameLock = new Object();
    /// Placement anchor relative to owner logical coordinates.
    private PopupAnchor anchor;
    /// Requested logical size prior to viewport clamping.
    private Size requestedSize;
    /// Current metrics derived from owner scale and clamped bounds.
    private volatile SurfaceMetrics metrics;
    /// Current lifecycle state mirrored from the owner window.
    private volatile SurfaceLifecycleState state;
    /// Event sink owned by the platform thread.
    private SurfaceEventListener listener = EMPTY;
    /// Backing RGBA8 buffer for overlay composition.
    private byte @Nullable [] backingBytes;
    /// Segment view over [backingBytes].
    private @Nullable MemorySegment backingSegment;
    /// Current exclusive software frame lease.
    private @Nullable Frame currentWriter;
    /// Software submission counter.
    private long sequence;

    /// Creates a popup clamped within [owner]'s logical bounds.
    AndroidPopupSurface(AndroidWindowSurface owner, AndroidEventLoop loop, PopupAnchor anchor, Size logicalSize) {
        this.owner = Objects.requireNonNull(owner);
        this.loop = Objects.requireNonNull(loop);
        this.anchor = Objects.requireNonNull(anchor);
        this.requestedSize = Objects.requireNonNull(logicalSize);
        this.state = owner.lifecycleState();
        this.metrics = computeMetrics();
    }

    /// Exposes software presentation for overlay rendering.
    @Override
    public <C> @Nullable C queryCapability(Class<C> capabilityType) {
        return capabilityType == SoftwarePresentCapability.class ? capabilityType.cast(this) : null;
    }

    /// Replaces or detaches the platform-thread event listener.
    @Override
    public void setEventListener(@Nullable SurfaceEventListener next) {
        listener = next == null ? EMPTY : next;
        if (next != null && state == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Stable surface identifier.
    @Override
    public long surfaceId() {
        return id;
    }

    /// Mirrors the owner window's surface generation.
    @Override
    public long surfaceGeneration() {
        return owner.surfaceGeneration();
    }

    /// Current presentation availability.
    @Override
    public SurfaceLifecycleState lifecycleState() {
        return state;
    }

    /// Current clamped geometry and scale.
    @Override
    public SurfaceMetrics metrics() {
        return metrics;
    }

    /// Current placement anchor.
    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    /// Updates placement and preferred size together.
    @Override
    public void reposition(PopupAnchor nextAnchor, Size nextSize) {
        anchor = Objects.requireNonNull(nextAnchor);
        requestedSize = Objects.requireNonNull(nextSize);
        reflow();
    }

    /// Recomputes clamped metrics after owner resize or DPI changes.
    void reflow() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        var next = computeMetrics();
        if (next.equals(metrics)) return;
        metrics = next;
        synchronized (frameLock) {
            backingBytes = null;
            backingSegment = null;
        }
        listener.onMetricsChanged(next);
        if (state == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Synchronizes popup lifecycle transitions from the owning window.
    void onOwnerLifecycleChanged(SurfaceLifecycleState ownerState) {
        if (state == SurfaceLifecycleState.CLOSED) return;
        if (ownerState == SurfaceLifecycleState.CLOSED) {
            close();
            return;
        }
        if (state == ownerState) return;
        state = ownerState;
        if (ownerState != SurfaceLifecycleState.ACTIVE) {
            wakeupRequested.set(false);
        }
        if (ownerState == SurfaceLifecycleState.HIBERNATED) {
            synchronized (frameLock) {
                backingBytes = null;
                backingSegment = null;
            }
        }
        listener.onLifecycleChanged(ownerState);
    }

    /// Accepts frame pacing updates (driven by the owner loop's VSync policy).
    @Override
    public void setFramePacing(FramePacingConfig config) {
        Objects.requireNonNull(config);
    }

    /// Requests a paint callback on the shared owner event loop.
    @Override
    public void requestWakeup() {
        if (state == SurfaceLifecycleState.ACTIVE && wakeupRequested.compareAndSet(false, true)) {
            loop.requestVsync();
        }
    }

    /// Returns whether this popup has a pending paint request.
    boolean hasPendingWakeup() {
        return state == SurfaceLifecycleState.ACTIVE && wakeupRequested.get();
    }

    /// Dispatches a pending paint request on the platform thread.
    void dispatchPaint() {
        if (state != SurfaceLifecycleState.ACTIVE || !wakeupRequested.compareAndSet(true, false)) return;
        listener.onPaintRequested();
    }

    /// Leases the popup's RGBA8 backing buffer while active.
    @Override
    public @Nullable SoftwareFrame acquireFrame(int physicalWidth, int physicalHeight) {
        synchronized (frameLock) {
            if (currentWriter != null || state != SurfaceLifecycleState.ACTIVE
                    || physicalWidth <= 0 || physicalHeight <= 0) {
                return null;
            }
            int byteSize = Math.multiplyExact(Math.multiplyExact(physicalWidth, 4), physicalHeight);
            if (backingBytes == null || backingBytes.length != byteSize) {
                backingBytes = new byte[byteSize];
                backingSegment = MemorySegment.ofArray(backingBytes);
            }
            currentWriter = new Frame(Objects.requireNonNull(backingSegment), physicalWidth, physicalHeight, ++sequence);
            return currentWriter;
        }
    }

    /// Detaches from the owner window and releases retained storage.
    @Override
    public void close() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        state = SurfaceLifecycleState.CLOSED;
        wakeupRequested.set(false);
        owner.detachPopup(this);
        synchronized (frameLock) {
            backingBytes = null;
            backingSegment = null;
            currentWriter = null;
        }
        try {
            listener.onLifecycleChanged(SurfaceLifecycleState.CLOSED);
        } finally {
            listener = EMPTY;
        }
    }

    /// Computes flipped and clamped logical bounds inside the owner viewport.
    private SurfaceMetrics computeMetrics() {
        var ownerMetrics = owner.metrics();
        var bounds = position(anchor, requestedSize, ownerMetrics.logicalSize());
        float scale = ownerMetrics.scaleFactor();
        int pw = Math.max(1, Math.round(bounds.width() * scale));
        int ph = Math.max(1, Math.round(bounds.height() * scale));
        return new SurfaceMetrics(new Size(bounds.width(), bounds.height()), new IntSize(pw, ph), scale, Rect.EMPTY);
    }

    /// Computes popup placement matching the cross-platform flip and clamp policy.
    private static Rect position(PopupAnchor anchor, Size size, Size owner) {
        float ownerW = Math.max(1f, owner.width());
        float ownerH = Math.max(1f, owner.height());
        var r = anchor.anchorRectLogical();
        var gap = anchor.offsetLogical();
        var flip = anchor.flipRule();
        float w = Math.max(1f, Math.min(size.width(), ownerW));
        float h = Math.max(1f, Math.min(size.height(), ownerH));
        float x = r.x() + gap.x();
        float y = r.maxY() + gap.y();
        if (x + w > ownerW && (flip == PopupFlipRule.FLIP_BOTH || flip == PopupFlipRule.FLIP_HORIZONTAL)) {
            x = r.maxX() - gap.x() - w;
        }
        if (y + h > ownerH && (flip == PopupFlipRule.FLIP_BOTH || flip == PopupFlipRule.FLIP_VERTICAL)) {
            y = r.y() - gap.y() - h;
        }
        return new Rect(Math.clamp(x, 0f, ownerW - w), Math.clamp(y, 0f, ownerH - h), w, h);
    }

    /// Exclusive RGBA8 frame lease backed by the popup's retained byte buffer.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Writable pixel segment.
        private final MemorySegment pixels;
        /// Physical width in pixels.
        private final int width;
        /// Physical height in pixels.
        private final int height;
        /// Monotonic frame identifier.
        private final long frameId;
        /// Guards against double submission.
        private boolean submitted;

        /// Wraps one popup frame lease.
        Frame(MemorySegment pixels, int width, int height, long frameId) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
            this.frameId = frameId;
        }

        /// Top-down RGBA8 pixels.
        @Override public MemorySegment pixels() { return pixels; }
        /// Physical width.
        @Override public int width() { return width; }
        /// Physical height.
        @Override public int height() { return height; }
        /// Packed row stride in bytes.
        @Override public int strideBytes() { return width * 4; }
        /// Android uses RGBA byte order.
        @Override public boolean bgraOrder() { return false; }
        /// Frame sequence number.
        @Override public long frameId() { return frameId; }
        /// Marks the full frame submitted.
        @Override public void present() { present((IntRect) null); }
        /// Marks the supplied damage rectangle submitted.
        @Override public void present(@Nullable IntRect physicalDamage) {
            present(physicalDamage == null ? null : IntDamageRegion.of(physicalDamage));
        }
        /// Marks the damage region submitted.
        @Override public void present(@Nullable IntDamageRegion physicalDamage) {
            synchronized (frameLock) {
                if (submitted || currentWriter != this) throw new IllegalStateException("Inactive popup frame");
                submitted = true;
            }
        }
        /// Releases the exclusive writer slot.
        @Override public void close() {
            synchronized (frameLock) {
                if (currentWriter == this) currentWriter = null;
            }
        }
    }
}
