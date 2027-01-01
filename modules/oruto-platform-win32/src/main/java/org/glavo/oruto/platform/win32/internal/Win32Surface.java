package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Common HWND lifecycle and input dispatch for primary windows and owned popups.
@NotNullByDefault
abstract class Win32Surface implements Surface, NativeHandleCapability, HibernationCapability {
    /// Software blits complete without platform message dispatch.
    @Override public boolean supportsIndependentSoftwarePresentation() { return true; }

    /// Live refresh interval of the monitor currently hosting this surface.
    private volatile long monitorIntervalNanos = 16_666_667L;

    /// Sampling period for independent animation ticks.
    @Override public long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(monitorIntervalNanos);
    }

    /// Updates [monitorIntervalNanos] from the monitor hosting this HWND.
    final void refreshMonitorInterval() {
        if (state == SurfaceLifecycleState.CLOSED) return;
        try {
            long id = MonitorFromWindow.pointer(hwnd, 2).address();
            monitorIntervalNanos = loop.displays.frameIntervalNanosForMonitor(id);
        } catch (RuntimeException ignored) {
            // Keep prior interval if display enumeration is unavailable.
        }
    }

    /// Current client cursor and shell drop registration.
    private final WindowDesktop desktop = new WindowDesktop(this);
    /// Stable identity independent of HWND reuse.
    private static final AtomicLong IDS = new AtomicLong();
    /// Globally unique instance number.
    private final long id = IDS.incrementAndGet();
    /// Owning message pump.
    final Win32EventLoop loop;
    /// Native handle for the life of this surface.
    final MemorySegment hwnd;
    /// Sole owner of GDI resources.
    final DIBPresenter presenter = new DIBPresenter(this);
    /// Optional DirectComposition / MPO auxiliary plane capability (Windows 8.1+ when dcomp.dll is available).
    final Win32PlaneComposition planeComposition = new Win32PlaneComposition();
    /// Coalesces wakeups posted concurrently.
    /// Shared frame-pacing wakeup coordinator.
    private final PacedWakeupController pacingController = new PacedWakeupController();
    /// Input tracking state, including in-flight character pairs.
    final WindowInput input = new WindowInput(this);
    /// Custom caption and overlay policy.
    private final WindowFrame frame = new WindowFrame(this);
    /// Native composition state.
    private final Win32IME ime = new Win32IME(this);
    /// Accessibility callbacks are activated by WM_GETOBJECT.
    private final @Nullable Win32UIA uia;
    /// Current client extent and DPI.
    private volatile SurfaceMetrics metrics;
    /// Published availability for the optional worker thread.
    private volatile SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Protects owner teardown against reentry from a popup's close callback.
    private boolean closing;
    /// Platform-thread listener.
    private @Nullable SurfaceEventListener listener;
    /// Whether the per-window wakeup timer is armed.
    private boolean timerPending;
    /// Live-resize loop, erase-background suppression, and merged-titlebar caption button state.
    private final Win32LiveResizeState liveResizeState = new Win32LiveResizeState();
    /// Private HWND-local timer identifier.
    private static final long TIMER = 0x4F52;
    /// Live-resize fallback timer identifier, active strictly between WM_ENTERSIZEMOVE and WM_EXITSIZEMOVE.
    private static final long LIVE_RESIZE_TIMER = 0x4F53;

    /// Attaches after CreateWindowExW has finished synchronous initialization.
    Win32Surface(Win32EventLoop loop, MemorySegment hwnd) {
        this.loop = loop;
        this.hwnd = hwnd;
        try {
            metrics = readMetrics();
            refreshMonitorInterval();
            uia = UiaReturnRawElementProvider.available() ? new Win32UIA(this) : null;
            loop.attach(this);
        } catch (Throwable failure) {
            DestroyWindow.check(hwnd);
            throw failure;
        }
    }

    /// Retrieves the real client dimensions even when WM_SIZE truncates to WORDs.
    private SurfaceMetrics readMetrics() {
        try (var temp = Arena.ofConfined()) {
            var rect = temp.allocate(16, 4);
            GetClientRect.exactCheck(hwnd, rect);
            int w = rect.get(JAVA_INT, 8);
            int h = rect.get(JAVA_INT, 12);
            float scale = Win32DPI.window(hwnd) / 96f;
            return new SurfaceMetrics(new Size(w / scale, h / scale), new IntSize(w, h), scale, Rect.EMPTY);
        }
    }

    /// Publishes changed metrics synchronously to support modal resize loops.
    private void refreshMetrics() {
        refreshMonitorInterval();
        var next = readMetrics();
        if (!next.equals(metrics)) {
            metrics = next;
            if (listener != null) listener.onMetricsChanged(next);
        }
    }

    /// Explicit placement already uses the destination monitor's physical pixels.
    private boolean placing;

    /// Keeps a synchronous DPI notification from scaling an explicit size twice.
    final void placeWindow(IntRect bounds) {
        boolean previous = placing;
        placing = true;
        try {
            SetWindowPos.check(hwnd, NULL, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 0x14);
        } finally {
            placing = previous;
        }
        refreshMetrics();
    }

    /// Adopts the system-suggested physical RECT exactly once per DPI transition.
    @SuppressWarnings("restricted")
    private void resizeForDPI(long suggested) {
        if (placing) return;
        var rect = MemorySegment.ofAddress(suggested).reinterpret(16);
        int x = rect.get(JAVA_INT, 0);
        int y = rect.get(JAVA_INT, 4);
        SetWindowPos.check(hwnd, NULL, x, y, rect.get(JAVA_INT, 8) - x, rect.get(JAVA_INT, 12) - y, 0x14);
        refreshMetrics();
    }

    /// Routes messages with an explicit LRESULT before ordinary event dispatch.
    final long intercept(int message, long wParam, long lParam) {
        if (closing) return Long.MIN_VALUE;
        return switch (message) {
            case Win32LiveResizeState.WM_ERASEBKGND ->
                    (liveResizeState.shouldSuppressEraseBackground() || presenter.sequence() > 0) ? 1 : Long.MIN_VALUE;
            case 0x0020 -> desktop.setCursorMessage(lParam);
            case 0x003D -> uia != null && (int) lParam == -25 ? uia.getObject(wParam, lParam) : Long.MIN_VALUE;
            case 0x0083 -> wParam != 0 ? frame.calculate(lParam) : Long.MIN_VALUE;
            case 0x0084 -> frame.hit(lParam);
            default -> Long.MIN_VALUE;
        };
    }

    /// Handles native messages that need no additional DefWindowProcW processing.
    final boolean dispatch(int message, long wParam, long lParam) {
        if (state == SurfaceLifecycleState.CLOSED) return false;
        switch (message) {
            case 0x0003 -> { // WM_MOVE
                refreshMonitorInterval();
                onMoved();
                return false;
            }
            case 0x0024 -> {
                if (!(this instanceof Win32WindowSurface window)) return false;
                window.policy.tracking(lParam);
                return true;
            }
            case 0x0002 -> { input.unlock(); return false; }
            case 0x0005 -> { // WM_SIZE
                if (this instanceof Win32WindowSurface window) window.policy.refresh();
                if (wParam == 1) {
                    if (state != SurfaceLifecycleState.HIBERNATED) transition(SurfaceLifecycleState.OCCLUDED);
                } else {
                    boolean wasOccluded = state == SurfaceLifecycleState.OCCLUDED;
                    refreshMetrics();
                    if (this instanceof Win32WindowSurface window) {
                        window.resizeChild();
                        if (wasOccluded) window.notifySlots();
                    }
                    if (state != SurfaceLifecycleState.HIBERNATED) {
                        transition(SurfaceLifecycleState.ACTIVE);
                        if (listener != null) {
                            listener.onPaintRequested();
                            liveResizeState.markFirstFramePresented();
                        }
                    }
                }
            }
            case Win32LiveResizeState.WM_ENTERSIZEMOVE -> {
                if (liveResizeState.enterLiveResize(state == SurfaceLifecycleState.ACTIVE)) {
                    if (SetTimer.exactLong(hwnd, LIVE_RESIZE_TIMER, Win32LiveResizeState.LIVE_RESIZE_INTERVAL_MS, NULL) == 0) {
                        liveResizeState.markTimerDisarmed();
                    }
                }
                return false;
            }
            case Win32LiveResizeState.WM_EXITSIZEMOVE -> {
                if (liveResizeState.exitLiveResize()) {
                    KillTimer.exactInt(hwnd, LIVE_RESIZE_TIMER);
                }
                refreshMetrics();
                if (state == SurfaceLifecycleState.ACTIVE && listener != null) {
                    listener.onPaintRequested();
                    liveResizeState.markFirstFramePresented();
                }
                return false;
            }
            case 0x001A, 0x031A, 0x0320 -> {
                loop.refreshAppearance();
                frame.refreshAppearance();
                return false;
            }
            case 0x0233 -> desktop.drop(MemorySegment.ofAddress(wParam), input.modifiers());
            case 0x02E0 -> resizeForDPI(lParam);
            case 0x000F -> paint(hwnd);
            case 0x0113 -> { // WM_TIMER
                if (wParam == LIVE_RESIZE_TIMER) {
                    if (!liveResizeState.isLiveResizing() || state != SurfaceLifecycleState.ACTIVE) {
                        if (liveResizeState.disarmTimerIfArmed()) {
                            KillTimer.exactInt(hwnd, LIVE_RESIZE_TIMER);
                        }
                        return true;
                    }
                    refreshMetrics();
                    if (listener != null) {
                        listener.onPaintRequested();
                        liveResizeState.markFirstFramePresented();
                    }
                    return true;
                }
                if (wParam != TIMER) return false;
                if (timerPending) {
                    cancelTimer();
                    deliverWakeup();
                }
            }
            case 0x0010 -> {
                if (listener == null) close();
                else listener.onCloseRequested();
            }
            case 0x00A0, 0x00A1, 0x00A2, 0x00A3, 0x02A2 -> {
                return frame.titlebarMode() == TitlebarMode.MERGED && nonClientPointer(message, wParam, lParam);
            }
            case 0x001F -> { // WM_CANCELMODE
                input.cancel(listener);
                cancelNcButton();
                return false;
            }
            case 0x0007, 0x0008 -> {
                if (message == 8) input.unlock();
                if (message == 8) {
                    input.cancel(listener);
                    cancelNcButton();
                }
                if (listener != null) listener.onFocusChanged(message == 7);
            }
            default -> {
                if (message == 0x0215) cancelNcButton();
                if (ime.dispatch(message, lParam)) return true;
                return listener != null && input.dispatch(message, wParam, lParam, listener);
            }
        }
        return true;
    }

    /// Hook invoked when the native window moves on screen.
    void onMoved() {}

    /// Releases any active merged-titlebar caption button press without invoking its window command.
    private void cancelNcButton() {
        if (!liveResizeState.cancelNcPress()) return;
        if (listener != null) {
            listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.CANCEL,
                    0, 0, 0, 0, 0, 0, input.modifiers(), System.nanoTime()));
        }
    }

    /// Forwards merged-titlebar caption button pointer transitions while allowing DefWindowProcW
    /// to own Windows 11 Snap Layout popup timing on HTMAXBUTTON.
    private boolean nonClientPointer(int message, long wParam, long lParam) {
        int hit = (int) wParam;
        boolean hadPress = liveResizeState.pressedNcButton() != 0;
        var transition = liveResizeState.onNcMessage(message, hit);
        if (transition.action() == Win32LiveResizeState.NcAction.PASS_THROUGH) return false;
        if (transition.action() == Win32LiveResizeState.NcAction.CONSUME) return !transition.passToDefWindowProc();
        if (transition.action() == Win32LiveResizeState.NcAction.LEAVE) {
            if (listener != null) {
                if (hadPress) {
                    listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.CANCEL,
                            0, 0, 0, 0, 0, 0, input.modifiers(), System.nanoTime()));
                }
                listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.LEAVE,
                        0, 0, 0, 0, 0, 0, input.modifiers(), System.nanoTime()));
            }
            return !transition.passToDefWindowProc();
        }
        if (transition.action() == Win32LiveResizeState.NcAction.CANCEL) {
            if (listener != null) {
                listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.CANCEL,
                        0, 0, 0, 0, 0, 0, input.modifiers(), System.nanoTime()));
            }
            return !transition.passToDefWindowProc();
        }
        int px = (short) lParam;
        int py = (short) (lParam >>> 16);
        try (var temp = Arena.ofConfined()) {
            var point = temp.allocate(8, 4);
            point.set(JAVA_INT, 0, px);
            point.set(JAVA_INT, 4, py);
            ScreenToClient.exactCheck(hwnd, point);
            px = point.get(JAVA_INT, 0);
            py = point.get(JAVA_INT, 4);
        }
        float scale = metrics.scaleFactor();
        float lx = px / scale, ly = py / scale;
        int mods = input.modifiers();
        long now = System.nanoTime();
        switch (transition.action()) {
            case MOVE -> {
                if (transition.armTrackMouse()) {
                    try (var temp = Arena.ofConfined()) {
                        var req = temp.allocate(Win32ABI.CURRENT.track);
                        req.set(JAVA_INT, 0, (int) req.byteSize());
                        req.set(JAVA_INT, 4, Win32LiveResizeState.TME_NONCLIENT_LEAVE);
                        req.set(ADDRESS, 8, hwnd);
                        liveResizeState.setNcTracking(TrackMouseEvent.number(req) != 0);
                    }
                }
                if (listener != null) {
                    listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                            lx, ly, 0, 0, 0, liveResizeState.pressedNcButton() != 0 ? 1 : 0, mods, now));
                }
            }
            case DOWN -> {
                if (listener != null) {
                    listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.DOWN,
                            lx, ly, 0, 0, 1, 1, mods, now));
                }
            }
            case UP_EXECUTE -> {
                if (listener != null) {
                    listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.UP,
                            lx, ly, 0, 0, 1, 0, mods, now));
                }
                if (state != SurfaceLifecycleState.CLOSED) {
                    int cmd = transition.commandHit();
                    if (cmd == Win32LiveResizeState.HTMINBUTTON) ShowWindow.number(hwnd, 6);
                    else if (cmd == Win32LiveResizeState.HTMAXBUTTON && (GetWindowLongW.number(hwnd, -16) & 0x10000) != 0) {
                        ShowWindow.number(hwnd, IsZoomed.number(hwnd) != 0 ? 9 : 3);
                    } else if (cmd == Win32LiveResizeState.HTCLOSE) {
                        PostMessageW.exactCheck(hwnd, 0x0010, 0, 0);
                    }
                }
            }
            default -> {}
        }
        return !transition.passToDefWindowProc();
    }

    /// Validates the update region even if a client callback fails.
    final void paint(MemorySegment target) {
        try (var temp = Arena.ofConfined()) {
            var paint = temp.allocate(Win32ABI.CURRENT.paint);
            var dc = BeginPaint.handle(target, paint);
            try {
                if (target.address() != presentationHandle().address()) return;
                long before = presenter.sequence();
                if (state == SurfaceLifecycleState.ACTIVE && listener != null) {
                    listener.onPaintRequested();
                    liveResizeState.markFirstFramePresented();
                }
                if (presenter.sequence() == before || !presenter.lastPresentFull()) presenter.repaint(dc);
                if (presenter.sequence() > 0) liveResizeState.markFirstFramePresented();
            } finally {
                EndPaint.number(target, paint);
            }
        }
    }

    /// Whether this surface is neither closing nor closed.
    final boolean isLive() {
        return !closing && state != SurfaceLifecycleState.CLOSED;
    }

    /// Checks native thread and window lifetime.
    final void requireLive() {
        loop.checkOwner();
        if (!isLive()) throw new IllegalStateException("Closed surface");
    }

    /// Notifies once per lifecycle change.
    final void transition(SurfaceLifecycleState next) {
        if (state != next && state != SurfaceLifecycleState.CLOSED) {
            state = next;
            if (next != SurfaceLifecycleState.ACTIVE) {
                if (timerPending) {
                    cancelTimer();
                    pacingController.clearPending();
                }
                if (liveResizeState.disarmTimerIfArmed()) {
                    KillTimer.exactInt(hwnd, LIVE_RESIZE_TIMER);
                }
                input.cancel(listener);
            }
            if (listener != null) listener.onLifecycleChanged(next);
        }
    }

    /// Suspends presentation without destroying the HWND or outstanding leases.
    @Override
    public final void hibernate() {
        requireLive();
        try {
            transition(SurfaceLifecycleState.HIBERNATED);
        } finally {
            presenter.hibernate();
        }
    }

    /// Resumes presentation with fresh storage.
    @Override
    public final void resume() {
        requireLive();
        if (state == SurfaceLifecycleState.HIBERNATED) {
            transition(SurfaceLifecycleState.ACTIVE);
            requestWakeup();
        }
    }

    /// Configures the platform-thread event recipient.
    @Override
    public final void setEventListener(@Nullable SurfaceEventListener listener) {
        requireLive();
        if (this.listener != listener) input.cancel(this.listener);
        this.listener = listener;
    }

    /// Stable platform identity.
    @Override
    public final long surfaceId() {
        return id;
    }

    /// Each object represents one HWND incarnation.
    @Override
    public final long surfaceGeneration() {
        return 1;
    }

    /// Identifies both top-level and popup windows as HWNDs.
    @Override
    public final NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.WIN32_HWND;
    }

    /// Win32 HWND, or zero after close.
    @Override
    public final long nativeHandle() {
        return state == SurfaceLifecycleState.CLOSED ? 0 : presentationHandle().address();
    }

    /// Current availability.
    @Override
    public final SurfaceLifecycleState lifecycleState() {
        return state;
    }

    /// Last published extent.
    @Override
    public final SurfaceMetrics metrics() {
        return metrics;
    }

    /// Records the caller's preference for explicit wakeups.
    @Override
    public final void setFramePacing(FramePacingConfig config) {
        requireLive();
        pacingController.setFramePacing(config);
        pacingController.resetPacingClock();
        if (timerPending) {
            cancelTimer();
            loop.requestFrame(this);
        }
    }

    /// Cancels the active capped request before rearming or retiring a surface.
    private void cancelTimer() {
        KillTimer.exactInt(hwnd, TIMER);
        timerPending = false;
    }

    /// Only an explicitly requested frame can arm a timer. Native exposure stays synchronous.
    void deliverWakeup() {
        boolean active = state == SurfaceLifecycleState.ACTIVE;
        long now = System.nanoTime();
        if (active && pacingController.framePacing().mode() == FramePacingMode.CAPPED) {
            long delay = pacingController.nextWaitTimeoutMillis(now, true, monitorIntervalNanos);
            if (delay > 0L) {
                if (SetTimer.exactLong(hwnd, TIMER, (int) Math.min(Integer.MAX_VALUE, delay), NULL) != 0) {
                    timerPending = true;
                    return;
                }
            }
            pacingController.markPresented(now);
        }
        pacingController.clearPending();
        if (active && listener != null) listener.onPaintRequested();
    }

    /// Coalesces explicit requests; idle windows have no timer.
    @Override
    public final void requestWakeup() {
        if (state == SurfaceLifecycleState.ACTIVE && pacingController.requestWakeup()) {
            loop.requestFrame(this);
        }
    }

    /// Returns the IME capability associated with this surface.
    IMEInputCapability imeCapability() {
        return ime;
    }

    /// Exposes optional services independently of the core surface contract.
    @Override
    public final <C> @Nullable C queryCapability(Class<C> capabilityType) {
        if (this instanceof Win32WindowSurface window) {
            if (capabilityType == WindowStateCapability.class) return capabilityType.cast(window.policy.states);
            if (capabilityType == PointerLockCapability.class) return capabilityType.cast(input.pointer);
            if (capabilityType == WindowModalityCapability.class) return capabilityType.cast(window);
        }
        if (capabilityType == WindowPlacementCapability.class && this instanceof WindowSurface) {
            loop.displays();
            return capabilityType.cast(this);
        }
        if (capabilityType == HibernationCapability.class) return capabilityType.cast(this);
        if (capabilityType == DropTargetCapability.class || capabilityType == CursorCapability.class) {
            return capabilityType.cast(desktop);
        }
        if (capabilityType == IMEInputCapability.class) return capabilityType.cast(imeCapability());
        if (capabilityType == AccessibilityCapability.class) return capabilityType.cast(uia);
        if (capabilityType == WindowBackdropCapability.class && this instanceof WindowSurface
                || capabilityType == WindowFrameStyleCapability.class
                || capabilityType == OverlayCapability.class
                || (capabilityType == TitlebarCapability.class && this instanceof WindowSurface)) {
            return capabilityType.cast(frame);
        }
        if (capabilityType == org.glavo.oruto.spi.nativeview.NativeViewHostCapability.class && this instanceof WindowSurface)
            return capabilityType.cast(this);
        if (capabilityType == PresentationSurfaceResetCapability.class && this instanceof Win32WindowSurface)
            return capabilityType.cast(this);
        if (capabilityType == NativeHandleCapability.class) return capabilityType.cast(this);
        if (capabilityType == SoftwarePresentCapability.class) return capabilityType.cast(presenter);
        if (capabilityType == PlaneCompositionCapability.class && this instanceof WindowSurface) {
            return capabilityType.cast(planeComposition);
        }
        return null;
    }

    /// Releases owned popups or removes this popup from its owner.
    abstract void detachOwned();

    /// Retires dependents, presentation and the HWND before reporting closure.
    @Override
    public final void close() {
        loop.checkOwner();
        if (closing || state == SurfaceLifecycleState.CLOSED) return;
        closing = true;
        input.unlock();
        input.cancel(listener);
        if (timerPending) cancelTimer();
        if (liveResizeState.exitLiveResize()) {
            KillTimer.exactInt(hwnd, LIVE_RESIZE_TIMER);
        }
        detachOwned();
        try {
            if (uia != null) uia.close();
        } catch (Throwable failure) {
            loop.report(failure);
        }
        desktop.detach();
        planeComposition.close();
        presenter.close();
        loop.detach(this);
        state = SurfaceLifecycleState.CLOSED;
        DestroyWindow.check(hwnd);
        @Nullable SurfaceEventListener previous = listener;
        listener = null;
        if (previous != null) {
            try {
                previous.onLifecycleChanged(state);
            } catch (Throwable failure) {
                // A retiring listener cannot prevent teardown of sibling windows or the callback arena.
                loop.report(failure);
            }
        }
    }

    /// Destination for both swapchains and software blits.
    MemorySegment presentationHandle() { return hwnd; }
}
