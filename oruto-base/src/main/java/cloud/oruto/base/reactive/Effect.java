package cloud.oruto.base.reactive;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A tracked leaf that can hand work to an external commit scheduler.
@NotNullByDefault
final class Effect extends Computation implements Runnable {
    /// Scheduler receiving one pending job across any number of source writes.
    private final Consumer<Runnable> scheduler;
    /// Released on disposal so a pending job cannot retain the caller's closure.
    private @Nullable Runnable body;
    /// A job already accepted by the reactive or external queue.
    boolean queued;
    /// Last dispatch turn for feedback detection.
    private long lastTurn;

    /// Attaches immediately. The scope registers cleanup before the initial execution.
    Effect(Consumer<Runnable> scheduler, Runnable body) {
        this.scheduler = scheduler;
        this.body = body;
        watch(true);
    }

    /// Dispatches only while the scope is live.
    void dispatch() {
        if (body == null) return;
        try {
            if (lastTurn == context.turn) throw new ReactiveCycleException();
            lastTurn = context.turn;
            scheduler.accept(this);
        } catch (RuntimeException | Error ex) {
            queued = false;
            throw ex;
        }
    }

    /// Executes on the writer, ignoring stale jobs after disposal.
    @Override
    public void run() {
        context.checkThread();
        queued = false;
        if (body != null) pull();
    }

    /// Effects have no downstream value.
    @Override
    boolean evaluate() {
        if (body != null) body.run();
        return false;
    }

    /// Disconnects upstream even if there is still a pending job.
    void dispose() {
        if (body == null) return;
        body = null;
        watch(false);
    }
}
