package org.glavo.oruto.tui;

import org.glavo.oruto.spi.host.PlatformAlarms;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.spi.TerminalTransport;
import org.glavo.oruto.tui.spi.TerminalTransportProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java terminal {@link PlatformHost} driving a zero-spin VT event loop with guaranteed terminal restoration.
@NotNullByDefault
public final class TUIPlatformHost implements PlatformHost {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Enters alternate screen, hides cursor, enables SGR 1006 mouse, bracketed paste, and focus reporting.
    public static final String SETUP_SEQUENCE =
            "\u001b[?1049h\u001b[?25l\u001b[?1000;1002;1006h\u001b[?2004h\u001b[?1004h";
    /// Disables focus/paste/mouse reporting, shows cursor, resets SGR, and leaves alternate screen.
    public static final String TEARDOWN_SEQUENCE =
            "\u001b[?1004l\u001b[?2004l\u001b[?1006l\u001b[?1002l\u001b[?1000l\u001b[?25h\u001b[0m\u001b[?1049l";

    /// Default timeout in milliseconds used solely to disambiguate a lone ESC byte.
    private static final int ESCAPE_DISAMBIGUATION_MS = 40;
    /// Reusable surface ID counter.
    private static final AtomicLong NEXT_SURFACE_ID = new AtomicLong(1L);

    /// Active terminal transport.
    private final TerminalTransport transport;
    /// Platform event loop implementation.
    private final EventLoop eventLoop = new EventLoop();
    /// Pending platform-thread tasks.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Pending resize notification delivered on the platform thread.
    private final AtomicReference<@Nullable TerminalSize> pendingResize = new AtomicReference<>();
    /// Coalesced paint wakeup flag.
    private final AtomicBoolean paintRequested = new AtomicBoolean();
    /// Guards exit state.
    private final AtomicBoolean exitRequested = new AtomicBoolean();
    /// Ensures terminal setup runs once.
    private final AtomicBoolean terminalEntered = new AtomicBoolean();
    /// Ensures terminal restore runs at most once even under shutdown hooks or exceptions.
    private final AtomicBoolean terminalRestored = new AtomicBoolean();
    /// Guards double close.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Streaming VT input decoder dispatching events to the primary surface.
    private final VtInputParser parser;
    /// Time at which an unfinished escape sequence becomes a standalone Escape key.
    private long escapeDeadline;
    /// Read buffer reused across event-loop iterations.
    private final byte[] readBuffer = new byte[1024];
    /// Emergency restore hook registered while raw/alternate-screen mode is active.
    private final Thread restoreHook;
    /// Thread owning the platform event loop.
    private volatile Thread loopThread;
    /// Active top-level window surface, if created.
    private volatile @Nullable TUISurface primarySurface;
    /// Tracks whether {@link #restoreHook} is currently registered with the JVM runtime.
    private volatile boolean hookRegistered;

    /// Creates a host backed by an explicit {@link TerminalTransport}.
    public TUIPlatformHost(TerminalTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.loopThread = Thread.currentThread();
        this.parser = new VtInputParser(new InputDispatch());
        this.restoreHook = Thread.ofPlatform().unstarted(this::restoreTerminalBestEffort);
        this.transport.onResize(next -> {
            pendingResize.set(next);
            this.transport.wakeup();
        });
    }

    /// Discovers the highest-priority supported {@link TerminalTransportProvider} or falls back to stdio streams.
    public static TUIPlatformHost openDefault(TerminalSize fallbackSize) {
        return openDefault(fallbackSize, null);
    }

    /// Opens a named transport strictly, or uses automatic selection for null and "auto".
    public static TUIPlatformHost openDefault(TerminalSize fallbackSize, @Nullable String preferredTransportId) {
        boolean auto = preferredTransportId == null || preferredTransportId.equals("auto");
        @Nullable var provider = ServiceLoader.load(TerminalTransportProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(candidate -> auto || !candidate.id().isEmpty() && candidate.id().equals(preferredTransportId))
                .filter(TerminalTransportProvider::isSupported)
                .max(Comparator.comparingInt(TerminalTransportProvider::priority))
                .orElse(null);
        if (provider != null) {
            try {
                return new TUIPlatformHost(provider.open());
            } catch (IOException failure) {
                if (!auto) throw new IllegalStateException("Failed to open terminal transport: " + preferredTransportId, failure);
            }
        }
        if (!auto) throw new IllegalStateException("Unavailable terminal transport: " + preferredTransportId);
        return new TUIPlatformHost(StreamTerminalTransport.stdio(fallbackSize));
    }

    /// Underlying terminal transport.
    public TerminalTransport transport() {
        return transport;
    }

    @Override
    public String name() {
        return "tui";
    }

    @Override
    public HostEventLoop eventLoop() {
        return eventLoop;
    }

    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        enterTerminalMode();
        var surface = new TUISurface(NEXT_SURFACE_ID.getAndIncrement(), TUIMetrics.toSurfaceMetrics(transport.size()));
        primarySurface = surface;
        surface.setTitle(descriptor.title());
        return surface;
    }

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    /// Dispatches bounded batches without delaying input or shutdown.
    private void drainAlarms() {
        for (int i = 0; i < 256 && !closed.get() && !exitRequested.get(); i++) {
            @Nullable var task = alarms.pollDue(nanoTime());
            if (task == null) return;
            task.run();
        }
    }

    /// Executes a single non-spinning event-loop iteration, ideal for deterministic tests.
    public void pumpOnce(int timeoutMillis) {
        drainTasks();
        drainAlarms();
        processPendingResize();
        processPendingPaint();
        if (exitRequested.get() || closed.get()) return;
        long start = nanoTime();
        int waitMs = alarms.limitTimeout(timeoutMillis, start);
        if (parser.hasPendingEscape()) {
            int escapeWait = (int) Math.max(0, Math.ceilDiv(escapeDeadline - start, 1_000_000L));
            waitMs = waitMs < 0 ? escapeWait : Math.min(waitMs, escapeWait);
        }
        try {
            int n = transport.read(readBuffer, 0, readBuffer.length, waitMs);
            long now = nanoTime();
            if (n > 0) {
                parser.feed(readBuffer, 0, n, now);
                if (parser.hasPendingEscape()) escapeDeadline = now + ESCAPE_DISAMBIGUATION_MS * 1_000_000L;
            } else if (n == 0 && parser.hasPendingEscape() && now - escapeDeadline >= 0) {
                parser.flushPendingEscape(now);
            } else if (n < 0) {
                exitRequested.set(true);
            }
        } catch (IOException ex) {
            exitRequested.set(true);
            throw new UncheckedIOException("Terminal read failed", ex);
        }
        drainTasks();
        drainAlarms();
        processPendingResize();
        processPendingPaint();
    }

    @Override
    public <T> @Nullable T queryCapability(Class<T> capability) {
        return null;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        exitRequested.set(true);
        if (eventLoop.isPlatformThread()) alarms.clear();
        @Nullable TUISurface surface = primarySurface;
        if (surface != null) {
            surface.close();
            primarySurface = null;
        }
        restoreTerminalBestEffort();
        try {
            transport.close();
        } catch (IOException ignored) {
            // Transport already torn down.
        }
    }

    /// Enters raw mode, emits alternate-screen/mouse/paste setup escapes, and registers emergency cleanup.
    private void enterTerminalMode() {
        if (!terminalEntered.compareAndSet(false, true)) return;
        try {
            Runtime.getRuntime().addShutdownHook(restoreHook);
            hookRegistered = true;
        } catch (IllegalStateException ignored) {
            // JVM shutdown already in progress.
        }
        try {
            transport.enterRawMode();
            byte[] setup = SETUP_SEQUENCE.getBytes(StandardCharsets.US_ASCII);
            transport.write(setup, 0, setup.length);
        } catch (IOException ex) {
            restoreTerminalBestEffort();
            throw new UncheckedIOException("Failed to initialize terminal mode", ex);
        }
    }

    /// Restores terminal state, cursor, mouse tracking, alternate screen, and console/termios mode once.
    private void restoreTerminalBestEffort() {
        if (!terminalEntered.get() || !terminalRestored.compareAndSet(false, true)) return;
        try {
            byte[] teardown = TEARDOWN_SEQUENCE.getBytes(StandardCharsets.US_ASCII);
            transport.write(teardown, 0, teardown.length);
        } catch (IOException ignored) {
            // Best-effort restore during teardown.
        }
        try {
            transport.exitRawMode();
        } catch (IOException ignored) {
            // Best-effort restore during teardown.
        }
        if (hookRegistered) {
            hookRegistered = false;
            try {
                Runtime.getRuntime().removeShutdownHook(restoreHook);
            } catch (IllegalStateException | IllegalArgumentException ignored) {
                // Already running inside shutdown hook.
            }
        }
    }

    /// Executes all posted UI tasks on the platform thread.
    private void drainTasks() {
        @Nullable Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
        }
    }

    /// Applies any coalesced terminal resize notification on the platform thread.
    private void processPendingResize() {
        @Nullable TerminalSize next = pendingResize.getAndSet(null);
        if (next == null) return;
        @Nullable TUISurface surface = primarySurface;
        if (surface != null) {
            surface.updateMetrics(TUIMetrics.toSurfaceMetrics(next));
        }
    }

    /// Fires {@link SurfaceEventListener#onPaintRequested()} when a wakeup was queued.
    private void processPendingPaint() {
        if (!paintRequested.compareAndSet(true, false)) return;
        @Nullable TUISurface surface = primarySurface;
        if (surface != null) {
            surface.firePaint();
        }
    }

    /// Writes an OSC 0 title update sequence stripped of control characters.
    private void writeTitle(String title) {
        var sanitized = new StringBuilder(title.length());
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (c >= 0x20 && c != 0x7F) {
                sanitized.append(c);
            }
        }
        byte[] bytes = ("\u001b]0;" + sanitized + "\u0007").getBytes(StandardCharsets.UTF_8);
        try {
            transport.write(bytes, 0, bytes.length);
        } catch (IOException ignored) {
            // Title update is non-fatal.
        }
    }

    /// Event loop blocking cleanly on {@link TerminalTransport#read} with zero idle wakeups.
    @NotNullByDefault
    private final class EventLoop implements HostEventLoop {
        @Override
        public boolean isPlatformThread() {
            return Thread.currentThread() == loopThread;
        }

        @Override
        public void post(Runnable task) {
            tasks.add(Objects.requireNonNull(task, "task"));
            transport.wakeup();
        }

        @Override
        public void wakeUp() {
            transport.wakeup();
        }

        /// Interrupts the transport only when the next wakeup moves earlier.
        @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
            if (!isPlatformThread()) throw new IllegalStateException("Expected terminal event thread");
            if (closed.get() || exitRequested.get()) return () -> {};
            boolean earlier = deadlineNanos < alarms.first();
            var cancel = alarms.add(deadlineNanos, task);
            if (earlier) transport.wakeup();
            return cancel;
        }

        @Override
        public void runLoop() {
            loopThread = Thread.currentThread();
            try {
                while (!exitRequested.get() && !closed.get()) {
                    pumpOnce(-1);
                }
            } finally {
                alarms.clear();
                restoreTerminalBestEffort();
            }
        }

        @Override
        public void requestExit() {
            exitRequested.set(true);
            transport.wakeup();
        }
    }

    /// Routes parsed VT input events to the active primary surface listener.
    @NotNullByDefault
    private final class InputDispatch implements VtInputParser.Listener {
        @Override
        public void onKey(HostKeyEvent event) {
            @Nullable TUISurface surface = primarySurface;
            @Nullable SurfaceEventListener listener = surface == null ? null : surface.listener;
            // Ctrl+C triggers graceful close unless consumed by application close handler.
            if (event.virtualKeyCode() == 'C' && (event.modifiersMask() & VtInputParser.MOD_CTRL) != 0) {
                if (listener != null) {
                    listener.onCloseRequested();
                } else {
                    eventLoop.requestExit();
                }
                return;
            }
            if (listener != null) {
                listener.onKeyEvent(event);
            }
        }

        @Override
        public void onPointer(HostPointerEvent event) {
            @Nullable TUISurface surface = primarySurface;
            @Nullable SurfaceEventListener listener = surface == null ? null : surface.listener;
            if (listener != null) {
                listener.onPointerEvent(event);
            }
        }

        @Override
        public void onPaste(String text, long timestampNanos) {
            @Nullable TUISurface surface = primarySurface;
            @Nullable SurfaceEventListener listener = surface == null ? null : surface.listener;
            if (listener != null && !text.isEmpty()) {
                listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, text, 0, timestampNanos,
                        0, null, null, false));
            }
        }

        @Override
        public void onFocusChanged(boolean focused) {
            @Nullable TUISurface surface = primarySurface;
            @Nullable SurfaceEventListener listener = surface == null ? null : surface.listener;
            if (listener != null) {
                listener.onFocusChanged(focused);
            }
        }
    }

    /// Top-level terminal surface mapped to a single {@link TerminalTransport}.
    @NotNullByDefault
    private final class TUISurface implements WindowSurface {
        /// Stable logical identity.
        private final long id;
        /// Active surface metrics matching the terminal grid.
        private volatile SurfaceMetrics metrics;
        /// Current lifecycle state.
        private volatile SurfaceLifecycleState lifecycle = SurfaceLifecycleState.ACTIVE;
        /// Attached session event listener.
        volatile @Nullable SurfaceEventListener listener;

        /// Creates a top-level terminal surface.
        TUISurface(long id, SurfaceMetrics metrics) {
            this.id = id;
            this.metrics = metrics;
        }

        /// Updates metrics and notifies the listener.
        void updateMetrics(SurfaceMetrics next) {
            this.metrics = next;
            @Nullable var l = listener;
            if (l != null) {
                l.onMetricsChanged(next);
                l.onPaintRequested();
            }
        }

        /// Delivers a coalesced paint request.
        void firePaint() {
            @Nullable var l = listener;
            if (l != null && lifecycle == SurfaceLifecycleState.ACTIVE) {
                l.onPaintRequested();
            }
        }

        @Override
        public void setEventListener(@Nullable SurfaceEventListener listener) {
            this.listener = listener;
        }

        @Override
        public long surfaceId() {
            return id;
        }

        @Override
        public long surfaceGeneration() {
            return 1L;
        }

        @Override
        public SurfaceLifecycleState lifecycleState() {
            return lifecycle;
        }

        @Override
        public SurfaceMetrics metrics() {
            return metrics;
        }

        @Override
        public void setFramePacing(FramePacingConfig config) {
            Objects.requireNonNull(config, "config");
        }

        @Override
        public void requestWakeup() {
            if (lifecycle == SurfaceLifecycleState.CLOSED) return;
            paintRequested.set(true);
            transport.wakeup();
        }

        @Override
        public void setTitle(String title) {
            writeTitle(Objects.requireNonNull(title, "title"));
        }

        @Override
        public void setVisible(boolean visible) {
            if (lifecycle == SurfaceLifecycleState.CLOSED) return;
            SurfaceLifecycleState next = visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
            if (next != lifecycle) {
                lifecycle = next;
                @Nullable var l = listener;
                if (l != null) l.onLifecycleChanged(next);
            }
        }

        @Override
        public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            return new TUIPopupSurface(NEXT_SURFACE_ID.getAndIncrement(), anchor, logicalSize);
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> capability) {
            return null;
        }

        @Override
        public void close() {
            if (lifecycle == SurfaceLifecycleState.CLOSED) return;
            lifecycle = SurfaceLifecycleState.CLOSED;
            @Nullable var l = listener;
            listener = null;
            if (l != null) {
                l.onLifecycleChanged(SurfaceLifecycleState.CLOSED);
            }
        }
    }

    /// Lightweight popup surface stub honoring ownership contracts inside terminal hosts.
    @NotNullByDefault
    private static final class TUIPopupSurface implements PopupSurface {
        /// Stable popup identifier.
        private final long id;
        /// Current anchor placement.
        private volatile PopupAnchor anchor;
        /// Current logical metrics.
        private volatile SurfaceMetrics metrics;
        /// Current lifecycle state.
        private volatile SurfaceLifecycleState lifecycle = SurfaceLifecycleState.ACTIVE;
        /// Optional event listener.
        private volatile @Nullable SurfaceEventListener listener;

        /// Creates a popup surface positioned relative to the primary terminal window.
        TUIPopupSurface(long id, PopupAnchor anchor, Size logicalSize) {
            this.id = id;
            this.anchor = Objects.requireNonNull(anchor, "anchor");
            int cols = Math.max(1, Math.round(logicalSize.width() / TUIMetrics.CELL_WIDTH_PX));
            int rows = Math.max(1, Math.round(logicalSize.height() / TUIMetrics.CELL_HEIGHT_PX));
            this.metrics = TUIMetrics.toSurfaceMetrics(new TerminalSize(cols, rows));
        }

        @Override
        public PopupAnchor anchor() {
            return anchor;
        }

        @Override
        public void reposition(PopupAnchor anchor, Size logicalSize) {
            this.anchor = Objects.requireNonNull(anchor, "anchor");
            int cols = Math.max(1, Math.round(logicalSize.width() / TUIMetrics.CELL_WIDTH_PX));
            int rows = Math.max(1, Math.round(logicalSize.height() / TUIMetrics.CELL_HEIGHT_PX));
            this.metrics = TUIMetrics.toSurfaceMetrics(new TerminalSize(cols, rows));
            @Nullable var l = listener;
            if (l != null) l.onMetricsChanged(this.metrics);
        }

        @Override
        public void setEventListener(@Nullable SurfaceEventListener listener) {
            this.listener = listener;
        }

        @Override
        public long surfaceId() {
            return id;
        }

        @Override
        public long surfaceGeneration() {
            return 1L;
        }

        @Override
        public SurfaceLifecycleState lifecycleState() {
            return lifecycle;
        }

        @Override
        public SurfaceMetrics metrics() {
            return metrics;
        }

        @Override
        public void setFramePacing(FramePacingConfig config) {}

        @Override
        public void requestWakeup() {
            @Nullable var l = listener;
            if (l != null && lifecycle == SurfaceLifecycleState.ACTIVE) l.onPaintRequested();
        }

        @Override
        public <T> @Nullable T queryCapability(Class<T> capability) {
            return null;
        }

        @Override
        public void close() {
            lifecycle = SurfaceLifecycleState.CLOSED;
            listener = null;
        }
    }
}
