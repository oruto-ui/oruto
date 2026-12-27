package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.internal.PlatformAlarms;
import org.glavo.oruto.spi.host.HostEventLoop;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single writer. No periodic timer or network work runs on an idle loop.
@NotNullByDefault
final class WebEventLoop implements HostEventLoop {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Thread that constructed the host.
    private final Thread owner = Thread.currentThread();
    /// Work submitted by transport readers and UI producers.
    private final LinkedBlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>();
    /// Termination is independent of queued work.
    private volatile boolean exiting;

    /// Optional coordinator teardown before a server loop releases shared application resources.
    private @Nullable Runnable onExit;

    /// Installs the owner-thread exit action before the loop starts.
    void onExit(Runnable action) {
        check();
        onExit = action;
    }

    /// Rejects writes to a different host thread.
    void check() {
        if (!isPlatformThread()) throw new IllegalStateException("Not the platform thread");
    }

    /// Whether this caller owns the queue.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }

    /// Posts an event unless shutdown has started.
    @Override public void post(Runnable task) { if (!exiting) tasks.add(task); }

    /// Unblocks an idle writer.
    @Override public void wakeUp() { tasks.add(() -> {}); }

    /// Includes a platform alarm in the next blocking wait.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        check();
        if (exiting) return () -> {};
        return alarms.add(deadlineNanos, task);
    }

    /// Processes posted tasks in arrival order.
    @Override public void runLoop() {
        check();
        try {
            while (!exiting) {
                @Nullable var due = alarms.pollDue(System.nanoTime());
                if (due != null) due.run();
                if (exiting) break;
                long wait = alarms.waitNanos(System.nanoTime());
                @Nullable var task = wait < 0 ? tasks.take() : tasks.poll(wait, TimeUnit.NANOSECONDS);
                if (task != null) task.run();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            alarms.clear();
            if (onExit != null) onExit.run();
        }
    }

    /// Requests shutdown from any thread.
    @Override public void requestExit() {
        exiting = true;
        wakeUp();
    }
}
