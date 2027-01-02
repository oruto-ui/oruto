package org.glavo.oruto.core.host;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.spi.host.PlatformAlarms;
import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/// Owner-thread event loop for offscreen scenes. No native window or timer is created.
@NotNullByDefault
public final class VirtualOutputHost implements PlatformHost, HostEventLoop, SystemBackCapability {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Hardware-free input for the owner thread.
    private final VirtualControllerCapability controllers = new VirtualControllerCapability(this::nanoTime);
    /// Deterministic non-POSIX in-memory storage capability for headless tests.
    private final InMemoryStorageCapability storage = new InMemoryStorageCapability();
    /// Returns the deterministic in-memory storage capability exposed by this host.
    public InMemoryStorageCapability storage() { return storage; }
    /// Exposes deterministic controller, storage, back, activation, wake-lock, interaction-hints, and platform-behavior injection.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == SystemBackCapability.class) return type.cast(this);
        if (type == AppActivationCapability.class) return type.cast(activation);
        if (type == WakeLockCapability.class) return type.cast(wakeLocks);
        if (type == InteractionHintsCapability.class) return type.cast(hintsCapability);
        if (type == PlatformBehaviorCapability.class) return type.cast(behaviorCapability);
        if (type == org.glavo.oruto.spi.storage.StorageCapability.class || type == InMemoryStorageCapability.class) {
            return type.cast(storage);
        }
        return type == org.glavo.oruto.spi.controller.ControllerCapability.class || type == VirtualControllerCapability.class
                ? type.cast(controllers) : null;
    }

    /// Single UI writer.
    private final Thread owner = Thread.currentThread();
    /// Clock may advance independently of wall time.
    private final LongSupplier clock;
    /// Initial device scale.
    private final float scale;
    /// FIFO shared with producers.
    private final LinkedBlockingQueue<Runnable> work = new LinkedBlockingQueue<>();
    /// Owned targets in creation order.
    private final Set<VirtualOutputSurface> windows = new LinkedHashSet<>();
    /// Surface identity allocator.
    private long nextId;
    /// Stops the blocking pump.
    private volatile boolean exiting;
    /// Prevents new surfaces after teardown.
    private boolean closed;

    /// Uses system monotonic time at unit scale.
    public VirtualOutputHost() { this(System::nanoTime, 1); }

    /// Uses caller-controlled time and a positive finite scale.
    public VirtualOutputHost(LongSupplier clockNanos, float defaultScaleFactor) {
        clock = Objects.requireNonNull(clockNanos);
        if (!(defaultScaleFactor > 0 && Float.isFinite(defaultScaleFactor))) throw new IllegalArgumentException("Invalid scale");
        scale = defaultScaleFactor;
    }

    /// Checks owner-thread operations.
    void check() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the virtual output thread");
    }

    /// Assigns a unique target identity.
    long allocateId() { check(); return ++nextId; }
    /// Removes a closed root.
    void remove(VirtualOutputSurface window) { windows.remove(window); }
    /// Backend identifier.
    @Override public String name() { return "virtual"; }
    /// The host is its own event loop.
    @Override public VirtualOutputHost eventLoop() { return this; }
    /// Current virtual timestamp.
    @Override public long nanoTime() { return clock.getAsLong(); }
    /// Opens an offscreen target.
    @Override public VirtualOutputSurface createWindow(WindowDescriptor descriptor) {
        check();
        if (closed) throw new IllegalStateException("Host closed");
        var surface = new VirtualOutputSurface(this, descriptor.initialLogicalSize(), scale, null);
        windows.add(surface);
        return surface;
    }
    /// Tests UI thread affinity.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
    /// Queues one callback.
    @Override public void post(Runnable task) { if (!exiting) work.add(task); }
    /// Interrupts a blocking wait.
    @Override public void wakeUp() { work.offer(() -> {}); }
    /// Finishes the current callback before returning.
    @Override public void requestExit() { exiting = true; wakeUp(); }
    /// Whether {@link #requestExit()} has been requested.
    public boolean isExiting() { return exiting; }

    /// Processes only the tasks present at entry, bounding self-scheduled animation work.
    public int drainPending() {
        check();
        int count = work.size();
        int fired = 0;
        while (!exiting && fired < 256) {
            @Nullable var due = alarms.pollDue(nanoTime());
            if (due == null) break;
            due.run();
            fired++;
        }
        for (int i = 0; i < count; i++) {
            @Nullable var task = work.poll();
            if (task == null) return fired + i;
            task.run();
        }
        return fired + count;
    }

    /// Includes a platform alarm in the next blocking wait.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        check();
        if (exiting) return () -> {};
        return alarms.add(deadlineNanos, task);
    }

    /// Blocks without polling when there are no tasks.
    @Override public void runLoop() {
        check();
        try {
            while (!exiting) {
                @Nullable var due = alarms.pollDue(nanoTime());
                if (due != null) due.run();
                if (exiting) break;
                long wait = alarms.waitNanos(nanoTime());
                @Nullable var task = wait < 0 ? work.take() : work.poll(wait, TimeUnit.NANOSECONDS);
                if (task != null) task.run();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /// Retires all owned targets.
    @Override public void close() {
        check();
        if (closed) return;
        closed = true;
        back = null;
        activation.close();
        wakeLocks.releaseAll();
        controllers.setListener(null);
        hintsCapability.setListener(null);
        behaviorCapability.setListener(null);
        requestExit();
        work.clear();
        alarms.clear();
        for (var window : List.copyOf(windows)) window.close();
    }

    /// Simulated interaction hints capability for deterministic testing.
    private InteractionHints interactionHints = InteractionHints.DEFAULT;
    /// Active interaction-hints change observer.
    private @Nullable java.util.function.Consumer<InteractionHints> interactionHintsListener;
    /// Capability adapter exposing {@link #interactionHints}.
    private final InteractionHintsCapability hintsCapability = new InteractionHintsCapability() {
        /// Returns the latest configured interaction hints.
        @Override public InteractionHints currentHints() { return interactionHints; }
        /// Replaces or clears the change observer.
        @Override public void setListener(@Nullable java.util.function.Consumer<InteractionHints> listener) {
            interactionHintsListener = listener;
        }
    };

    /// Returns the currently configured interaction hints.
    public InteractionHints interactionHints() { return interactionHints; }

    /// Replaces the interaction hints and notifies any registered session observer on the host thread.
    public void setInteractionHints(InteractionHints next) {
        check();
        Objects.requireNonNull(next, "next");
        if (interactionHints.equals(next)) return;
        interactionHints = next;
        if (interactionHintsListener != null) interactionHintsListener.accept(next);
    }

    /// Simulated platform behavior conventions for deterministic testing.
    private PlatformBehavior platformBehavior = PlatformBehavior.current();
    /// Active platform-behavior change observer.
    private @Nullable java.util.function.Consumer<PlatformBehavior> platformBehaviorListener;
    /// Capability adapter exposing {@link #platformBehavior}.
    private final PlatformBehaviorCapability behaviorCapability = new PlatformBehaviorCapability() {
        /// Returns the latest configured platform behavior.
        @Override public PlatformBehavior currentBehavior() { return platformBehavior; }
        /// Replaces or clears the change observer.
        @Override public void setListener(@Nullable java.util.function.Consumer<PlatformBehavior> listener) {
            platformBehaviorListener = listener;
        }
    };

    /// Returns the currently configured platform behavior.
    public PlatformBehavior platformBehavior() { return platformBehavior; }

    /// Replaces the platform behavior and notifies any registered session observer on the host thread.
    public void setPlatformBehavior(PlatformBehavior next) {
        check();
        Objects.requireNonNull(next, "next");
        if (platformBehavior.equals(next)) return;
        platformBehavior = next;
        if (platformBehaviorListener != null) platformBehaviorListener.accept(next);
    }

    /// Cold-start buffered activation queue for deterministic activation/deep-link tests.
    private final AppActivationQueue activation = new AppActivationQueue();

    /// Delivers or buffers a deterministic {@link AppActivationEvent} on the host thread.
    public void emitActivation(AppActivationEvent event) {
        check();
        activation.emit(Objects.requireNonNull(event, "event"));
    }

    /// Simulated idle policy shared by all windows.
    private final WakeLockTracker wakeLocks = new WakeLockTracker((display, system) -> {});
    /// Whether display sleep is inhibited.
    public boolean isDisplayAwakeInhibited() { return wakeLocks.isDisplayAwakeInhibited(); }
    /// Whether idle suspend is inhibited.
    public boolean isSystemSleepInhibited() { return wakeLocks.isSystemSleepInhibited(); }

    /// Registered platform navigation callback.
    private @Nullable BooleanSupplier back;

    /// Replaces the callback for simulated Back actions.
    @Override public void setBackHandler(@Nullable BooleanSupplier handler) { back = handler; }

    /// Delivers a simulated system Back action on the host thread.
    public boolean dispatchBack() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the virtual output thread");
        return back != null && back.getAsBoolean();
    }
}
