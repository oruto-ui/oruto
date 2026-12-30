package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.android.AndroidActivityState;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.HibernationCapability;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Primary Android `ANativeWindow` surface supporting hardware WSI handles and RGBA8 software fallback.
@NotNullByDefault
public final class AndroidWindowSurface implements WindowSurface, NativeHandleCapability,
        SoftwarePresentCapability, HibernationCapability {
    /// No-op listener installed when detached.
    private static final SurfaceEventListener EMPTY = new DetachedListener();

    /// Listener used before attachment and after teardown.
    @NotNullByDefault
    private static final class DetachedListener implements SurfaceEventListener {}

    /// Native NDK operations (or fake implementation in tests).
    private final AndroidNativeOps ops;
    /// Shared platform event loop.
    private final AndroidEventLoop loop;
    /// Outgoing Activity bridge.
    private final AndroidHostBridge bridge;
    /// Display topology updated alongside surface metrics.
    private final AndroidDisplays displays;
    /// Surface-scoped IME adapter queried by `WindowHostSession`.
    private final AndroidIme ime;
    /// Surface-scoped accessibility adapter queried by `WindowHostSession`.
    private final AndroidAccessibility accessibility;
    /// Input normalizer translating Android `MotionEvent` batches.
    private final AndroidInputNormalizer inputNormalizer = new AndroidInputNormalizer();
    /// Open in-window popup overlays.
    private final List<AndroidPopupSurface> popups = new ArrayList<>();
    /// Coalesces cross-thread paint requests.
    private final AtomicBoolean wakeupRequested = new AtomicBoolean();
    /// Guards retained software staging buffer, native buffer geometry flag, and active writer lease.
    private final Object frameLock = new Object();
    /// Attached event listener owned by the platform thread.
    private SurfaceEventListener listener = EMPTY;
    /// Current surface metrics snapshot.
    private volatile SurfaceMetrics metrics;
    /// Current lifecycle state (starts `HIBERNATED` until `onSurfaceCreated`).
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.HIBERNATED;
    /// Current incarnation counter incremented on each new `ANativeWindow*`.
    private volatile long surfaceGeneration;
    /// Acquired `ANativeWindow*`, or zero while detached/destroyed.
    private volatile long nativeWindowPtr;
    /// Most recent Activity lifecycle state, or null before first notification.
    private @Nullable AndroidActivityState activityState;
    /// Requested logical visibility flag.
    private boolean visible = true;
    /// Explicit hibernation flag controlled via [HibernationCapability].
    private boolean explicitlyHibernated;
    /// Frame pacing policy.
    private FramePacingConfig pacing = FramePacingConfig.DEFAULT;
    /// Earliest timestamp for the next `CAPPED` frame opportunity.
    private long nextPaintDeadlineNanos;
    /// Whether `ANativeWindow_setBuffersGeometry` succeeded for the current window and size.
    private boolean buffersConfigured;
    /// Retained CPU staging buffer preserving undamaged pixels across partial updates.
    private byte @Nullable [] stagingBytes;
    /// Segment view over [stagingBytes].
    private @Nullable MemorySegment stagingSegment;
    /// Current exclusive software frame lease.
    private @Nullable Frame currentWriter;
    /// Monotonic software frame sequence counter.
    private long sequence;
    /// Total frames successfully posted via software fallback.
    private long softwareFrameCount;

    /// Creates an initially hibernated Android primary window surface.
    public AndroidWindowSurface(AndroidNativeOps ops, AndroidEventLoop loop, AndroidHostBridge bridge,
                         AndroidDisplays displays, AndroidIme ime, AndroidAccessibility accessibility,
                         WindowDescriptor descriptor) {
        this.ops = Objects.requireNonNull(ops);
        this.loop = Objects.requireNonNull(loop);
        this.bridge = Objects.requireNonNull(bridge);
        this.displays = Objects.requireNonNull(displays);
        this.ime = Objects.requireNonNull(ime);
        this.accessibility = Objects.requireNonNull(accessibility);
        float scale = sanitizeScale(bridge.currentDisplayScale());
        this.metrics = buildMetrics(
                Math.max(1, Math.round(descriptor.initialLogicalSize().width() * scale)),
                Math.max(1, Math.round(descriptor.initialLogicalSize().height() * scale)),
                scale,
                Rect.EMPTY);
        this.displays.update(this.metrics);
    }

    /// Exposes native handle, software fallback, hibernation, IME, and accessibility capabilities.
    @Override
    public <C> @Nullable C queryCapability(Class<C> capabilityType) {
        if (capabilityType == NativeHandleCapability.class
                || capabilityType == SoftwarePresentCapability.class
                || capabilityType == HibernationCapability.class) {
            return capabilityType.cast(this);
        }
        if (capabilityType == IMEInputCapability.class) return capabilityType.cast(ime);
        if (capabilityType == AccessibilityCapability.class) return capabilityType.cast(accessibility);
        return null;
    }

    /// Replaces or detaches the platform-thread event listener.
    @Override
    public void setEventListener(@Nullable SurfaceEventListener next) {
        listener = next == null ? EMPTY : next;
        if (next != null && state == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Primary Android window always uses surface id 1.
    @Override
    public long surfaceId() {
        return 1L;
    }

    /// Current surface incarnation incremented on each fresh `ANativeWindow*`.
    @Override
    public long surfaceGeneration() {
        return surfaceGeneration;
    }

    /// Current presentation availability.
    @Override
    public SurfaceLifecycleState lifecycleState() {
        return state;
    }

    /// Current surface dimensions, scale factor, and safe area insets.
    @Override
    public SurfaceMetrics metrics() {
        return metrics;
    }

    /// Presentation completes without re-entering platform message queues.
    @Override
    public boolean supportsIndependentPresentation() {
        return true;
    }

    /// Returns the preferred composition interval derived from pacing or display refresh rate.
    @Override
    public long compositionIntervalNanos() {
        if (pacing.mode() == FramePacingMode.CAPPED) {
            return Math.max(1L, 1_000_000_000L / pacing.maxFps());
        }
        return 1_000_000_000L / Math.max(1, bridge.currentRefreshRateHz());
    }

    /// Android manages window titles at the Activity level.
    @Override
    public void setTitle(String title) {
        Objects.requireNonNull(title);
    }

    /// Controls logical visibility without destroying an acquired `ANativeWindow*`.
    @Override
    public void setVisible(boolean value) {
        if (visible == value) return;
        visible = value;
        applyLifecycleTransition();
    }

    /// Opens an in-window overlay popup anchored inside the Activity viewport.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        var popup = new AndroidPopupSurface(this, loop, anchor, logicalSize);
        popups.add(popup);
        return popup;
    }

    /// Detaches a closed popup from this window's active popup list.
    void detachPopup(AndroidPopupSurface popup) {
        popups.remove(popup);
    }

    /// Updates frame pacing without arming an idle timer.
    @Override
    public void setFramePacing(FramePacingConfig config) {
        pacing = Objects.requireNonNull(config);
        nextPaintDeadlineNanos = 0;
        if (state == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Coalesces paint requests and arms an on-demand `AChoreographer` callback only while active.
    @Override
    public void requestWakeup() {
        if (state == SurfaceLifecycleState.ACTIVE && wakeupRequested.compareAndSet(false, true)) {
            loop.requestVsync();
        }
    }

    /// Returns delay until next paint (`0` due now, `>0` capped delay ms, `-1` idle/inactive).
    public int nextPaintDelayMillis() {
        if (state != SurfaceLifecycleState.ACTIVE) return -1;
        boolean popupPending = false;
        for (int i = 0; i < popups.size(); i++) {
            if (popups.get(i).hasPendingWakeup()) {
                popupPending = true;
                break;
            }
        }
        if (!wakeupRequested.get() && !popupPending) return -1;
        if (pacing.mode() == FramePacingMode.CAPPED && nextPaintDeadlineNanos != 0L) {
            long remaining = nextPaintDeadlineNanos - System.nanoTime();
            if (remaining > 0L) {
                return (int) Math.min(Integer.MAX_VALUE, Math.ceilDiv(remaining, 1_000_000L));
            }
        }
        return 0;
    }

    /// Dispatches due paint notifications for the primary surface and active overlay popups.
    public void dispatchPaint() {
        if (state != SurfaceLifecycleState.ACTIVE) {
            wakeupRequested.set(false);
            return;
        }
        boolean paintPrimary = wakeupRequested.compareAndSet(true, false);
        int rate = switch (pacing.mode()) {
            case CAPPED -> pacing.maxFps();
            case CONTINUOUS_VSYNC -> Math.max(1, bridge.currentRefreshRateHz());
            default -> 0;
        };
        if (paintPrimary) {
            nextPaintDeadlineNanos = rate == 0 ? 0L : System.nanoTime() + 1_000_000_000L / rate;
            listener.onPaintRequested();
        }
        if (!popups.isEmpty()) {
            for (var popup : List.copyOf(popups)) {
                popup.dispatchPaint();
            }
        }
        if (state == SurfaceLifecycleState.ACTIVE && pacing.mode() == FramePacingMode.CONTINUOUS_VSYNC
                && listener != EMPTY) {
            requestWakeup();
        }
    }

    /// Acquires a new `ANativeWindow*`, increments `surfaceGeneration`, and activates rendering when eligible.
    public void surfaceCreated(long windowPtr, int physicalWidth, int physicalHeight, float scaleFactor, Rect safeInsets) {
        if (windowPtr == 0) throw new IllegalArgumentException("Null ANativeWindow pointer");
        if (physicalWidth <= 0 || physicalHeight <= 0) throw new IllegalArgumentException("Invalid surface dimensions");
        if (state == SurfaceLifecycleState.CLOSED) return;
        float scale = sanitizeScale(scaleFactor);
        if (nativeWindowPtr == windowPtr) {
            surfaceChanged(physicalWidth, physicalHeight, scale, safeInsets);
            return;
        }
        ops.nativeWindowAcquire(windowPtr);
        surfaceCreatedPreAcquired(windowPtr, physicalWidth, physicalHeight, scale, safeInsets);
    }

    /// Adopts an `ANativeWindow*` reference already acquired on the caller thread.
    /// Releases the pre-acquired reference if the surface is closed or already tracks [windowPtr].
    public void surfaceCreatedPreAcquired(long windowPtr, int physicalWidth, int physicalHeight,
                                          float scaleFactor, Rect safeInsets) {
        if (windowPtr == 0) throw new IllegalArgumentException("Null ANativeWindow pointer");
        if (physicalWidth <= 0 || physicalHeight <= 0) {
            ops.nativeWindowRelease(windowPtr);
            throw new IllegalArgumentException("Invalid surface dimensions");
        }
        if (state == SurfaceLifecycleState.CLOSED) {
            ops.nativeWindowRelease(windowPtr);
            return;
        }
        float scale = sanitizeScale(scaleFactor);
        if (nativeWindowPtr == windowPtr) {
            ops.nativeWindowRelease(windowPtr);
            surfaceChanged(physicalWidth, physicalHeight, scale, safeInsets);
            return;
        }
        if (nativeWindowPtr != 0) {
            surfaceDestroyed();
        }
        synchronized (frameLock) {
            nativeWindowPtr = windowPtr;
            buffersConfigured = false;
            explicitlyHibernated = false;
        }
        surfaceGeneration = surfaceGeneration + 1L;
        updateMetrics(buildMetrics(physicalWidth, physicalHeight, scale, safeInsets));
        applyLifecycleTransition();
    }

    /// Updates surface geometry, scale factor, and safe insets without replacing the native window.
    public void surfaceChanged(int physicalWidth, int physicalHeight, float scaleFactor, Rect safeInsets) {
        if (physicalWidth <= 0 || physicalHeight <= 0) throw new IllegalArgumentException("Invalid surface dimensions");
        if (state == SurfaceLifecycleState.CLOSED) return;
        synchronized (frameLock) {
            buffersConfigured = false;
        }
        updateMetrics(buildMetrics(physicalWidth, physicalHeight, sanitizeScale(scaleFactor), safeInsets));
        if (state == SurfaceLifecycleState.ACTIVE) requestWakeup();
    }

    /// Updates safe area insets without modifying surface dimensions or device scale.
    public void safeInsetsChanged(Rect safeInsets) {
        if (state == SurfaceLifecycleState.CLOSED) return;
        var current = metrics;
        updateMetrics(new SurfaceMetrics(current.logicalSize(), current.physicalSize(),
                current.scaleFactor(), Objects.requireNonNull(safeInsets)));
    }

    /// Synchronously hibernates the session, releases retained buffers, and calls `ANativeWindow_release`.
    public void surfaceDestroyed() {
        if (!popups.isEmpty()) {
            for (var popup : List.copyOf(popups)) popup.close();
        }
        wakeupRequested.set(false);
        loop.cancelVsync();
        cancelActivePointers(System.nanoTime());
        if (state != SurfaceLifecycleState.CLOSED) {
            boolean wasHibernated = state == SurfaceLifecycleState.HIBERNATED;
            state = SurfaceLifecycleState.HIBERNATED;
            explicitlyHibernated = false;
            // Must NOT hold frameLock while listener executes FramePump.hibernate().
            if (!wasHibernated) {
                listener.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
            }
        }
        long oldPtr;
        synchronized (frameLock) {
            stagingBytes = null;
            stagingSegment = null;
            buffersConfigured = false;
            oldPtr = nativeWindowPtr;
            nativeWindowPtr = 0;
        }
        if (oldPtr != 0) {
            ops.nativeWindowRelease(oldPtr);
        }
    }

    /// Applies Activity lifecycle transitions (`CREATED`..`DESTROYED`).
    public void activityLifecycle(AndroidActivityState next) {
        activityState = Objects.requireNonNull(next);
        if (next == AndroidActivityState.DESTROYED) {
            if (nativeWindowPtr != 0) {
                surfaceDestroyed();
            }
            listener.onCloseRequested();
            loop.requestExit();
            return;
        }
        applyLifecycleTransition();
    }

    /// Normalizes and dispatches an Android `MotionEvent` batch onto the platform listener.
    public void dispatchMotionEvent(int actionMasked, int actionIndex, int pointerCount,
                             int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
                             float scrollX, float scrollY, int buttonState, int metaState, long eventTimeNanos) {
        var events = inputNormalizer.normalize(actionMasked, actionIndex, pointerCount,
                pointerIds, toolTypes, xs, ys, pressures, scrollX, scrollY,
                buttonState, metaState, eventTimeNanos, metrics.scaleFactor());
        for (int i = 0; i < events.size(); i++) {
            listener.onPointerEvent(events.get(i));
        }
    }

    /// Dispatches a translated Android key event to the platform listener.
    public void dispatchKeyEvent(int action, int keyCode, int unicodeChar, int metaState,
                          int repeatCount, long eventTimeNanos) {
        listener.onKeyEvent(AndroidKeyMapper.toHostKeyEvent(
                action, keyCode, unicodeChar, metaState, repeatCount, eventTimeNanos));
    }

    /// Dispatches a raw synthetic key event (used for password-mode IME commits).
    public void dispatchRawKeyEvent(org.glavo.oruto.spi.surface.HostKeyEvent event) {
        listener.onKeyEvent(event);
    }

    /// Suspends presentation and releases retained staging memory while keeping logical state intact.
    @Override
    public void hibernate() {
        if (state == SurfaceLifecycleState.CLOSED || state == SurfaceLifecycleState.HIBERNATED) return;
        explicitlyHibernated = true;
        wakeupRequested.set(false);
        loop.cancelVsync();
        state = SurfaceLifecycleState.HIBERNATED;
        for (var popup : List.copyOf(popups)) popup.onOwnerLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
        listener.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
        synchronized (frameLock) {
            stagingBytes = null;
            stagingSegment = null;
            buffersConfigured = false;
        }
    }

    /// Reactivates presentation after explicit hibernation when an `ANativeWindow*` is bound.
    @Override
    public void resume() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        explicitlyHibernated = false;
        applyLifecycleTransition();
    }

    /// Returns the borrowed `ANativeWindow*`, or zero when hibernated or closed.
    @Override
    public long nativeHandle() {
        return state == SurfaceLifecycleState.HIBERNATED || state == SurfaceLifecycleState.CLOSED
                ? 0L : nativeWindowPtr;
    }

    /// Identifies the handle as an Android `ANativeWindow`.
    @Override
    public NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.ANDROID_NATIVE_WINDOW;
    }

    /// Android native windows do not require a paired display handle.
    @Override
    public long nativeDisplayHandle() {
        return 0L;
    }

    /// Leases the retained RGBA8 staging buffer for CPU rendering and submission via `ANativeWindow_lock`.
    @Override
    public @Nullable SoftwareFrame acquireFrame(int physicalWidth, int physicalHeight) {
        synchronized (frameLock) {
            if (currentWriter != null || state != SurfaceLifecycleState.ACTIVE || nativeWindowPtr == 0) {
                return null;
            }
            var size = metrics.physicalSize();
            if (physicalWidth <= 0 || physicalHeight <= 0
                    || physicalWidth != size.width() || physicalHeight != size.height()) {
                return null;
            }
            int byteSize = Math.multiplyExact(Math.multiplyExact(physicalWidth, 4), physicalHeight);
            if (stagingBytes == null || stagingBytes.length != byteSize) {
                stagingBytes = new byte[byteSize];
                stagingSegment = MemorySegment.ofArray(stagingBytes);
            }
            currentWriter = new Frame(Objects.requireNonNull(stagingSegment), physicalWidth, physicalHeight, ++sequence);
            return currentWriter;
        }
    }

    /// Total frames submitted through the software presentation path.
    long softwareFrameCount() {
        return softwareFrameCount;
    }

    /// Releases any acquired `ANativeWindow*`, closes popups, and permanently retires the surface.
    @Override
    public void close() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        if (nativeWindowPtr != 0 || state != SurfaceLifecycleState.HIBERNATED) {
            surfaceDestroyed();
        }
        state = SurfaceLifecycleState.CLOSED;
        try {
            listener.onLifecycleChanged(SurfaceLifecycleState.CLOSED);
        } finally {
            listener = EMPTY;
        }
    }

    /// Publishes new metrics to the display topology, listener, and open popups.
    private void updateMetrics(SurfaceMetrics next) {
        metrics = next;
        displays.update(next);
        listener.onMetricsChanged(next);
        if (!popups.isEmpty()) {
            for (var popup : List.copyOf(popups)) popup.reflow();
        }
    }

    /// Recomputes and notifies lifecycle changes based on window handle, visibility, and Activity state.
    private void applyLifecycleTransition() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        var target = computeTargetState();
        if (target == state) return;
        var previous = state;
        state = target;
        if (target != SurfaceLifecycleState.ACTIVE) {
            wakeupRequested.set(false);
            loop.cancelVsync();
            cancelActivePointers(System.nanoTime());
            if (previous == SurfaceLifecycleState.ACTIVE) {
                listener.onFocusChanged(false);
            }
            for (var popup : List.copyOf(popups)) popup.onOwnerLifecycleChanged(target);
            listener.onLifecycleChanged(target);
        } else {
            for (var popup : List.copyOf(popups)) popup.onOwnerLifecycleChanged(target);
            listener.onLifecycleChanged(target);
            listener.onFocusChanged(true);
            requestWakeup();
        }
    }

    /// Cancels tracked pointer gestures when focus or presentation is lost.
    private void cancelActivePointers(long timestampNanos) {
        var canceled = inputNormalizer.cancelAll(timestampNanos);
        for (int i = 0; i < canceled.size(); i++) {
            listener.onPointerEvent(canceled.get(i));
        }
    }

    /// Determines the effective surface lifecycle state from current host conditions.
    private SurfaceLifecycleState computeTargetState() {
        if (state == SurfaceLifecycleState.CLOSED) return SurfaceLifecycleState.CLOSED;
        if (nativeWindowPtr == 0 || explicitlyHibernated) return SurfaceLifecycleState.HIBERNATED;
        if (!visible) return SurfaceLifecycleState.OCCLUDED;
        if (activityState != null && activityState != AndroidActivityState.RESUMED) {
            return SurfaceLifecycleState.OCCLUDED;
        }
        return SurfaceLifecycleState.ACTIVE;
    }

    /// Constructs [SurfaceMetrics] from physical pixels, density scale, and logical safe area insets.
    private static SurfaceMetrics buildMetrics(int physicalWidth, int physicalHeight, float scale, Rect safeInsets) {
        var logical = new Size(physicalWidth / scale, physicalHeight / scale);
        return new SurfaceMetrics(logical, new IntSize(physicalWidth, physicalHeight), scale,
                Objects.requireNonNull(safeInsets));
    }

    /// Normalizes invalid density reports to 1.0.
    private static float sanitizeScale(float scale) {
        return Float.isFinite(scale) && scale > 0f ? scale : 1f;
    }

    /// Exclusive staging lease copying damaged rows into a locked `ANativeWindow_Buffer`.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Writable staging pixels.
        private final MemorySegment pixels;
        /// Physical frame width.
        private final int width;
        /// Physical frame height.
        private final int height;
        /// Surface-local submission identifier.
        private final long frameId;
        /// Bytes copied into the locked native window buffer.
        private long syncedBytes;
        /// Prevents duplicate submissions.
        private boolean submitted;

        /// Wraps one staging buffer lease.
        Frame(MemorySegment pixels, int width, int height, long frameId) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
            this.frameId = frameId;
        }

        /// Top-down RGBA8 staging pixels.
        @Override public MemorySegment pixels() { return pixels; }
        /// Physical width in pixels.
        @Override public int width() { return width; }
        /// Physical height in pixels.
        @Override public int height() { return height; }
        /// Staging row stride in bytes (`width * 4`).
        @Override public int strideBytes() { return width * 4; }
        /// Android `WINDOW_FORMAT_RGBA_8888` uses RGBA byte order.
        @Override public boolean bgraOrder() { return false; }
        /// Lease identifier.
        @Override public long frameId() { return frameId; }
        /// Bytes copied during the last submission.
        @Override public long lastSyncedBytes() { return syncedBytes; }
        /// Submits full surface damage.
        @Override public void present() { present((IntRect) null); }
        /// Submits a single damage rectangle.
        @Override public void present(@Nullable IntRect physicalDamage) {
            present(physicalDamage == null ? null : IntDamageRegion.of(physicalDamage));
        }

        /// Locks the native window buffer, copies rows using `stridePixels * 4` bytes, and unlocks/posts.
        @Override
        public void present(@Nullable IntDamageRegion physicalDamage) {
            synchronized (frameLock) {
                if (submitted || currentWriter != this) {
                    throw new IllegalStateException("Inactive software frame");
                }
                submitted = true;
                if (physicalDamage != null && physicalDamage.isEmpty()) {
                    syncedBytes = 0L;
                    return;
                }
                if (state != SurfaceLifecycleState.ACTIVE || nativeWindowPtr == 0) {
                    syncedBytes = 0L;
                    return;
                }
                long windowPtr = nativeWindowPtr;
                boolean initialFrame = !buffersConfigured;
                if (initialFrame) {
                    int rc = ops.nativeWindowSetBuffersGeometry(
                            windowPtr, width, height, AndroidNdk.WINDOW_FORMAT_RGBA_8888);
                    if (rc != 0) {
                        ops.log(AndroidNdk.ANDROID_LOG_WARN, "OrutoAndroid",
                                "ANativeWindow_setBuffersGeometry failed: " + rc);
                        syncedBytes = 0L;
                        return;
                    }
                    buffersConfigured = true;
                }
                @Nullable IntRect requestedDirty = initialFrame || physicalDamage == null
                        ? null : physicalDamage.bounds();
                @Nullable var locked = ops.nativeWindowLock(windowPtr, requestedDirty);
                if (locked == null) {
                    syncedBytes = 0L;
                    return;
                }
                try {
                    int copyW = Math.min(width, locked.width());
                    int copyH = Math.min(height, locked.height());
                    if (locked.stridePixels() < locked.width() || copyW <= 0 || copyH <= 0) {
                        syncedBytes = 0L;
                        return;
                    }
                    var dirty = locked.dirtyBounds();
                    int left = Math.clamp(dirty.x(), 0, copyW);
                    int top = Math.clamp(dirty.y(), 0, copyH);
                    int right = Math.clamp((long) dirty.x() + dirty.width(), left, copyW);
                    int bottom = Math.clamp((long) dirty.y() + dirty.height(), top, copyH);
                    long srcRowStrideBytes = (long) width * 4L;
                    // Android ANativeWindow_Buffer.stride is in PIXELS, not bytes.
                    long dstRowStrideBytes = Math.multiplyExact((long) locked.stridePixels(), 4L);
                    long copyRowBytes = (long) (right - left) * 4L;
                    if (copyRowBytes > 0L && bottom > top) {
                        long xOffsetBytes = (long) left * 4L;
                        for (int y = top; y < bottom; y++) {
                            long srcOffset = y * srcRowStrideBytes + xOffsetBytes;
                            long dstOffset = y * dstRowStrideBytes + xOffsetBytes;
                            MemorySegment.copy(pixels, srcOffset, locked.bits(), dstOffset, copyRowBytes);
                        }
                        syncedBytes = copyRowBytes * (bottom - top);
                        softwareFrameCount++;
                    } else {
                        syncedBytes = 0L;
                    }
                } finally {
                    ops.nativeWindowUnlockAndPost(windowPtr);
                }
            }
        }

        /// Releases the exclusive software writer slot.
        @Override
        public void close() {
            synchronized (frameLock) {
                if (currentWriter == this) currentWriter = null;
            }
        }
    }
}
