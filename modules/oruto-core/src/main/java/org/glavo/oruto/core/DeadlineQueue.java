package org.glavo.oruto.core;

import java.util.Objects;
import java.util.PriorityQueue;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stable priority queue with lazy cancellation, bounded tombstone compaction, and host wakeup coalescing.
@NotNullByDefault
final class DeadlineQueue implements DeadlineScheduler {
    /// Bounds callbacks that schedule more work for the current instant.
    private static final int MAX_DEADLINE_DISPATCH = 256;

    /// Owning runtime providing thread checks, phase checks, and error-boundary ticking.
    private final UIRuntime runtime;
    /// Pending callbacks ordered by due time and FIFO registration order.
    private final PriorityQueue<Entry> heap = new PriorityQueue<>();
    /// Independent unscaled monotonic clock source.
    private LongSupplier monotonicClock = System::nanoTime;
    /// Registered host/observer alarm callbacks.
    private final java.util.List<LongConsumer> wakeupListeners = new java.util.ArrayList<>();
    /// Last deadline timestamp delivered to {@link #wakeupListener}.
    private long lastNotifiedDeadline = Long.MAX_VALUE;
    /// Monotonic FIFO tie breaker.
    private long sequence;
    /// Cancelled entries still sitting inside {@link #heap}.
    private int dead;
    /// Prevents nested drains from bypassing {@link #MAX_DEADLINE_DISPATCH}.
    private boolean dispatching;
    /// Number of callbacks fired in the active batch.
    private int fired;

    /// Creates a deadline queue bound to {@code runtime}.
    DeadlineQueue(UIRuntime runtime) {
        this.runtime = runtime;
    }

    /// Replaces the unscaled clock used for future relative deadlines.
    void setClock(LongSupplier clock) {
        this.monotonicClock = Objects.requireNonNull(clock);
    }

    /// Returns the active unscaled monotonic clock.
    LongSupplier clock() {
        return monotonicClock;
    }

    /// Subscribes an alarm listener and immediately delivers the current earliest deadline when armed.
    Runnable addWakeupListener(LongConsumer listener) {
        Objects.requireNonNull(listener, "listener");
        wakeupListeners.add(listener);
        long due = first();
        if (due != Long.MAX_VALUE) {
            listener.accept(due);
        }
        return () -> wakeupListeners.remove(listener);
    }

    /// Clears listener state during runtime shutdown.
    void resetOnClose() {
        wakeupListeners.clear();
        lastNotifiedDeadline = Long.MAX_VALUE;
        monotonicClock = System::nanoTime;
    }

    /// A cancellable action and its optional scope cleanup.
    @NotNullByDefault
    private final class Entry implements DeadlineHandle, Comparable<Entry> {
        /// Absolute due timestamp.
        private final long due;
        /// Registration order for FIFO tie breaking.
        private final long order = sequence++;
        /// Optional owning reactive scope for error-boundary isolation.
        private final @Nullable EffectScope scope;
        /// Detachable disposal registration.
        private final @Nullable EffectScope registration;
        /// Pending callback, cleared as soon as terminal.
        private @Nullable Runnable action;
        /// Distinguishes cancellation from normal execution.
        private boolean cancelled;

        /// Reserves {@link Long#MAX_VALUE} to represent an empty queue.
        Entry(long due, Runnable action, @Nullable EffectScope scope) {
            this.due = Math.min(due, Long.MAX_VALUE - 1);
            this.action = Objects.requireNonNull(action);
            this.scope = scope;
            boolean closed = runtime.isClosed();
            registration = scope == null || closed || scope.isDisposed() ? null : scope.childScope();
            if (registration != null) registration.onDispose(this::cancel);
        }

        /// Orders by due timestamp then registration sequence.
        @Override public int compareTo(Entry other) {
            int time = Long.compare(due, other.due);
            return time == 0 ? Long.compare(order, other.order) : time;
        }

        /// Releases cleanup registration and callback reference before user code runs.
        private void finish(boolean cancel) {
            cancelled = cancel;
            action = null;
            if (registration != null) registration.close();
        }

        /// Marks this entry cancelled and notifies the host if the queue head changed.
        @Override public void cancel() {
            if (isDone()) return;
            runtime.verifyWriterThread();
            finish(true);
            dead++;
            changed();
        }

        /// Whether execution was suppressed by cancellation or disposal.
        @Override public boolean isCancelled() { return cancelled; }

        /// Whether this entry is no longer pending.
        @Override public boolean isDone() { return action == null; }
    }

    /// Reads the host monotonic clock directly.
    @Override public long nowNanos() {
        if (!runtime.isClosed()) runtime.verifyWriterThread();
        return monotonicClock.getAsLong();
    }

    /// Registers an unscoped action at {@code due}.
    @Override public DeadlineHandle scheduleAt(long due, Runnable action) {
        return add(null, due, action);
    }

    /// Registers an action owned by {@code scope} at {@code due}.
    @Override public DeadlineHandle scheduleAt(EffectScope scope, long due, Runnable action) {
        return add(Objects.requireNonNull(scope), due, action);
    }

    /// Rejects expired scopes or closed runtimes without arming the host.
    private DeadlineHandle add(@Nullable EffectScope scope, long due, Runnable action) {
        if (!runtime.isClosed()) runtime.verifyWriterThread();
        var entry = new Entry(due, action, scope);
        if (runtime.isClosed() || scope != null && scope.isDisposed()) {
            entry.finish(true);
        } else {
            heap.add(entry);
            changed();
        }
        return entry;
    }

    /// Discards cancelled heads and periodically compacts buried tombstones.
    long first() {
        while (!heap.isEmpty()) {
            var entry = heap.element();
            if (!entry.isDone() && (entry.scope == null || !entry.scope.isDisposed())) break;
            heap.remove();
            if (entry.isDone()) dead--;
            else entry.finish(true);
        }
        if (dead > 16 && dead >= heap.size() - dead) {
            heap.removeIf(Entry::isDone);
            dead = 0;
        }
        return heap.isEmpty() ? Long.MAX_VALUE : heap.element().due;
    }

    /// Coalesces deadline changes made by callbacks during the same drain.
    void changed() {
        if (dispatching) return;
        long due = first();
        if (lastNotifiedDeadline == due) return;
        lastNotifiedDeadline = due;
        if (!wakeupListeners.isEmpty()) {
            for (var listener : java.util.List.copyOf(wakeupListeners)) {
                listener.accept(due);
            }
        }
    }

    /// Dispatches due callbacks in one event batch without spinning on future timestamps.
    boolean dispatch(long now) {
        if (dispatching || first() > now || heap.isEmpty()) return false;
        dispatching = true;
        fired = 0;
        try {
            if (runtime.currentPhase() == CommitPhase.EVENT_BATCH) drain(now);
            else runtime.runEventBatch(() -> drain(now));
            return fired != 0;
        } finally {
            dispatching = false;
            changed();
        }
    }

    /// Runs due entries including newly scheduled immediate callbacks up to {@link #MAX_DEADLINE_DISPATCH}.
    private void drain(long now) {
        while (fired < MAX_DEADLINE_DISPATCH && first() <= now && !heap.isEmpty()) {
            var entry = heap.remove();
            var action = Objects.requireNonNull(entry.action);
            entry.finish(false);
            fired++;
            if (entry.scope == null) action.run();
            else runtime.runScopedTick(entry.scope, action);
        }
    }

    /// Cancels all outstanding entries and disarms the host listener.
    void clear() {
        while (!heap.isEmpty()) {
            var entry = heap.remove();
            if (!entry.isDone()) entry.finish(true);
        }
        dead = 0;
        changed();
    }
}
