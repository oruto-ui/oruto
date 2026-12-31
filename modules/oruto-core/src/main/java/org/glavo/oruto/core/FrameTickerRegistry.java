package org.glavo.oruto.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.EffectScope;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages frame-ticker registrations, active-count queries, and zero-allocation per-frame advancement.
@NotNullByDefault
final class FrameTickerRegistry {
    /// A registration removed automatically when its owning scope disposes.
    @NotNullByDefault
    private record Registration(EffectScope scope, FrameTicker ticker) {}

    /// Live animation registrations, including temporarily inactive tickers.
    private final List<Registration> tickers = new ArrayList<>();
    /// One-shot writer callbacks drained at the start of the next commit while still {@code IDLE}.
    private final ArrayList<Runnable> beforeCommit = new ArrayList<>();
    /// Low-priority writer callbacks deferred until after urgent work in the current frame commits.
    private final ArrayList<Runnable> deferredNextFrame = new ArrayList<>();
    /// Reused snapshot buffer preventing steady-state heap allocations during iteration.
    private @Nullable Registration @Nullable [] buffer;

    /// Reports whether {@code registration} belongs to a live, unpaused scope and requests frames.
    private static boolean isRunnable(Registration registration) {
        return !registration.scope.isDisposed()
                && !registration.scope.isPaused()
                && registration.ticker.isActive();
    }

    /// Registers a ticker tied to {@code scope} and returns whether it is immediately runnable.
    boolean add(EffectScope scope, FrameTicker ticker) {
        var entry = new Registration(scope, Objects.requireNonNull(ticker));
        scope.onDispose(() -> tickers.remove(entry));
        tickers.add(entry);
        return isRunnable(entry);
    }

    /// Counts runnable registrations currently requesting frames.
    int activeCount() {
        int count = 0;
        for (var registration : tickers) {
            if (isRunnable(registration)) count++;
        }
        return count;
    }

    /// Reports whether any registered ticker is currently runnable.
    boolean hasActive() {
        for (var registration : tickers) {
            if (isRunnable(registration)) return true;
        }
        return false;
    }

    /// Advances every runnable ticker using {@code frameTime}.
    void advance(UIRuntime runtime, long frameTime) {
        int count = tickers.size();
        if (count == 0) return;
        if (count == 1) {
            var registration = tickers.getFirst();
            if (isRunnable(registration)) {
                runtime.markReactivePending();
                runtime.runScopedTick(registration.scope, () -> registration.ticker.tick(frameTime));
            }
            return;
        }
        @Nullable Registration[] snap = buffer;
        if (snap == null || snap.length < count) {
            snap = new @Nullable Registration[count];
            buffer = snap;
        }
        for (int i = 0; i < count; i++) snap[i] = tickers.get(i);
        try {
            for (int i = 0; i < count; i++) {
                var registration = Objects.requireNonNull(snap[i]);
                if (isRunnable(registration)) {
                    runtime.markReactivePending();
                    runtime.runScopedTick(registration.scope, () -> registration.ticker.tick(frameTime));
                }
            }
        } finally {
            Arrays.fill(snap, 0, count, null);
        }
    }

    /// Queues a one-shot callback to run in {@code IDLE} immediately before the next commit.
    void enqueueBeforeCommit(Runnable action) {
        beforeCommit.add(Objects.requireNonNull(action, "action"));
    }

    /// Reports whether any one-shot pre-commit callbacks are pending.
    boolean hasBeforeCommit() {
        return !beforeCommit.isEmpty();
    }

    /// Drains all queued one-shot pre-commit callbacks.
    void drainBeforeCommit() {
        if (beforeCommit.isEmpty()) return;
        var batch = List.copyOf(beforeCommit);
        beforeCommit.clear();
        for (var action : batch) {
            action.run();
        }
    }

    /// Queues a low-priority callback to run after urgent work in the current frame commits.
    void addDeferred(Runnable action) {
        deferredNextFrame.add(Objects.requireNonNull(action, "action"));
    }

    /// Reports whether any deferred next-frame callbacks are queued.
    boolean hasDeferred() {
        return !deferredNextFrame.isEmpty();
    }

    /// Moves queued deferred callbacks into {@link #beforeCommit} for execution in the next commit.
    boolean promoteDeferredToBeforeCommit() {
        if (deferredNextFrame.isEmpty()) return false;
        beforeCommit.addAll(deferredNextFrame);
        deferredNextFrame.clear();
        return true;
    }

    /// Clears all registrations and releases the scratch buffer.
    void clear() {
        tickers.clear();
        beforeCommit.clear();
        deferredNextFrame.clear();
        buffer = null;
    }
}
