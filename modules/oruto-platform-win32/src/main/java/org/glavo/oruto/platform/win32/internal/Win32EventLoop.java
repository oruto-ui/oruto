package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.host.PlatformAlarms;
import org.glavo.oruto.win32.abi.WindowsABI;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.InteractionHintsCapability;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.nativeview.NativeViewSlotConfig;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.lang.foreign.Arena;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.Win32ABI.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Thread-affine message pump. Each instance owns a distinct window class.
@NotNullByDefault
public final class Win32EventLoop implements HostEventLoop, AutoCloseable {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Mailbox timer distinct from the controller polling ID.
    private static final long DEADLINE_TIMER = 0x584A;
    /// Timestamp represented by the live user32 timer.
    private long armedDeadlineNanos = Long.MAX_VALUE;
    /// Whether an immediate drain already owns a mailbox wakeup.
    private boolean drainPosted;
    /// Avoids rearming during callback dispatch.
    private boolean drainingAlarms;
    /// Lazily allocated XInput state.
    private @Nullable Win32Controllers controllers;
    /// Indicates whether the mailbox is subscribed to gamepad HID collections.
    public boolean gamepadHIDRegistered() { return controllers != null && controllers.hid.registered(); }

    /// Controller service sharing the mailbox.
    public org.glavo.oruto.spi.controller.ControllerCapability controllers() {
        requireOpen();
        if (controllers == null) controllers = new Win32Controllers(this, mailbox, arena);
        return controllers;
    }

    /// Optional desktop integrations.
    private @Nullable Win32Tray tray;
    /// Global reservations.
    private @Nullable Win32GlobalShortcuts shortcuts;

    /// Host-scoped notification icons.
    public org.glavo.oruto.spi.tray.TrayCapability tray() {
        requireOpen();
        if (tray == null) tray = new Win32Tray(mailbox);
        return tray;
    }

    /// Host-scoped global keys.
    public org.glavo.oruto.spi.shortcut.GlobalShortcutCapability shortcuts() {
        requireOpen();
        if (shortcuts == null) shortcuts = new Win32GlobalShortcuts(mailbox);
        return shortcuts;
    }

    /// Monitor coordinates for this thread.
    final Win32Displays displays = new Win32Displays();

    /// Current desktop topology.
    public org.glavo.oruto.spi.host.DisplayTopologyCapability displays() {
        requireOpen();
        monitorPower(true);
        displayRequested = true;
        return displays;
    }

    /// Asynchronous screen capture.
    public org.glavo.oruto.spi.capture.ScreenCaptureCapability capture() {
        displays();
        return new Win32ScreenCapture(displays);
    }

    /// Disambiguates classes registered in the same process.
    private static final AtomicLong CLASS_IDS = new AtomicLong();
    /// Whether the current thread is on the input desktop (UOI_IO).
    public static boolean interactiveDesktop() {
        try (var arena = Arena.ofConfined()) {
            var active = arena.allocate(JAVA_INT);
            var desktop = GetThreadDesktop.handle(GetCurrentThreadId.number());
            GetUserObjectInformationW.check(desktop,6,active,4,NULL);
            return active.get(JAVA_INT,0) != 0;
        }
    }

    /// Hidden top-level receiver for broadcast display changes.
    private MemorySegment monitorWindow = NULL;
    /// Private mailbox message in the WM_APP range.
    private static final int WAKEUP = 0x8001;
    /// Last system message below WM_USER, excluding application mailboxes.
    private static final int SYSTEM_LAST = 0x03ff;
    /// Limits native input bursts between tasks without imposing an idle timer.
    private static final int SYSTEM_BURST = 16;
    /// The only thread allowed to enter native window lifecycle operations.
    private final Thread owner = Thread.currentThread();
    /// Class metadata and callback lifetime.
    private final Arena arena = Arena.ofConfined();
    /// Native application instance.
    private final MemorySegment instance;
    /// Registered UTF-16 class name.
    private final MemorySegment className;
    /// Windows system color index for the default window background.
    private static final int COLOR_WINDOW = 5;
    /// Window class descriptor retained for registering the opaque slot variant.
    private final MemorySegment windowClass;
    /// Separate class for opaque slots, registered only on first use.
    private @Nullable MemorySegment opaqueSlotClass;
    /// Stable handle for cross-thread notifications.
    private final MemorySegment mailbox;
    /// Installed only on the first clipboard request.
    private @Nullable Win32Clipboard clipboard;
    /// Preferences are queried only when requested by the host application.
    private @Nullable Win32Appearance appearance;
    /// Interaction preferences are queried only when requested by the host application.
    private @Nullable Win32InteractionHints interactionHints;
    /// Input-transparent presentation children, independent of application window lifetime.
    final HashMap<Long, Win32Surface> renderChildren = new HashMap<>();
    /// Live user and owned windows.
    private final HashMap<Long, Win32Surface> windows = new HashMap<>();
    /// UI-thread animation continuations, one at most per surface.
    private final ArrayDeque<Win32Surface> frames = new ArrayDeque<>();
    /// A request from this frame must yield to the native queue before presenting again.
    private @Nullable Win32Surface rendering;
    /// Pending tasks from any thread.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Maximum queued WAKEUP messages to avoid Win32's 10,000-message queue limit while preserving FIFO ordering.
    private static final int MAX_QUEUED_WAKEUPS = 256;
    /// Counts posted WAKEUP messages not yet dispatched by the mailbox window.
    private final AtomicInteger queuedWakeups = new AtomicInteger();
    /// Callback failure observer.
    private Consumer<Throwable> uncaught = Throwable::printStackTrace;
    /// Guards against recursive pump entry.
    private boolean running;
    /// Nesting level of synchronous native entries.
    private int callbackDepth;
    /// Host closure requested inside an active upcall.
    private boolean closeRequested;
    /// Cross-thread loop termination request.
    private volatile boolean exitRequested;
    /// Rejects new work once shutdown begins.
    private volatile boolean closed;

    /// Registers the callback before constructing the private HWND_MESSAGE window.
    public Win32EventLoop() {
        WindowsABI.requireSupported();
        try {
            // A process that already selected its DPI context can refuse this request.
            Win32DPI.initialize();
            instance = GetModuleHandleW.handle(NULL);
            className = arena.allocateFrom("Oruto-" + CLASS_IDS.incrementAndGet(), StandardCharsets.UTF_16LE);
            windowClass = registerClass();
            try {
                mailbox = createHandle(0, 0, "", 0, 0, 0, 0, MemorySegment.ofAddress(-3));
            } catch (Throwable failure) {
                UnregisterClassW.check(className, instance);
                throw failure;
            }
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Installs WNDCLASSEXW with a callback scoped to this pump.
    @SuppressWarnings("restricted")
    private MemorySegment registerClass() {
        try {
            var method = MethodHandles.lookup().findVirtual(Win32EventLoop.class, "procedure",
                    MethodType.methodType(long.class, MemorySegment.class, int.class, long.class, long.class));
            var stub = Linker.nativeLinker().upcallStub(MethodHandles.explicitCastArguments(
                    method.bindTo(this), PROCEDURE.toMethodType()), PROCEDURE, arena, WindowsABI.options());
            var layout = CURRENT.wndClass;
            var wc = arena.allocate(layout);
            wc.set(JAVA_INT, 0, (int) layout.byteSize());
            wc.set(ADDRESS, offset(layout, "lpfnWndProc"), stub);
            wc.set(ADDRESS, offset(layout, "hInstance"), instance);
            wc.set(ADDRESS, offset(layout, "hCursor"), LoadCursorW.handle(NULL, MemorySegment.ofAddress(32512)));
            wc.set(ADDRESS, offset(layout, "lpszClassName"), className);
            RegisterClassExW.check(wc);
            return wc;
        } catch (NoSuchMethodException | IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /// Lets Windows erase an opaque slot while its embedded view starts asynchronously.
    private MemorySegment opaqueSlotClass() {
        if (opaqueSlotClass == null) {
            var name = arena.allocateFrom("Oruto-Slot-" + CLASS_IDS.incrementAndGet(), StandardCharsets.UTF_16LE);
            var wc = arena.allocate(CURRENT.wndClass).copyFrom(windowClass);
            wc.set(ADDRESS, offset(CURRENT.wndClass, "lpszClassName"), name);
            wc.set(ADDRESS, offset(CURRENT.wndClass, "hbrBackground"), MemorySegment.ofAddress(COLOR_WINDOW + 1));
            RegisterClassExW.check(wc);
            opaqueSlotClass = name;
        }
        return opaqueSlotClass;
    }

    /// Creates a hidden native child with the requested background policy.
    MemorySegment createNativeSlot(NativeViewSlotConfig config, MemorySegment parent) {
        requireOpen();
        var name = config.transparentBackground() ? className : opaqueSlotClass();
        return createHandle(name, 0, 0x46000000, config.label(), 0, 0, 0, 0, parent);
    }

    /// Creates the owner or popup HWND without showing it.
    MemorySegment createHandle(int extended, int style, String title, int x, int y,
                               int width, int height, MemorySegment parent) {
        requireOpen();
        return createHandle(className, extended, style, title, x, y, width, height, parent);
    }

    /// Creates an HWND using a class registered by this pump.
    private MemorySegment createHandle(MemorySegment name, int extended, int style, String title, int x, int y,
                                       int width, int height, MemorySegment parent) {
        try (var temp = Arena.ofConfined()) {
            return CreateWindowExW.handle(extended, name, temp.allocateFrom(title, StandardCharsets.UTF_16LE),
                    style, x, y, width, height, parent, NULL, instance, NULL);
        }
    }

    /// Tracks a fully created window.
    void attach(Win32Surface surface) {
        windows.put(surface.hwnd.address(), surface);
    }

    /// Retires a destroyed handle and exits when the final top-level window closes.
    void detach(Win32Surface surface) {
        windows.remove(surface.hwnd.address());
        if (running && !closed && windows.isEmpty()) requestExit();
    }

    /// Creates a hidden top-level surface.
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        checkOwner();
        return new Win32WindowSurface(this, descriptor);
    }

    /// Required GraalVM registrations, available even on non-Windows build hosts.
    public static String foreignMetadata() {
        return Call.metadata();
    }

    /// Lists optional entry points without initializing any native libraries.
    public static @Unmodifiable Set<String> optionalSymbols() {
        return java.util.Arrays.stream(Call.values()).filter(Call::optional).map(Call::name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /// Changes the callback failure observer.
    public void setUncaughtUpcallHandler(Consumer<Throwable> handler) {
        checkOwner();
        uncaught = Objects.requireNonNull(handler);
    }

    /// Queues scalar messages only to this host's live application windows.
    public void postMessage(long hwnd, int message, long wParam, long lParam) {
        checkOwner();
        if (!windows.containsKey(hwnd)) throw new IllegalArgumentException("Unknown window");
        switch (message) {
            case 0x0005, 0x0007, 0x0008, 0x000F, 0x0010, 0x0100, 0x0101, 0x0102,
                 0x0200, 0x0201, 0x0202, 0x0204, 0x0205, 0x020A, 0x02A3 -> {}
            default -> throw new IllegalArgumentException("Expected a scalar input or window message");
        }
        PostMessageW.exactCheck(MemorySegment.ofAddress(hwnd), message, wParam, lParam);
    }

    /// Whether shutdown has begun.
    boolean isClosed() { return closed; }

    /// Rejects new desktop requests after host teardown.
    void requireOpen() {
        checkOwner();
        if (closed) throw new IllegalStateException("Closed host");
    }

    /// Returns the shared preferences snapshot and change notifications.
    public SystemAppearanceCapability appearance() {
        requireOpen();
        if (appearance == null) appearance = new Win32Appearance();
        return appearance;
    }

    /// Returns the shared interaction preferences snapshot and change notifications.
    public InteractionHintsCapability interactionHints() {
        requireOpen();
        if (interactionHints == null) interactionHints = new Win32InteractionHints(displays);
        return interactionHints;
    }

    /// Refreshes preferences once even when several HWNDs receive the same broadcast.
    void refreshAppearance() {
        if (appearance != null) appearance.refresh();
        if (interactionHints != null) interactionHints.refresh();
    }

    /// Returns an asynchronous shell dialog launcher.
    public FileDialogCapability dialogs() {
        requireOpen();
        return new Win32Dialogs(this);
    }

    /// Resolves the optional service on the UI thread.
    public ClipboardCapability clipboard() {
        requireOpen();
        if (clipboard == null) clipboard = new Win32Clipboard(this, mailbox);
        return clipboard;
    }

    /// Dispatches a scalar message and returns its native result.
    public long sendMessage(long hwnd, int message, long wParam, long lParam) {
        checkOwner();
        if (!windows.containsKey(hwnd) && !renderChildren.containsKey(hwnd)) throw new IllegalArgumentException("Unknown window");
        switch (message) {
            case 0x001A, 0x0020, 0x031A, 0x003D, 0x007F, 0x0084, 0x0100, 0x0101, 0x0102, 0x0104, 0x0105,
                 0x010D, 0x010E, 0x010F, 0x0207, 0x0208, 0x020B, 0x020C -> {}
            default -> throw new IllegalArgumentException("Expected a scalar window message");
        }
        if (message == 0x001A && lParam != 0) throw new IllegalArgumentException("Expected no settings string");
        return SendMessageW.result(MemorySegment.ofAddress(hwnd), message, wParam, lParam);
    }

    /// Guards even nested entries during CreateWindowExW and DestroyWindow.
    private long procedure(MemorySegment hwnd, int message, long wParam, long lParam) {
        if (CURRENT.ptrSize == 4) {
            wParam &= 0xffff_ffffL;
            lParam &= 0xffff_ffffL;
        }
        callbackDepth++;
        try {
            if (message == 0x0218 && hwnd.address() == monitorWindow.address() && (wParam == 10 || wParam == 0x8013)) {
                power.refresh();
                return 1;
            }
            if (message == 0x007e && hwnd.address() == monitorWindow.address()) {
                displays.refresh();
                for (var surface : windows.values()) surface.refreshMonitorInterval();
            }
            if (message == WAKEUP && mailbox != null && hwnd.address() == mailbox.address()) {
                if (!closed) drainTasks();
                return 0;
            }
            if (mailbox != null && hwnd.address() == mailbox.address() && !closed) {
                if (controllers != null && (message == 0xfe || message == 0xff))
                    controllers.hid.dispatch(message, wParam, lParam);
                if (message == 0x0113 && wParam == DEADLINE_TIMER) {
                    disarmDeadlineTimer();
                    drainDeadlines();
                    return 0;
                }
                if (message == 0x0113 && wParam == Win32Controllers.TIMER && controllers != null) {
                    controllers.poll();
                    return 0;
                }
                if (message == Win32Tray.MESSAGE && tray != null) {
                    tray.dispatch((int)wParam,(int)lParam);
                    return 0;
                }
                if (message == 0x0312 && shortcuts != null) {
                    shortcuts.trigger((int)wParam);
                    return 0;
                }
            }
            if (clipboard != null && hwnd.address() == mailbox.address() && clipboard.dispatch(message, wParam, lParam)) return 0;
            if (!renderChildren.isEmpty()) {
                @Nullable var owner = renderChildren.get(hwnd.address());
                if (owner != null) {
                    if (message == 0x0084) return -1; // HTTRANSPARENT
                    if (message == 0x0014) return 1;
                    if (message == 0x000F) {
                        owner.paint(hwnd);
                        return 0;
                    }
                }
            }
            @Nullable Win32Surface window = windows.get(hwnd.address());
            if (window != null) {
                long result = window.intercept(message, wParam, lParam);
                if (result != Long.MIN_VALUE) return result;
                if (window.dispatch(message, wParam, lParam)) return 0;
            }
            return DefWindowProcW.exactLong(hwnd, message, wParam, lParam);
        } catch (Throwable failure) {
            report(failure);
            if (message == 0x0010) return 0; // A failed close request must not destroy an in-flight surface.
            try {
                return DefWindowProcW.exactLong(hwnd, message, wParam, lParam);
            } catch (Throwable ignored) {
                return 0;
            }
        } finally {
            callbackDepth--;
        }
    }

    /// Observer failures must never unwind into user32.
    void report(Throwable failure) {
        try {
            uncaught.accept(failure);
        } catch (Throwable ignored) {
            // The callback boundary is the terminal failure handler.
        }
    }

    /// Preserves FIFO order with posted window input while capping mailbox WAKEUP depth during bursts.
    private void drainTasks() {
        int remaining = queuedWakeups.decrementAndGet();
        if (remaining < 0) {
            queuedWakeups.set(0);
            remaining = 0;
        }
        // Only drain multiple tasks on the last pending WAKEUP so intervening WM_* messages run first.
        int budget = remaining == 0 ? Math.min(Math.max(1, tasks.size()), 64) : 1;
        for (int i = 0; i < budget && !closed; i++) {
            @Nullable Runnable task = tasks.poll();
            if (task == null) break;
            try {
                task.run();
            } catch (Throwable failure) {
                report(failure);
            }
            if (exitRequested && callbackDepth > 1) {
                // A nested native modal loop cannot observe the Java exit flag.
                Call.quit();
                return;
            }
        }
        if (!closed && !tasks.isEmpty() && queuedWakeups.get() == 0) wakeUp();
    }

    /// Rejects thread-affinity violations before entering user32.
    void checkOwner() {
        if (!isPlatformThread()) throw new IllegalStateException("Expected the platform thread");
    }

    /// Whether this is the UI writer thread.
    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == owner;
    }

    /// Shares a single one-shot mailbox timer among all window deadlines.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        checkOwner();
        if (closed) return () -> {};
        var cancel = alarms.add(deadlineNanos, task);
        try {
            armDeadlineTimer();
        } catch (RuntimeException | Error failure) {
            cancel.run();
            throw failure;
        }
        return () -> {
            checkOwner();
            cancel.run();
            armDeadlineTimer();
        };
    }

    /// Stops periodic WM_TIMER delivery before invoking application code.
    private void disarmDeadlineTimer() {
        if (armedDeadlineNanos == Long.MAX_VALUE) return;
        KillTimer.exactInt(mailbox, DEADLINE_TIMER);
        armedDeadlineNanos = Long.MAX_VALUE;
    }

    /// Uses a posted task for due work and rounds future waits up to whole milliseconds.
    private void armDeadlineTimer() {
        if (closed || drainingAlarms) return;
        long due = alarms.first();
        if (due == armedDeadlineNanos) return;
        int wait = alarms.limitTimeout(-1, System.nanoTime());
        if (wait <= 0) {
            disarmDeadlineTimer();
            if (wait == 0 && !drainPosted) {
                drainPosted = true;
                post(() -> {
                    drainPosted = false;
                    drainDeadlines();
                });
            }
            return;
        }
        if (SetTimer.exactLong(mailbox, DEADLINE_TIMER, Math.min(wait, 0x7FFF_FFFE), NULL) == 0) {
            throw new IllegalStateException("Cannot arm deadline timer");
        }
        armedDeadlineNanos = due;
    }

    /// Checks the clock again for stale messages and long waits split across timers.
    private void drainDeadlines() {
        if (drainingAlarms) return;
        drainingAlarms = true;
        try {
            for (int i = 0; i < 256 && !exitRequested && !closed; i++) {
                @Nullable var task = alarms.pollDue(System.nanoTime());
                if (task == null) break;
                try { task.run(); }
                catch (Throwable failure) { report(failure); }
            }
        } finally {
            drainingAlarms = false;
            armDeadlineTimer();
        }
    }

    /// Enqueues one task with one wakeup.
    @Override
    public synchronized void post(Runnable task) {
        if (closed) throw new IllegalStateException("Closed host");
        tasks.add(Objects.requireNonNull(task));
        wakeUp();
    }

    /// Interrupts GetMessageW from any thread, bounding queued WAKEUP messages to avoid queue overflow.
    @Override
    public synchronized void wakeUp() {
        if (closed) return;
        if (queuedWakeups.incrementAndGet() > MAX_QUEUED_WAKEUPS) {
            queuedWakeups.decrementAndGet();
            return;
        }
        if (PostMessageW.exactInt(mailbox, WAKEUP, 0L, 0L) == 0) {
            queuedWakeups.decrementAndGet();
        }
    }

    /// Posts an exit request to the owner thread.
    @Override
    public void requestExit() {
        exitRequested = true;
        wakeUp();
    }

    /// Post the initial wakeup, but never keep the posted-message queue permanently nonempty
    /// just because a surface has an active ticker.
    void requestFrame(Win32Surface surface) {
        if (isPlatformThread() && running && rendering == surface) frames.addLast(surface);
        else post(() -> renderFrame(surface));
    }

    /// Matches the callback barrier for both the initial wakeup and subsequent frames.
    private void renderFrame(Win32Surface surface) {
        var previous = rendering;
        rendering = surface;
        try {
            surface.deliverWakeup();
        } catch (Throwable failure) {
            report(failure);
        } finally {
            rendering = previous;
        }
    }

    /// A bounded burst gives both queued input and animation an opportunity to progress.
    private void serviceMessages(MemorySegment msg, int last) {
        for (int n = 0; n < SYSTEM_BURST && !exitRequested; n++) {
            if (PeekMessageW.exactInt(msg, NULL, 0, last, 1) == 0) return;
            if (msg.get(JAVA_INT, CURRENT.ptrSize) == 0x0012) { // WM_QUIT bypasses the filter.
                exitRequested = true;
                return;
            }
            TranslateMessage.exactInt(msg);
            DispatchMessageW.exactLong(msg);
        }
    }

    /// Waits without polling, including while windows are hidden.
    @Override
    public void runLoop() {
        checkOwner();
        if (running || closed) throw new IllegalStateException("Cannot enter message pump");
        running = true;
        try (var temp = Arena.ofConfined()) {
            var msg = temp.allocate(CURRENT.msg);
            while (!exitRequested) {
                if (!frames.isEmpty()) {
                    // Let user32 dispatch pending input and activation work without a message range filter.
                    serviceMessages(msg, 0);
                    if (!exitRequested) renderFrame(frames.removeFirst());
                    continue;
                }
                int status = GetMessageW.exactInt(msg, NULL, 0, 0);
                if (status < 0) throw new IllegalStateException("GetMessageW failed");
                if (status == 0) break;
                boolean task = msg.get(JAVA_INT, CURRENT.ptrSize) == WAKEUP && msg.get(ADDRESS, 0).address() == mailbox.address();
                TranslateMessage.exactInt(msg);
                DispatchMessageW.exactLong(msg);
                if (task && frames.isEmpty()) serviceMessages(msg, SYSTEM_LAST);
            }
        } finally {
            running = false;
            exitRequested = false;
            if (closeRequested) close();
        }
    }

    /// Waits for nested WNDPROC entries to return before invalidating the stub.
    @Override
    public void close() {
        checkOwner();
        if (closed) return;
        if (callbackDepth != 0 || rendering != null) {
            if (!running) throw new IllegalStateException("Close the host outside a native callback");
            closeRequested = true;
            requestExit();
            return;
        }
        synchronized (this) {
            closed = true;
            queuedWakeups.set(0);
        }
        for (@Nullable Runnable pending; (pending = tasks.poll()) != null; ) {
            if (pending instanceof RunnableFuture<?> future) future.cancel(false);
        }
        disarmDeadlineTimer();
        alarms.clear();
        frames.clear();
        if (controllers != null) controllers.setListener(null);
        power.setListener(null);
        if (clipboard != null) clipboard.setChangeListener(null);
        displays.setListener(null);
        if (appearance != null) appearance.setListener(null);
        if (interactionHints != null) interactionHints.setListener(null);
        for (var window : windows.values().toArray(Win32Surface[]::new)) window.close();
        try (var temp = Arena.ofConfined()) {
            var msg = temp.allocate(CURRENT.msg);
            while (PeekMessageW.exactInt(msg, mailbox, 0, 0, 1) != 0) {
                DispatchMessageW.exactLong(msg);
            }
        }
        if (monitorWindow.address() != 0) DestroyWindow.check(monitorWindow);
        if (tray != null) tray.close();
        if (shortcuts != null) shortcuts.close();
        DestroyWindow.check(mailbox);
        if (clipboard != null) clipboard.close();
        if (opaqueSlotClass != null) UnregisterClassW.check(opaqueSlotClass, instance);
        UnregisterClassW.check(className, instance);
        arena.close();
    }

    /// Display topology clients also require the broadcast window.
    private boolean displayRequested;
    /// Inactive until observed.
    private final Win32Power power = new Win32Power(this);
    /// Host power service.
    public org.glavo.oruto.spi.host.SystemPowerCapability power() { requireOpen(); return power; }
    /// Acquires the top-level broadcast window or releases a power-only window.
    void monitorPower(boolean enabled) {
        if (enabled && monitorWindow.address() == 0) monitorWindow = createHandle(0x80, 0x80000000, "", 0, 0, 0, 0, NULL);
        if (!enabled && !displayRequested && monitorWindow.address() != 0) {
            DestroyWindow.check(monitorWindow);
            monitorWindow = NULL;
        }
    }

    /// Reads the actual client extent of an owned presentation target.
    public org.glavo.oruto.base.geometry.IntSize presentationSize(long handle) {
        checkOwner();
        if (!renderChildren.containsKey(handle)) throw new IllegalArgumentException("Unknown presentation child");
        try (var arena = Arena.ofConfined()) {
            var rect = arena.allocate(16, 4);
            GetClientRect.exactCheck(MemorySegment.ofAddress(handle), rect);
            return new org.glavo.oruto.base.geometry.IntSize(rect.get(java.lang.foreign.ValueLayout.JAVA_INT, 8),
                    rect.get(java.lang.foreign.ValueLayout.JAVA_INT, 12));
        }
    }

    /// Returns direct child HWNDs of an owned window in top-to-bottom Z-order.
    public @Unmodifiable List<Long> childOrder(long parentHwnd) {
        checkOwner();
        if (!windows.containsKey(parentHwnd)) throw new IllegalArgumentException("Unknown window");
        var order = new ArrayList<Long>();
        var current = GetWindow.pointer(MemorySegment.ofAddress(parentHwnd), 5); // GW_CHILD
        while (current.address() != 0) {
            order.add(current.address());
            current = GetWindow.pointer(current, 2); // GW_HWNDNEXT
        }
        return List.copyOf(order);
    }
}
