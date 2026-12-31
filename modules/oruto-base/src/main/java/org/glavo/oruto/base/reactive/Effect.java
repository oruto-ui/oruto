package org.glavo.oruto.base.reactive;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A tracked leaf that can hand work to an external commit scheduler.
@NotNullByDefault
final class Effect extends Computation implements Runnable {
    /// Maximum number of re-dispatches allowed for one effect within a single flush turn.
    private static final int MAX_TURN_DISPATCHES = 64;
    /// Owning scope whose paused state suppresses dispatch and execution.
    private final EffectScope owner;
    /// Scheduler receiving one pending job across any number of source writes.
    private final Consumer<Runnable> scheduler;
    /// Released on disposal so a pending job cannot retain the caller's closure.
    private @Nullable Runnable body;
    /// A job already accepted by the reactive or external queue.
    boolean queued;
    /// True when invalidated while {@link #owner} was paused.
    private boolean dirtyWhilePaused;
    /// Last dispatch turn for feedback detection.
    private long lastTurn;
    /// Number of times this effect has been dispatched in the current turn.
    private int turnCount;
    /// Guards against direct re-entrant execution of the same effect.
    private boolean running;

    /// Attaches immediately. The scope registers cleanup before the initial execution.
    Effect(EffectScope owner, Consumer<Runnable> scheduler, Runnable body) {
        this.owner = owner;
        this.scheduler = scheduler;
        this.body = body;
        watch(true);
    }

    /// Dispatches only while the scope is live and unpaused.
    void dispatch() {
        if (body == null) return;
        if (owner.isPaused()) {
            dirtyWhilePaused = true;
            queued = false;
            return;
        }
        try {
            if (running) throw new ReactiveCycleException();
            if (lastTurn == context.turn) {
                if (++turnCount > MAX_TURN_DISPATCHES) throw new ReactiveCycleException();
            } else {
                lastTurn = context.turn;
                turnCount = 1;
            }
            scheduler.accept(this);
        } catch (RuntimeException | Error ex) {
            queued = false;
            throw ex;
        }
    }

    /// Marks this effect dirty while registered under an already paused scope.
    void markDirtyWhilePaused() {
        dirtyWhilePaused = true;
    }

    /// Re-enqueues this effect once if it was dirtied while its scope was paused.
    void resumeIfDirty() {
        if (body != null && dirtyWhilePaused && !owner.isPaused()) {
            dirtyWhilePaused = false;
            if (!queued) {
                queued = true;
                context.enqueue(this);
            }
        }
    }

    /// Runs the initial evaluation and disposes immediately on failure before pending flushes run.
    void runInitial() {
        context.batch(() -> {
            try {
                execute();
            } catch (RuntimeException | Error ex) {
                dispose();
                throw ex;
            }
        });
    }

    /// Executes on the writer inside a batch, ignoring stale jobs after disposal and deferring while paused.
    @Override
    public void run() {
        context.checkThread();
        if (body == null) {
            queued = false;
            return;
        }
        if (owner.isPaused()) {
            dirtyWhilePaused = true;
            queued = false;
            return;
        }
        @Nullable var previous = context.cause;
        context.cause = cause;
        try {
            context.batch(this::execute);
        } finally {
            context.cause = previous;
        }
    }

    /// Pulls this effect's dependencies while guarding against re-entrant execution.
    private void execute() {
        queued = false;
        if (body == null) return;
        if (running) throw new ReactiveCycleException();
        running = true;
        try {
            pull();
        } finally {
            running = false;
        }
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
        dirtyWhilePaused = false;
        queued = false;
        clearDependencies();
    }
}
