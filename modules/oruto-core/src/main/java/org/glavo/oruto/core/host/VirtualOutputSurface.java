package org.glavo.oruto.core.host;

import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/// Retained top-down output. A discarded write never changes the published snapshot.
@NotNullByDefault
public class VirtualOutputSurface implements WindowSurface, SoftwarePresentCapability {
    /// Frame submission is independent of the UI event loop.
    @Override public boolean supportsIndependentPresentation() { return true; }

    /// Sampling policy for dedicated consumers.
    private volatile FramePacingConfig pacing = FramePacingConfig.DEFAULT;

    /// Sampling period for independent animation ticks.
    @Override public long compositionIntervalNanos() {
        return pacing.compositionIntervalNanos(16_666_667L);
    }

    /// Optional adapter for headless embedding tests.
    private @Nullable NativeViewHostCapability slots;

    /// Installs a caller-owned adapter before mounting.
    public void setNativeViewHost(@Nullable NativeViewHostCapability value) { host.check(); slots = value; }

    /// UI scheduler.
    private final VirtualOutputHost host;
    /// Stable host-local identifier.
    private final long id;
    /// Parent of an anchored child.
    private final @Nullable VirtualOutputSurface parent;
    /// Children retired with this window.
    private final Set<VirtualOutputSurface> children = new LinkedHashSet<>();
    /// Coalesces redundant invalidations.
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /// Counts posted wakeups for diagnostics and idle verification.
    private final java.util.concurrent.atomic.AtomicLong wakeups = new java.util.concurrent.atomic.AtomicLong();
    /// Current dimensions.
    private volatile SurfaceMetrics metrics;
    /// Presentation eligibility.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// UI notifications.
    private @Nullable SurfaceEventListener listener;
    /// Synchronous output destination.
    private @Nullable RawFrameSink sink;
    /// Shared with an optional dedicated renderer.
    private @Nullable Arena arena;
    /// Retained snapshot and exclusive staging buffer.
    private MemorySegment committed = MemorySegment.NULL, writable = MemorySegment.NULL;
    /// Current storage extent.
    private int width, height;
    /// Byte order flag.
    private boolean bgra;
    /// Shared single-writer lease and monotonic sequence tracker.
    private final RetainedSoftwareFrameBase.LeaseState lease = new RetainedSoftwareFrameBase.LeaseState();
    /// A partial present may leave writes outside the declared damage.
    private boolean restore;

    /// Allocates storage lazily on the first lease.
    VirtualOutputSurface(VirtualOutputHost host, Size size, float scale, @Nullable VirtualOutputSurface parent) {
        this.host = host;
        this.parent = parent;
        id = host.allocateId();
        metrics = dimensions(size, scale);
    }

    /// Rounds each physical axis independently.
    private static SurfaceMetrics dimensions(Size size, float scale) {
        return new SurfaceMetrics(size, new IntSize(Math.max(1, Math.round(size.width() * scale)),
                Math.max(1, Math.round(size.height() * scale))), scale, Rect.EMPTY);
    }

    /// Host-local identity.
    @Override public long surfaceId() { return id; }
    /// No native handle recreation.
    @Override public long surfaceGeneration() { return 1; }
    /// Current scale and extent.
    @Override public SurfaceMetrics metrics() { return metrics; }
    /// Current lifecycle state.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }
    /// Attaches the UI writer.
    @Override public void setEventListener(@Nullable SurfaceEventListener value) { listener = value; }
    /// Virtual time is paced by the caller.
    @Override public void setFramePacing(FramePacingConfig config) { pacing = config; }
    /// Headless surfaces have no caption.
    @Override public void setTitle(String title) {}
    /// Maps visibility to presentation availability.
    @Override public void setVisible(boolean visible) {
        setLifecycleState(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
    }
    /// Exposes virtual window controls, input pane simulation, and software rendering.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (parent == null && type == WindowStateCapability.class) return type.cast(states);
        if (parent == null && type == PointerLockCapability.class) return type.cast(pointer);
        if (parent == null && type == InputPaneCapability.class) return type.cast(inputPane);
        if (type == NativeViewHostCapability.class) return type.cast(slots);
        return type == SoftwarePresentCapability.class ? type.cast(this) : null;
    }

    /// Simulated software-keyboard geometry for deterministic tests.
    private InputPaneGeometry inputPaneGeometry = InputPaneGeometry.CLOSED;
    /// Active input-pane listener.
    private @Nullable java.util.function.Consumer<InputPaneGeometry> inputPaneListener;
    /// Capability adapter exposing {@link #inputPaneGeometry}.
    private final InputPaneCapability inputPane = new InputPaneCapability() {
        @Override public InputPaneGeometry geometry() { return inputPaneGeometry; }
        @Override public void setListener(@Nullable java.util.function.Consumer<InputPaneGeometry> listener) {
            inputPaneListener = listener;
        }
    };

    /// Simulates a software-keyboard / input-pane geometry change on the host thread.
    public void setInputPaneGeometry(InputPaneGeometry next) {
        host.check();
        Objects.requireNonNull(next, "next");
        if (inputPaneGeometry.equals(next)) return;
        inputPaneGeometry = next;
        if (inputPaneListener != null) inputPaneListener.accept(next);
    }

    /// Simulates a change in static safe-area insets without modifying input-pane geometry.
    public void setSafeInsets(Rect safeInsets) {
        host.check();
        Objects.requireNonNull(safeInsets, "safeInsets");
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        var current = metrics;
        metrics = new SurfaceMetrics(current.logicalSize(), current.physicalSize(), current.scaleFactor(), safeInsets);
        if (listener != null) listener.onMetricsChanged(metrics);
    }
    /// Replaces the synchronous receiver.
    public synchronized void setFrameSink(@Nullable RawFrameSink value) { sink = value; }
    /// Changes channel order between frames, discarding incompatible pixels.
    public synchronized void setBGRAOrder(boolean value) {
        if (lease.isLeased()) throw new IllegalStateException("Frame leased");
        if (bgra != value) { release(); bgra = value; }
    }
    /// Submission count across resizes.
    public synchronized long presentedFrameCount() { return lease.sequence(); }
    /// Total coalesced wakeup requests posted to the host event loop.
    public long wakeupCount() { return wakeups.get(); }
    /// Resets the posted wakeup counter.
    public void resetWakeupCount() { wakeups.set(0); }
    /// Borrowed snapshot until the next presentation, reallocation or close.
    public synchronized MemorySegment lastPresentedPixels() { return committed.asReadOnly(); }

    /// Publishes changes to the owning UI writer.
    public void resize(Size logicalSize, float scaleFactor) {
        host.check();
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        metrics = dimensions(states.sizeConstraints().constrain(logicalSize), scaleFactor);
        if (listener != null) listener.onMetricsChanged(metrics);
    }

    /// Simulates a lifecycle transition.
    public void setLifecycleState(SurfaceLifecycleState next) {
        host.check();
        if (next == SurfaceLifecycleState.CLOSED) { close(); return; }
        if (state == SurfaceLifecycleState.CLOSED || state == next) return;
        state = Objects.requireNonNull(next);
        if (listener != null) listener.onLifecycleChanged(next);
        if (next == SurfaceLifecycleState.HIBERNATED) synchronized (this) { if (!lease.isLeased()) release(); }
    }

    /// Delivers an explicit paint opportunity.
    public void triggerPaint() {
        host.check();
        if (listener != null && state == SurfaceLifecycleState.ACTIVE) listener.onPaintRequested();
    }

    /// Simulates a native OS focus transition on this surface.
    public void setFocused(boolean focused) {
        host.check();
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        this.focused = focused;
        if (!focused) pointer.update(false);
        else attention = null;
        if (listener != null) listener.onFocusChanged(focused);
    }

    /// Schedules at most one pending paint.
    @Override public void requestWakeup() {
        if (state == SurfaceLifecycleState.ACTIVE && scheduled.compareAndSet(false, true)) {
            wakeups.incrementAndGet();
            host.post(() -> { scheduled.set(false); triggerPaint(); });
        }
    }

    /// Opens an anchored child with independent retained storage.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        host.check();
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Surface closed");
        var popup = new Child(this, anchor, size);
        children.add(popup);
        return popup;
    }

    /// Virtual popup placement is retained relative to its owner.
    @NotNullByDefault
    private static final class Child extends VirtualOutputSurface implements PopupSurface {
        /// Requested placement.
        private PopupAnchor anchor;
        /// Inherits the parent's scale.
        Child(VirtualOutputSurface parent, PopupAnchor anchor, Size size) {
            super(parent.host, size, parent.metrics.scaleFactor(), parent);
            this.anchor = anchor;
        }
        /// Last placement.
        @Override public PopupAnchor anchor() { return anchor; }
        /// Moves and resizes this popup.
        @Override public void reposition(PopupAnchor next, Size size) {
            anchor = next;
            resize(size, metrics().scaleFactor());
        }
    }

    /// Reuses both buffers while the physical extent is stable.
    @Override public synchronized @Nullable SoftwareFrame acquireFrame(int w, int h) {
        if (state != SurfaceLifecycleState.ACTIVE || w <= 0 || h <= 0) return null;
        if (lease.isLeased()) throw new IllegalStateException("Frame already leased");
        if (w != width || h != height) {
            long bytes = Math.multiplyExact((long) Math.multiplyExact(w, 4), h);
            release();
            arena = Arena.ofShared();
            committed = arena.allocate(bytes, 8);
            writable = arena.allocate(bytes, 8);
            width = w;
            height = h;
        }
        if (restore) {
            writable.copyFrom(committed);
            restore = false;
        }
        lease.begin(w, h);
        return new Lease();
    }

    /// Exclusive write until close.
    @NotNullByDefault
    private final class Lease implements SoftwareFrame {
        /// Candidate frame number.
        private final long number = lease.pending();
        /// Rejects double submission and use after release.
        private boolean submitted, closed;
        /// Staging pixels.
        @Override public MemorySegment pixels() {
            if (closed || submitted) throw new IllegalStateException("Inactive frame");
            return writable;
        }
        /// Physical width.
        @Override public int width() { return width; }
        /// Physical height.
        @Override public int height() { return height; }
        /// Tight row pitch.
        @Override public int strideBytes() { return width * 4; }
        /// Selected channel order.
        @Override public boolean bgraOrder() { return bgra; }
        /// Candidate submission sequence.
        @Override public long frameId() { return number; }
        /// Full presentation.
        @Override public void present() { present((IntRect) null); }
        /// Commits damaged pixels before synchronous delivery.
        @Override public void present(@Nullable IntRect damage) {
            synchronized (VirtualOutputSurface.this) {
                if (closed || submitted || state == SurfaceLifecycleState.CLOSED)
                    throw new IllegalStateException("Inactive frame");
                if (damage == null) committed.copyFrom(writable);
                else {
                    restore = true;
                    var area = damage.intersect(new IntRect(0, 0, width, height));
                    for (int y = area.y(); y < area.bottom(); y++) {
                        long offset = (long) y * strideBytes() + area.x() * 4L;
                        MemorySegment.copy(writable, offset, committed, offset, area.width() * 4L);
                    }
                }
                submitted = true;
                lease.commit();
                if (sink != null) sink.onFrame(number, width, height, strideBytes(), bgra, committed.asReadOnly(), damage);
            }
        }
        /// Rolls back an abandoned write.
        @Override public void close() {
            synchronized (VirtualOutputSurface.this) {
                if (closed) return;
                closed = true;
                if (!submitted && lease.isLeased()) lease.abort();
                if (state == SurfaceLifecycleState.CLOSED || state == SurfaceLifecycleState.HIBERNATED) release();
                else if (!submitted) writable.copyFrom(committed);
            }
        }
    }

    /// Revokes all borrowed snapshots.
    private void release() {
        if (arena != null) arena.close();
        arena = null;
        committed = writable = MemorySegment.NULL;
        restore = false;
        width = height = 0;
    }

    /// Defers storage release if a renderer still owns a lease.
    @Override public void close() {
        host.check();
        if (state == SurfaceLifecycleState.CLOSED) return;
        state = SurfaceLifecycleState.CLOSED;
        attention = null;
        pointer.update(false);
        if (parent != null) parent.children.remove(this);
        else host.remove(this);
        try {
            for (var child : List.copyOf(children)) child.close();
            if (listener != null) listener.onLifecycleChanged(state);
        } finally {
            listener = null;
            inputPaneListener = null;
            synchronized (this) {
                sink = null;
                if (!lease.isLeased()) release();
            }
        }
    }

    /// Simulated keyboard focus.
    private boolean focused = true;
    /// Most recent uncancelled attention request.
    private @Nullable AttentionUrgency attention;
    /// State simulator.
    private final WindowStateTracker states = new WindowStateTracker(this::setWindowState, this::applyBounds,
            value -> attention = value);
    /// Relative pointer simulator.
    private final PointerLockTracker pointer = new PointerLockTracker(this::lock);

    /// Reports outstanding attention.
    public @Nullable AttentionUrgency attentionUrgency() { return attention; }
    /// Simulates an external window manager transition.
    public void setWindowState(WindowState value) {
        host.check();
        if (state != SurfaceLifecycleState.CLOSED) states.update(value);
    }
    /// Applies logical bounds immediately.
    private void applyBounds(WindowSizeConstraints constraints) {
        var next = constraints.constrain(metrics.logicalSize());
        if (!next.equals(metrics.logicalSize())) resize(next, metrics.scaleFactor());
    }
    /// Rejects acquisition when unfocused or closed.
    private boolean lock(boolean locked) {
        host.check();
        if (locked && (!focused || state == SurfaceLifecycleState.CLOSED)) return false;
        return pointer.update(locked);
    }
}
