package org.glavo.oruto.core.host;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;

/// Bounded platform workers shared by independent surfaces, with a lazy composition timer.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SharedRenderPool extends RenderExecutor implements AutoCloseable {
    /// Identifies pool workers independently of thread names or the current window's presenter.
    private static final ScopedValue<Boolean> WORKER = ScopedValue.newInstance();
    /// Workers retain at most one set of thread-local scratch buffers each.
    private final ExecutorService workers;
    /// Only schedules wakeups, never renders.
    private final ScheduledThreadPoolExecutor timer;

    /// Creates an idle pool without starting any threads.
    SharedRenderPool(int threads) {
        var factory = Thread.ofPlatform().daemon(true).name("Oruto-RenderPool-", 1).factory();
        workers = Executors.newFixedThreadPool(threads,
                task -> factory.newThread(() -> ScopedValue.where(WORKER, true).run(task)));
        timer = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().daemon(true).name("Oruto-CompositionTimer").factory());
        timer.setRemoveOnCancelPolicy(true);
        timer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    /// Whether the current thread owns reusable scratch for a shared render pool.
    public static boolean isWorkerThread() { return WORKER.isBound(); }

    /// Queues one actor turn behind previously submitted turns.
    @Override
    void execute(Runnable step) {
        workers.execute(step);
    }

    /// Removes cancelled ticks from the timer queue immediately.
    @Override
    Runnable scheduleAfter(long delayNanos, Runnable wakeup) {
        var future = timer.schedule(wakeup, delayNanos, TimeUnit.NANOSECONDS);
        return () -> future.cancel(false);
    }

    /// Cancels outstanding timers and drains workers after all sessions have closed.
    @Override
    public void close() {
        timer.close();
        workers.close();
    }
}
