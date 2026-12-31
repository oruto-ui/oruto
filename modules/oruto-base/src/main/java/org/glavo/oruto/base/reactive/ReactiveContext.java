package org.glavo.oruto.base.reactive;

import java.util.ArrayDeque;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-writer batching and nested mutation policies.
@NotNullByDefault
public final class ReactiveContext {
    /// Graph shared by all sources on this thread.
    private static final ThreadLocal<ReactiveContext> CURRENT = ThreadLocal.withInitial(ReactiveContext::new);
    /// Owner for direct access checks.
    private final Thread thread = Thread.currentThread();
    /// Dirty computations waiting to propagate a tentative change.
    private final ArrayDeque<Computation> dirty = new ArrayDeque<>();
    /// Invalidated effects in first-invalidation order.
    private final ArrayDeque<Effect> pending = new ArrayDeque<>();
    /// Innermost mutation policy.
    private @Nullable Guard guard;
    /// Diagnostics for this writer, absent in ordinary operation.
    private @Nullable Registration observer;

    /// Observes source changes on the current writer until the registration closes.
    /// The most recently installed live observer receives publications.
    public static AutoCloseable installObserver(ReactiveObserver observer) {
        var context = current();
        return context.observer = context.new Registration(Objects.requireNonNull(observer));
    }

    /// Allows independent windows to release diagnostics in any order.
    @NotNullByDefault
    private final class Registration implements AutoCloseable {
        /// Publication callback.
        final ReactiveObserver callback;
        /// Next live registration.
        private @Nullable Registration previous = observer;

        /// Saves the preceding observer.
        Registration(ReactiveObserver callback) {
            this.callback = callback;
        }

        /// Removes this registration on its owning writer.
        @Override public void close() {
            checkThread();
            if (observer == this) observer = previous;
            else {
                for (@Nullable Registration r = observer; r != null; r = r.previous) {
                    if (r.previous == this) {
                        r.previous = previous;
                        break;
                    }
                }
            }
            previous = null;
        }
    }

    /// Opaque origin of writes on this writer, restored when a deferred scheduler or effect runs.
    @Nullable Object cause;

    /// Returns the origin of the current mutation, or null outside a tagged scope.
    public static @Nullable Object mutationCause() {
        return current().cause;
    }

    /// Tags invalidations without changing batch boundaries. Coalesced effects use the latest cause,
    /// including an untagged write. Nested scopes restore the caller even when the body fails.
    public static void withMutationCause(@Nullable Object cause, Runnable body) {
        var context = current();
        @Nullable var previous = context.cause;
        context.cause = cause;
        try {
            body.run();
        } finally {
            context.cause = previous;
        }
    }

    /// Current read collector.
    @Nullable Computation tracker;
    /// Birth order for guard-relative local state.
    long sequence;
    /// Source-write generation for unobserved derived caches.
    long revision;
    /// Batch nesting, including pending effect dispatch.
    private int depth;
    /// Detects effect feedback within one dispatch turn.
    long turn;

    /// Instances are owned by CURRENT.
    private ReactiveContext() {}

    /// Returns this thread's graph.
    static ReactiveContext current() {
        return CURRENT.get();
    }

    /// Rejects access from another writer.
    void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Wrong reactive writer thread");
    }

    /// Installs an additional policy. Guards close in reverse order on the installing thread.
    public static Guard installGuard(ReactiveMutationGuard policy) {
        var context = current();
        return context.guard = new Guard(context, Objects.requireNonNull(policy));
    }

    /// A lexical mutation guard. Nested policies cannot relax outer restrictions.
    @NotNullByDefault
    public static final class Guard implements AutoCloseable {
        /// Graph owning this policy.
        private final ReactiveContext context;
        /// Callback for all writes in scope.
        private final ReactiveMutationGuard policy;
        /// Last source in existence before installation.
        private final long cutoff;
        /// Enclosing lexical policy.
        private final @Nullable Guard previous;

        /// Snapshots the birth order.
        private Guard(ReactiveContext context, ReactiveMutationGuard policy) {
            this.context = context;
            this.policy = policy;
            cutoff = context.sequence;
            previous = context.guard;
        }

        /// Removes this guard without disturbing enclosing policies.
        @Override
        public void close() {
            context.checkThread();
            if (context.guard != this) throw new IllegalStateException("Guard closed out of order");
            context.guard = previous;
        }
    }

    /// Runs even for identical writes so phase errors are observable.
    void checkWrite(Node source, long birth) {
        checkThread();
        for (@Nullable Guard g = guard; g != null; g = g.previous) {
            g.policy.beforeWrite(source, birth > g.cutoff);
        }
    }

    /// Finishes the entire push wave before any sink can read a diamond.
    void publish(Node source) {
        revision++;
        invalidate(source, Computation.DIRTY);
        if (observer != null) {
            int affected = dirty.size();
            propagate();
            @Nullable Throwable primary = null;
            try {
                observer.callback.onSignalPublished(source.birth, source instanceof Signal<?> s ? s.debugLabel() : null,
                        source.version, affected);
            } catch (RuntimeException | Error ex) {
                primary = ex;
                throw ex;
            } finally {
                try {
                    flush();
                } catch (RuntimeException | Error later) {
                    if (primary != null) {
                        if (primary != later) primary.addSuppressed(later);
                    } else {
                        throw later;
                    }
                }
            }
        } else {
            propagate();
            flush();
        }
    }

    /// Completes transitive invalidation before any observer can pull the graph.
    private void propagate() {
        while (!dirty.isEmpty()) invalidate(dirty.removeFirst(), Computation.MAYBE_DIRTY);
    }

    /// A changed cause also traverses an already dirty diamond, without scheduling duplicate effects.
    private void invalidate(Node source, int state) {
        for (@Nullable Dependency edge = source.first; edge != null; edge = edge.next) {
            var observer = edge.observer;
            if (observer.state == Computation.CLEAN || observer.cause != cause) dirty.addLast(observer);
            observer.cause = cause;
            observer.state = Math.max(observer.state, state);
            if (observer instanceof Effect effect && !effect.queued) {
                pending.addLast(effect);
                effect.queued = true;
            }
        }
    }

    /// Enqueues a resumed effect into the pending flush queue.
    void enqueue(Effect effect) {
        pending.addLast(effect);
    }

    /// Flushes committed writes even when a batch exits exceptionally.
    void batch(Runnable body) {
        depth++;
        try {
            body.run();
        } catch (RuntimeException | Error failure) {
            depth--;
            try {
                flush();
            } catch (RuntimeException | Error later) {
                if (failure != later) failure.addSuppressed(later);
            }
            throw failure;
        }
        depth--;
        flush();
    }

    /// Isolates failing effects so other queued work is never abandoned.
    private void flush() {
        if (depth != 0 || pending.isEmpty()) return;
        depth++;
        turn++;
        @Nullable Throwable failure = null;
        try {
            while (!pending.isEmpty()) {
                try {
                    var effect = pending.removeFirst();
                    @Nullable var previous = cause;
                    cause = effect.cause;
                    try {
                        effect.dispatch();
                    } finally {
                        cause = previous;
                    }
                } catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (ex != failure) failure.addSuppressed(ex);
                }
            }
        } finally {
            depth--;
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }
}
