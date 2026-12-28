package org.glavo.oruto.platform.android.internal;

import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.internal.PlatformAlarms;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-idle-polling Android event loop backed by `ALooper`, [PlatformAlarms], and on-demand `AChoreographer`.
@NotNullByDefault
public final class AndroidEventLoop implements HostEventLoop, AutoCloseable {
    /// Native NDK operations (or fake implementation in desktop tests).
    private final AndroidNativeOps ops;
    /// Platform-thread alarm queue bounding poll timeouts only when alarms are armed.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Cross-thread task queue drained on every wake cycle.
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Guards looper pointer lifetime and loop running/closed state transitions.
    private final Object looperLock = new Object();
    /// Platform thread owning `ALooper` and UI state.
    private volatile Thread owner = Thread.currentThread();
    /// Acquired native `ALooper*`, or zero before bind / after release.
    private long looperPtr;
    /// Thread-local `AChoreographer*`, or zero if unavailable.
    private long choreographerPtr;
    /// Handle owning the native `AChoreographer` upcall stub arena until loop exit.
    private @Nullable AutoCloseable choreographerRegistration;
    /// Whether loop exit has been requested.
    private volatile boolean exit;
    /// Whether [runLoop()] is actively running.
    private boolean running;
    /// Whether native resources have been permanently retired.
    private boolean closed;
    /// Deferred host cleanup executed after [runLoop()] finishes draining.
    private @Nullable Runnable onExit;
    /// True when at least one active surface requested a frame opportunity.
    private volatile boolean vsyncRequested;
    /// True while a one-shot `AChoreographer` callback is currently armed.
    private volatile boolean vsyncArmed;
    /// True after `AChoreographer` fired and before the paint dispatcher ran.
    private volatile boolean vsyncFired;
    /// Most recent frame timestamp delivered by `AChoreographer`.
    private volatile long vsyncFrameTimeNanos;
    /// Callback invoked on VSync or immediate paint fallback.
    private Runnable paintDispatcher = () -> {};
    /// Queries next paint delay (`0` now, `>0` capped delay ms, `-1` idle).
    private IntSupplier paintDelayMillis = () -> -1;
    /// Receives throwables caught at the native choreographer upcall boundary.
    private Consumer<Throwable> uncaughtUpcallHandler;

    /// Creates an event loop bound to [ops].
    public AndroidEventLoop(AndroidNativeOps ops) {
        this.ops = Objects.requireNonNull(ops);
        this.uncaughtUpcallHandler = failure ->
                ops.log(AndroidNdk.ANDROID_LOG_ERROR, "OrutoAndroid", "Uncaught upcall failure: " + failure);
    }

    /// Configures paint dispatch and delay query callbacks supplied by the host surface manager.
    public void setPaintHooks(Runnable dispatcher, IntSupplier delaySupplier) {
        paintDispatcher = Objects.requireNonNull(dispatcher);
        paintDelayMillis = Objects.requireNonNull(delaySupplier);
    }

    /// Installs the observer invoked if a choreographer callback throws.
    public void setUncaughtUpcallHandler(Consumer<Throwable> handler) {
        uncaughtUpcallHandler = Objects.requireNonNull(handler);
    }

    /// Prepares the native `ALooper` and `AChoreographer` on the calling platform thread.
    public void bindPlatformThread() {
        if (Thread.currentThread().isVirtual()) {
            throw new IllegalStateException("Android ALooper requires a platform thread");
        }
        synchronized (looperLock) {
            if (closed) return;
            owner = Thread.currentThread();
            if (looperPtr != 0) return;
            long ptr = ops.looperPrepare(AndroidNdk.ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
            if (ptr == 0) {
                throw new IllegalStateException("ALooper_prepare returned null");
            }
            ops.looperAcquire(ptr);
            looperPtr = ptr;
            choreographerPtr = ops.choreographerGetInstance();
            if (choreographerPtr != 0) {
                choreographerRegistration = ops.registerChoreographerCallback(
                        this::onChoreographerFrame,
                        failure -> uncaughtUpcallHandler.accept(failure));
            }
        }
    }

    /// Returns whether the calling thread owns this event loop.
    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == owner;
    }

    /// Schedules work on the platform thread and wakes `ALooper_pollOnce` if idle.
    @Override
    public void post(Runnable task) {
        Objects.requireNonNull(task);
        tasks.add(task);
        wakeUp();
    }

    /// Schedules a one-shot platform-thread alarm without introducing idle polling.
    @Override
    public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        if (!isPlatformThread()) throw new IllegalStateException("Expected Android platform thread");
        Objects.requireNonNull(task);
        if (exit || closed) return () -> {};
        return alarms.add(deadlineNanos, task);
    }

    /// Wakes `ALooper_pollOnce` from any thread.
    @Override
    public void wakeUp() {
        long ptr;
        synchronized (looperLock) {
            if (closed || looperPtr == 0) return;
            ptr = looperPtr;
        }
        ops.looperWake(ptr);
    }

    /// Requests an on-demand VSync callback for pending surface work.
    void requestVsync() {
        if (exit || closed) return;
        vsyncRequested = true;
        if (!isPlatformThread()) {
            wakeUp();
            return;
        }
        if (running) {
            armChoreographerIfNeeded();
        } else {
            wakeUp();
        }
    }

    /// Clears pending VSync demand when surfaces become occluded or hibernated.
    void cancelVsync() {
        vsyncRequested = false;
    }

    /// Requests loop termination and interrupts any blocking wait.
    @Override
    public void requestExit() {
        exit = true;
        vsyncRequested = false;
        wakeUp();
    }

    /// Returns the most recent choreographer frame timestamp in nanoseconds.
    long lastFrameTimeNanos() {
        return vsyncFrameTimeNanos;
    }

    /// Returns whether the event loop is currently running.
    public boolean isRunning() {
        synchronized (looperLock) {
            return running;
        }
    }

    /// Runs the blocking `ALooper_pollOnce` loop on the platform thread until [requestExit()] is called.
    @Override
    public void runLoop() {
        bindPlatformThread();
        synchronized (looperLock) {
            if (!isPlatformThread()) throw new IllegalStateException("Android loop requires the platform thread");
            if (running || closed) throw new IllegalStateException("Android event loop unavailable");
            running = true;
        }
        try {
            dispatchLoop();
        } finally {
            drainTasks(false);
            @Nullable Runnable cleanup;
            synchronized (looperLock) {
                running = false;
                cleanup = onExit;
                onExit = null;
            }
            drainTasks(false);
            releaseNativeResources();
            if (cleanup != null) cleanup.run();
        }
    }

    /// Requests exit and defers [cleanup] until [runLoop()] exits if it is currently active.
    public boolean stop(Runnable cleanup) {
        Objects.requireNonNull(cleanup);
        boolean active;
        synchronized (looperLock) {
            exit = true;
            vsyncRequested = false;
            active = running;
            if (active) onExit = cleanup;
        }
        wakeUp();
        return active;
    }

    /// Synchronously executes [action] on the platform thread with a bounded wait.
    public boolean runOnPlatformThreadSync(Runnable action, long timeoutMillis) {
        Objects.requireNonNull(action);
        if (isPlatformThread()) {
            action.run();
            return true;
        }
        boolean loopActive;
        synchronized (looperLock) {
            loopActive = running && !exit && !closed;
        }
        if (!loopActive) {
            return false;
        }
        var done = new CountDownLatch(1);
        var error = new AtomicReference<@Nullable Throwable>();
        post(() -> {
            try {
                action.run();
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                done.countDown();
            }
        });
        boolean completed = awaitLatch(done, timeoutMillis);
        rethrowIfPresent(error.get());
        return completed;
    }

    /// Synchronously evaluates [supplier] on the platform thread, returning [defaultValue] on timeout or shutdown.
    public boolean callOnPlatformThreadSync(BooleanSupplier supplier, long timeoutMillis, boolean defaultValue) {
        Objects.requireNonNull(supplier);
        if (isPlatformThread()) {
            return supplier.getAsBoolean();
        }
        boolean loopActive;
        synchronized (looperLock) {
            loopActive = running && !exit && !closed;
        }
        if (!loopActive) {
            return defaultValue;
        }
        var done = new CountDownLatch(1);
        var result = new AtomicBoolean(defaultValue);
        var error = new AtomicReference<@Nullable Throwable>();
        post(() -> {
            try {
                result.set(supplier.getAsBoolean());
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                done.countDown();
            }
        });
        boolean completed = awaitLatch(done, timeoutMillis);
        rethrowIfPresent(error.get());
        return completed ? result.get() : defaultValue;
    }

    /// Main event pump: drains tasks, fires due alarms, dispatches VSync paints, and sleeps indefinitely when idle.
    private void dispatchLoop() {
        while (!exit) {
            drainTasks(true);
            if (exit) break;
            drainAlarms();
            if (exit) break;
            if (vsyncFired) {
                vsyncFired = false;
                paintDispatcher.run();
                if (exit) break;
                drainTasks(true);
                if (exit) break;
            }
            int cappedWait = armChoreographerIfNeeded();
            if (exit) break;
            if (!tasks.isEmpty() || vsyncFired) continue;
            long now = System.nanoTime();
            int timeout = alarms.limitTimeout(cappedWait, now);
            if (timeout == 0) continue;
            ops.looperPollOnce(timeout);
        }
    }

    /// Drains queued cross-thread runnables, optionally pausing once loop exit is requested.
    private void drainTasks(boolean stopOnExit) {
        @Nullable Runnable task;
        while ((task = tasks.poll()) != null) {
            task.run();
            if (stopOnExit && exit) {
                break;
            }
        }
    }

    /// Executes up to 256 due alarms per cycle so exit and input remain responsive.
    private void drainAlarms() {
        @Nullable Runnable task;
        long now = System.nanoTime();
        for (int i = 0; i < 256 && !exit && (task = alarms.pollDue(now)) != null; i++) {
            task.run();
        }
    }

    /// Arms a one-shot `AChoreographer` callback only when work is immediately due; returns capped wait ms or `-1`.
    private int armChoreographerIfNeeded() {
        if (!vsyncRequested || vsyncArmed || exit) return -1;
        int delay = paintDelayMillis.getAsInt();
        if (delay < 0) {
            vsyncRequested = false;
            return -1;
        }
        if (delay > 0) {
            return delay;
        }
        vsyncRequested = false;
        if (choreographerPtr != 0) {
            vsyncArmed = true;
            ops.choreographerPostFrameCallback(choreographerPtr);
        } else {
            paintDispatcher.run();
        }
        return -1;
    }

    /// Minimal native upcall body recording frame arrival without executing user code on the NDK callback stack.
    private void onChoreographerFrame(long frameTimeNanos) {
        vsyncArmed = false;
        vsyncFrameTimeNanos = frameTimeNanos;
        vsyncFired = true;
    }

    /// Releases choreographer callback arena and `ALooper` reference outside active polling.
    private void releaseNativeResources() {
        @Nullable AutoCloseable registration;
        long ptr;
        synchronized (looperLock) {
            if (closed) return;
            closed = true;
            alarms.clear();
            vsyncRequested = false;
            vsyncArmed = false;
            vsyncFired = false;
            registration = choreographerRegistration;
            choreographerRegistration = null;
            choreographerPtr = 0;
            ptr = looperPtr;
            looperPtr = 0;
        }
        if (registration != null) {
            try {
                registration.close();
            } catch (Exception ignored) {
                // Best-effort cleanup of native upcall arena.
            }
        }
        if (ptr != 0) {
            ops.looperRelease(ptr);
        }
    }

    /// Closes native resources immediately when the loop is not active.
    @Override
    public void close() {
        boolean active;
        synchronized (looperLock) {
            exit = true;
            active = running;
        }
        wakeUp();
        if (!active) {
            releaseNativeResources();
        }
    }

    /// Waits for [latch] up to [timeoutMillis] while preserving thread interruption status.
    private static boolean awaitLatch(CountDownLatch latch, long timeoutMillis) {
        boolean interrupted = false;
        long deadlineNanos = System.nanoTime() + Math.max(0L, timeoutMillis) * 1_000_000L;
        while (true) {
            long remaining = deadlineNanos - System.nanoTime();
            if (remaining <= 0L) {
                if (interrupted) Thread.currentThread().interrupt();
                return latch.getCount() == 0L;
            }
            try {
                boolean finished = latch.await(remaining, TimeUnit.NANOSECONDS);
                if (interrupted) Thread.currentThread().interrupt();
                return finished;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
    }

    /// Rethrows a captured platform-thread exception on the synchronous caller thread.
    private static void rethrowIfPresent(@Nullable Throwable failure) {
        if (failure == null) return;
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
        throw new IllegalStateException("Android platform task failed", failure);
    }
}
