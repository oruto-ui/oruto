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
    /// Optional per-run scoped callback; mutually exclusive with {@link #body}.
    private @Nullable Consumer<EffectScope> scopedBody;
    /// Active per-run scope owned by this effect, closed before each re-run and on disposal.
    private @Nullable EffectScope runScope;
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

    /// Attaches a per-run scoped effect immediately without allocating a run scope until execution.
    Effect(EffectScope owner, Consumer<Runnable> scheduler, Consumer<EffectScope> scopedBody) {
        this.owner = owner;
        this.scheduler = scheduler;
        this.scopedBody = scopedBody;
        watch(true);
    }

    /// Reports whether this effect has not yet been disposed.
    private boolean isLive() {
        return body != null || scopedBody != null;
    }

    /// Closes the current per-run scope, clearing the field before cleanups run.
    private void closeRunScope() {
        @Nullable EffectScope current = runScope;
        if (current != null) {
            runScope = null;
            current.close();
        }
    }

    /// Dispatches only while the scope is live and unpaused.
    void dispatch() {
        if (!isLive()) return;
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

    /// Re-enqueues this effect once if dirtied while paused, or resumes its active run scope otherwise.
    void resumeIfDirty() {
        if (!isLive() || owner.isPaused()) return;
        if (dirtyWhilePaused) {
            dirtyWhilePaused = false;
            if (!queued) {
                queued = true;
                context.enqueue(this);
            }
        } else if (runScope != null && !runScope.isDisposed() && !runScope.isLocallyPaused()) {
            EffectScope.resumeSubtree(runScope);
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
        if (!isLive()) {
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
        if (!isLive()) return;
        if (running) throw new ReactiveCycleException();
        running = true;
        @Nullable EffectScope previousRun = runScope;
        try {
            pull();
        } finally {
            running = false;
        }
        // If pull short-circuited without replacing the run scope (e.g., unchanged computed dependency),
        // ensure any effects paused inside the retained run scope resume cleanly.
        if (previousRun != null && previousRun == runScope
                && !previousRun.isDisposed() && !previousRun.isLocallyPaused() && !owner.isPaused()) {
            EffectScope.resumeSubtree(previousRun);
        }
    }

    /// Effects have no downstream value.
    @Override
    boolean evaluate() {
        if (scopedBody != null) {
            closeRunScope();
            // A previous-run cleanup may have unsubscribed this effect or closed its owning scope.
            if (scopedBody == null || owner.isDisposed()) {
                return false;
            }
            var next = owner.createRunScope();
            runScope = next;
            try {
                scopedBody.accept(next);
            } catch (RuntimeException | Error failure) {
                try {
                    closeRunScope();
                } catch (RuntimeException | Error cleanupFailure) {
                    if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
            return false;
        }
        if (body != null) body.run();
        return false;
    }

    /// Disconnects upstream before closing any active run scope so cleanups cannot re-trigger this effect.
    void dispose() {
        if (!isLive()) return;
        body = null;
        scopedBody = null;
        dirtyWhilePaused = false;
        queued = false;
        clearDependencies();
        closeRunScope();
    }
}
