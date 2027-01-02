package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.host.WakeLockCapability;
import org.glavo.oruto.spi.host.WakeLockTracker;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.platform.wasm.internal.WasmActivationBinding;
import org.glavo.oruto.platform.wasm.internal.WasmAppearanceBinding;
import org.glavo.oruto.platform.wasm.internal.WasmDisplayBinding;
import org.glavo.oruto.platform.wasm.internal.WasmFileTransferBinding;
import org.glavo.oruto.platform.wasm.internal.WasmInputPaneBinding;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding;
import org.glavo.oruto.platform.wasm.internal.WasmNavigationHistory;
import org.glavo.oruto.platform.wasm.internal.WasmPWABinding;
import org.glavo.oruto.platform.wasm.internal.WasmPlatformBehaviorBinding;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.glavo.oruto.spi.host.PlatformBehaviorCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.output.RawFrameSink;
import org.glavo.oruto.spi.surface.InputPaneCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/// A single browser canvas on the creating thread. The browser owns the event loop.
/// All operations, including posting and dispatching tasks, run on this thread.
@NotNullByDefault
public final class WasmPlatformHost implements PlatformHost, HostEventLoop {
    /// Browser adapter for asynchronous one-shot timers on the UI thread.
    @FunctionalInterface
    @NotNullByDefault
    public interface TimerScheduler {
        /// Returns a cancellation action for the requested timeout.
        Runnable scheduleTimeout(long delayMillis, Runnable callback);
    }

    /// Browser timeout provider, absent for frame-only hosts.
    private final @Nullable TimerScheduler timerScheduler;
    /// Active browser timeouts indexed by stable callback identity.
    private final IdentityHashMap<Timeout, Runnable> timers = new IdentityHashMap<>();
    /// Browser URL history adapter.
    private final WasmNavigationHistory history = new WasmNavigationHistory();

    /// One cancellable alarm, including waits beyond the browser's signed millisecond limit.
    @NotNullByDefault
    private final class Timeout implements Runnable {
        /// Requested absolute browser time.
        private final long due;
        /// Cleared on cancellation or delivery.
        private @Nullable Runnable task;

        /// Retains the action until it fires or is cancelled.
        Timeout(long due, Runnable task) {
            this.due = due;
            this.task = Objects.requireNonNull(task);
        }

        /// Defers already-due actions and rounds positive waits up.
        void arm() {
            long now = nanoTime();
            if (due <= now) {
                post(this);
            } else if (timerScheduler != null) {
                long remaining = due - now;
                long delay = remaining < 0 ? Integer.MAX_VALUE
                        : Math.min(Integer.MAX_VALUE, Math.ceilDiv(remaining, 1_000_000L));
                timers.put(this, timerScheduler.scheduleTimeout(delay, this));
            }
        }

        /// Rechecks the unscaled browser clock before delivering a timer.
        @Override public void run() {
            checkThread();
            timers.remove(this);
            if (closed || task == null) return;
            if (nanoTime() < due) {
                arm();
                return;
            }
            var action = task;
            task = null;
            action.run();
        }

        /// Makes even an already queued callback inert.
        void cancel() {
            checkThread();
            task = null;
            @Nullable var cancel = timers.remove(this);
            if (cancel != null) cancel.run();
        }
    }

    /// Synchronous receiver of packed premultiplied RGBA subrectangles.
    @NotNullByDefault
    @FunctionalInterface
    public interface RegionSink {
        /// Pixel storage starts at the region origin and is borrowed only during this call.
        void onRegion(long frameId, int fullWidth, int fullHeight, IntRect bounds, int stride, MemorySegment pixels);
    }

    /// Optional receiver for canvases that preserve pixels outside each upload.
    private final @Nullable RegionSink regionSink;
    /// The browser's UI thread.
    private final Thread owner = Thread.currentThread();
    /// Monotonic source shared with input events and rendering.
    private final LongSupplier clock;
    /// Browser frame scheduler.
    private final Consumer<Runnable> requestAnimationFrame;
    /// Receives submitted RGBA pixels synchronously.
    private final RawFrameSink sink;
    /// FIFO work for the next browser tick.
    private final ArrayDeque<Runnable> work = new ArrayDeque<>();
    /// Stable callback shared by all frame requests.
    private final Runnable tick = this::onFrame;
    /// DOM clipboard service, absent for raw frame hosts.
    private @Nullable WasmClipboard clipboard;
    /// Optional Progressive Web App lifecycle capability owned by the browser canvas.
    private @Nullable WasmPWACapability pwa;
    /// Optional system appearance capability bound by the browser canvas.
    private @Nullable SystemAppearanceCapability appearance;
    /// Optional platform behavior capability bound by the browser canvas.
    private @Nullable PlatformBehaviorCapability platformBehavior;
    /// Optional display topology capability bound by the browser canvas.
    private @Nullable DisplayTopologyCapability displays;
    /// Optional external URI launch capability bound by the browser canvas.
    private @Nullable DesktopLaunchCapability desktopLaunch;
    /// Optional path-independent file transfer capability bound by the browser canvas.
    private @Nullable FileTransferCapability fileTransfer;
    /// Optional handle-based browser storage capability.
    private @Nullable StorageCapability storage;
    /// Optional software-keyboard / visualViewport input-pane capability bound by the browser canvas.
    private @Nullable InputPaneCapability inputPane;
    /// Optional activation capability forwarding location URIs and visibility transitions.
    private @Nullable AppActivationCapability activation;
    /// The current occupant of the canvas.
    private @Nullable WasmWindowSurface window;
    /// Last assigned window identity.
    private long sequence;
    /// One browser callback is pending or running.
    private boolean scheduled;
    /// The host no longer accepts work.
    private boolean closed;

    /// Uses a monotonic nanosecond clock and an asynchronous, one-shot scheduler.
    /// The scheduler must invoke each submitted callback exactly once on the owning thread.
    public WasmPlatformHost(LongSupplier clockNanos, Consumer<Runnable> requestAnimationFrame, RawFrameSink sink) {
        this(clockNanos, requestAnimationFrame, sink, null);
    }

    /// Enables region streaming when an independent region receiver is available.
    public WasmPlatformHost(LongSupplier clockNanos, Consumer<Runnable> requestAnimationFrame, RawFrameSink sink,
                            @Nullable RegionSink regionSink) {
        this(clockNanos, requestAnimationFrame, sink, regionSink, null);
    }

    /// Enables independent browser timers in addition to animation frames.
    public WasmPlatformHost(LongSupplier clockNanos, Consumer<Runnable> requestAnimationFrame, RawFrameSink sink,
                            @Nullable RegionSink regionSink, @Nullable TimerScheduler timerScheduler) {
        this.timerScheduler = timerScheduler;
        this.regionSink = regionSink;
        this.clock = Objects.requireNonNull(clockNanos);
        this.requestAnimationFrame = Objects.requireNonNull(requestAnimationFrame);
        this.sink = Objects.requireNonNull(sink);
    }

    /// Installs the clipboard owned by the browser canvas.
    void bindClipboard(WasmClipboard clipboard) {
        this.clipboard = clipboard;
    }

    /// Binds or clears the Progressive Web App capability exposed by this host.
    public void bindPWA(@Nullable WasmPWACapability pwa) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.pwa = pwa;
    }

    /// Binds or clears the system appearance capability exposed by this host.
    public void bindAppearance(@Nullable SystemAppearanceCapability appearance) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.appearance = appearance;
    }

    /// Binds or clears the platform behavior capability exposed by this host.
    public void bindPlatformBehavior(@Nullable PlatformBehaviorCapability platformBehavior) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.platformBehavior = platformBehavior;
    }

    /// Binds or clears the display topology capability exposed by this host.
    public void bindDisplays(@Nullable DisplayTopologyCapability displays) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.displays = displays;
    }

    /// Binds or clears the desktop launch capability exposed by this host.
    public void bindDesktopLaunch(@Nullable DesktopLaunchCapability desktopLaunch) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.desktopLaunch = desktopLaunch;
    }

    /// Binds or clears the file transfer capability exposed by this host.
    public void bindFileTransfer(@Nullable FileTransferCapability fileTransfer) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.fileTransfer = fileTransfer;
    }

    /// Binds or clears the handle-based storage capability exposed by this host.
    public void bindStorage(@Nullable StorageCapability storage) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.storage = storage;
    }

    /// Binds or clears the input-pane capability reporting mobile browser virtual keyboard geometry.
    public void bindInputPane(@Nullable InputPaneCapability inputPane) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.inputPane = inputPane;
    }

    /// Binds or clears the activation capability forwarding location URI and visibility events.
    public void bindActivation(@Nullable AppActivationCapability activation) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        this.activation = activation;
    }

    /// Raw frame hosts do not expose browser permissions unless explicitly bound.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == WakeLockCapability.class) return type.cast(wake);
        if (type == ClipboardCapability.class) return type.cast(clipboard);
        if (type == WasmPWACapability.class) return type.cast(pwa);
        if (type == SystemAppearanceCapability.class) return type.cast(appearance);
        if (type == PlatformBehaviorCapability.class) return type.cast(platformBehavior);
        if (type == DisplayTopologyCapability.class) return type.cast(displays);
        if (type == DesktopLaunchCapability.class) return type.cast(desktopLaunch);
        if (type == FileTransferCapability.class) return type.cast(fileTransfer);
        if (type == StorageCapability.class) return type.cast(storage);
        if (type == InputPaneCapability.class) return type.cast(inputPane);
        if (type == AppActivationCapability.class) return type.cast(activation);
        if (type == NavigationHistoryCapability.class) return type.cast(history);
        return null;
    }

    /// Backend identifier.
    @Override public String name() { return "wasm"; }

    /// The host is its own event loop.
    @Override public WasmPlatformHost eventLoop() { return this; }

    /// Current time on the browser clock.
    @Override public long nanoTime() { return clock.getAsLong(); }

    /// Whether the current thread can touch this canvas.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Rejects access from other threads.
    void checkThread() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the browser thread");
    }

    /// Opens the canvas at unit scale. Close the current window before opening another.
    @Override public WasmWindowSurface createWindow(WindowDescriptor descriptor) {
        checkThread();
        if (closed) throw new IllegalStateException("Browser host closed");
        if (window != null) throw new IllegalStateException("Canvas already in use");
        return window = new WasmWindowSurface(this, ++sequence, descriptor.initialLogicalSize(), sink, regionSink);
    }

    /// Releases the canvas for another window.
    void releaseWindow() { window = null; }

    /// Schedules one browser alarm without requesting frames during the wait.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        checkThread();
        if (closed) return () -> {};
        var timer = new Timeout(deadlineNanos, task);
        timer.arm();
        return timer::cancel;
    }

    /// Queues a task for the next browser frame. Work posted after exit is ignored.
    @Override public void post(Runnable task) {
        checkThread();
        if (closed) return;
        work.addLast(task);
        wakeUp();
    }

    /// Schedules at most one frame while work or paint is pending.
    @Override public void wakeUp() {
        checkThread();
        if (closed || scheduled || (work.isEmpty() && (window == null || !window.needsPaint()))) return;
        scheduled = true;
        try {
            requestAnimationFrame.accept(tick);
        } catch (RuntimeException | Error ex) {
            scheduled = false;
            throw ex;
        }
    }

    /// Runs only tasks present at frame entry, then handles one paint.
    private void onFrame() {
        checkThread();
        try {
            for (int left = work.size(); left > 0 && !closed; left--) work.removeFirst().run();
            if (window != null && window.needsPaint()) window.paint();
        } finally {
            scheduled = false;
            wakeUp();
        }
    }

    /// Blocking the browser would prevent it from delivering frame callbacks.
    @Override public void runLoop() {
        throw new UnsupportedOperationException("Return control to the browser event loop");
    }

    /// Exits immediately, dropping outstanding work and closing the canvas.
    @Override public void requestExit() { close(); }

    /// Cancels queued callbacks and retires the window. A pending browser tick becomes inert.
    @Override public void close() {
        checkThread();
        if (closed) return;
        if (wake != null) wake.releaseAll();
        closed = true;
        work.clear();
        for (var timer : timers.keySet().toArray(Timeout[]::new)) timer.cancel();
        try {
            if (window != null) window.close();
        } finally {
            @Nullable var boundClipboard = clipboard;
            @Nullable var boundPWA = pwa instanceof WasmPWABinding binding ? binding : null;
            @Nullable var boundAppearance = appearance instanceof WasmAppearanceBinding binding ? binding : null;
            @Nullable var boundBehavior = platformBehavior instanceof WasmPlatformBehaviorBinding binding ? binding : null;
            @Nullable var boundDisplays = displays instanceof WasmDisplayBinding binding ? binding : null;
            @Nullable var boundFileTransfer = fileTransfer instanceof WasmFileTransferBinding binding ? binding : null;
            @Nullable var boundStorage = storage instanceof WasmStorageBinding binding ? binding : null;
            @Nullable var boundInputPane = inputPane instanceof WasmInputPaneBinding binding ? binding : null;
            @Nullable var boundActivation = activation instanceof WasmActivationBinding binding ? binding : null;
            clipboard = null;
            pwa = null;
            appearance = null;
            platformBehavior = null;
            displays = null;
            desktopLaunch = null;
            fileTransfer = null;
            storage = null;
            inputPane = null;
            activation = null;
            Closeables.closeAll(boundClipboard, boundPWA, boundAppearance, boundBehavior, boundDisplays,
                    boundFileTransfer, boundStorage, boundInputPane, boundActivation);
        }
    }

    /// Present only when a DOM binding supplies screen inhibition.
    private @Nullable WakeLockTracker wake;

    /// Associates screen leases with the current canvas.
    void bindWake(java.util.function.Consumer<Boolean> apply) {
        wake = new WakeLockTracker(this, (_, system) -> apply.accept(system));
    }

    /// A replacement drawing canvas inherits active leases.
    boolean keepAwake() { return wake != null && wake.isSystemSleepInhibited(); }
}
