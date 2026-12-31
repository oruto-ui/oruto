package org.glavo.oruto.core.task;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Environment-scoped pending resource registry owned by a {@code Suspense} boundary.
///
/// Tracks its authoritative {@code pendingCount} as a plain writer-thread integer so descendants
/// may register safely during {@code Component.build()} without violating reactive write guards.
/// Reactive signal observers are registered on {@link #trackerScope} so hidden descendants inside
/// {@code ActivityMode.HIDDEN} never deadlock completion notifications.
@NotNullByDefault
public final class SuspenseTracker {
    /// Unpaused scope owned by the enclosing {@code Suspense} boundary.
    private final EffectScope trackerScope;
    /// Optional runtime used to defer mirror-signal updates out of guarded commit phases.
    private final @Nullable UIRuntime runtime;
    /// Synchronous listener invoked whenever {@link #pendingCount} changes.
    private final IntConsumer onPendingCountChanged;
    /// Authoritative synchronous count of active pending tokens.
    private int pendingCount;
    /// Lazily allocated reactive mirror of {@link #pendingCount}.
    private @Nullable IntSignal pendingCountSignal;
    /// Lazily allocated reactive mirror of {@code pendingCount > 0}.
    private @Nullable BooleanSignal pendingSignal;
    /// True while a deferred mirror-signal sync is already scheduled post-commit.
    private boolean signalSyncScheduled;

    /// Constructs a tracker bound to {@code trackerScope}.
    private SuspenseTracker(EffectScope trackerScope, @Nullable UIRuntime runtime,
                            IntConsumer onPendingCountChanged) {
        this.trackerScope = Objects.requireNonNull(trackerScope, "trackerScope");
        this.runtime = runtime;
        this.onPendingCountChanged = Objects.requireNonNull(onPendingCountChanged, "onPendingCountChanged");
    }

    /// Creates a new {@link SuspenseTracker} bound to {@code trackerScope}.
    public static SuspenseTracker create(EffectScope trackerScope, @Nullable UIRuntime runtime,
                                         IntConsumer onPendingCountChanged) {
        return new SuspenseTracker(trackerScope, runtime, onPendingCountChanged);
    }

    /// Returns the authoritative synchronous pending count without touching any signal.
    public int currentPendingCount() {
        return pendingCount;
    }

    /// Reports synchronously whether at least one pending token is active.
    public boolean hasPending() {
        return pendingCount > 0;
    }

    /// Lazily exposes a reactive signal mirroring {@link #currentPendingCount()}.
    public ReadableIntSignal pendingCountSignal() {
        @Nullable IntSignal signal = pendingCountSignal;
        if (signal == null) {
            signal = Signal.ofInt(pendingCount);
            pendingCountSignal = signal;
        }
        return signal;
    }

    /// Lazily exposes a reactive boolean signal mirroring {@link #hasPending()}.
    public ReadableBooleanSignal pendingSignal() {
        @Nullable BooleanSignal signal = pendingSignal;
        if (signal == null) {
            signal = Signal.ofBoolean(pendingCount > 0);
            pendingSignal = signal;
        }
        return signal;
    }

    /// Acquires one idempotent pending token safe to call during {@code Component.build()}.
    public Subscription beginPending() {
        if (trackerScope.isDisposed()) return Subscription.EMPTY;
        pendingCount++;
        notifyChanged();
        boolean[] released = new boolean[1];
        return () -> {
            if (released[0]) return;
            released[0] = true;
            if (!trackerScope.isDisposed()) {
                pendingCount = Math.max(0, pendingCount - 1);
                notifyChanged();
            }
        };
    }

    /// Tracks {@code pending} on this tracker's unpaused scope while tying lifetime to {@code callerScope}.
    public Subscription track(EffectScope callerScope, ReadableBooleanSignal pending) {
        Objects.requireNonNull(callerScope, "callerScope");
        Objects.requireNonNull(pending, "pending");
        if (callerScope.isDisposed() || trackerScope.isDisposed()) return Subscription.EMPTY;

        @Nullable Subscription[] token = new Subscription[1];
        boolean[] released = new boolean[1];
        @Nullable Subscription[] effectSub = new Subscription[1];
        @Nullable Subscription[] ownerCleanup = new Subscription[1];

        // Capture initial pending state synchronously so Frame 1 reconciles immediately.
        if (Signal.untracked(pending::peek)) {
            token[0] = beginPending();
        }
        Runnable release = () -> {
            if (released[0]) return;
            released[0] = true;
            if (effectSub[0] != null) effectSub[0].unsubscribe();
            if (ownerCleanup[0] != null) ownerCleanup[0].unsubscribe();
            updateToken(token, false);
        };
        ownerCleanup[0] = callerScope.onDispose(release);
        effectSub[0] = trackerScope.effect(() -> updateToken(token, pending.get()));
        return release::run;
    }

    /// Opts a {@link UITask} into this boundary according to {@code policy}.
    public Subscription trackTask(EffectScope callerScope, UITask<?> task, SuspensePolicy policy) {
        Objects.requireNonNull(callerScope, "callerScope");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(policy, "policy");
        return switch (policy) {
            case NONE -> Subscription.EMPTY;
            case ALWAYS -> track(callerScope, task.runningSignal());
            case INITIAL_ONLY -> trackInitialOnly(callerScope, task.stateSignal(), task.runningSignal());
        };
    }

    /// Opts a {@link RestartableTask} into this boundary according to {@code policy}.
    public Subscription trackTask(EffectScope callerScope, RestartableTask<?> task, SuspensePolicy policy) {
        Objects.requireNonNull(callerScope, "callerScope");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(policy, "policy");
        return switch (policy) {
            case NONE -> Subscription.EMPTY;
            case ALWAYS -> track(callerScope, task.runningSignal());
            case INITIAL_ONLY -> trackInitialOnly(callerScope, task.stateSignal(), task.runningSignal());
        };
    }

    /// Tracks a task until its first terminal state, releasing and unsubscribing automatically afterward.
    private Subscription trackInitialOnly(EffectScope callerScope,
                                          ReadableSignal<UITaskState> stateSignal,
                                          ReadableBooleanSignal runningSignal) {
        if (callerScope.isDisposed() || trackerScope.isDisposed()) return Subscription.EMPTY;
        if (Signal.untracked(() -> stateSignal.peek().isTerminal())) return Subscription.EMPTY;

        boolean[] settled = new boolean[1];
        boolean[] released = new boolean[1];
        @Nullable Subscription[] token = new Subscription[1];
        @Nullable Subscription[] effectSub = new Subscription[1];
        @Nullable Subscription[] ownerCleanup = new Subscription[1];

        if (Signal.untracked(runningSignal::peek)) {
            token[0] = beginPending();
        }
        Runnable release = () -> {
            if (released[0]) return;
            released[0] = true;
            if (effectSub[0] != null) effectSub[0].unsubscribe();
            if (ownerCleanup[0] != null) ownerCleanup[0].unsubscribe();
            updateToken(token, false);
        };
        ownerCleanup[0] = callerScope.onDispose(release);
        effectSub[0] = trackerScope.effect(() -> {
            UITaskState state = stateSignal.get();
            boolean running = runningSignal.get();
            if (settled[0]) return;
            if (state.isTerminal()) {
                settled[0] = true;
                release.run();
            } else {
                updateToken(token, running);
            }
        });
        return release::run;
    }

    /// Acquires or releases a single pending token idempotently.
    private void updateToken(@Nullable Subscription[] token, boolean active) {
        if (active) {
            if (token[0] == null) {
                token[0] = beginPending();
            }
        } else {
            @Nullable Subscription held = token[0];
            if (held != null) {
                token[0] = null;
                held.unsubscribe();
            }
        }
    }

    /// Notifies the owning boundary synchronously and mirrors reactive signals safely.
    private void notifyChanged() {
        onPendingCountChanged.accept(pendingCount);
        syncSignalsSafely();
    }

    /// Updates lazily allocated mirror signals immediately when unguarded or post-commit otherwise.
    private void syncSignalsSafely() {
        if (pendingCountSignal == null && pendingSignal == null) return;
        @Nullable UIRuntime rt = runtime;
        if (rt == null || isUnguarded(rt.currentPhase())) {
            applySignals();
        } else if (!signalSyncScheduled) {
            signalSyncScheduled = true;
            rt.scheduleAfterCommit(() -> {
                signalSyncScheduled = false;
                if (!trackerScope.isDisposed()) {
                    applySignals();
                }
            });
        }
    }

    /// Writes the current count into any allocated mirror signals in one batch.
    private void applySignals() {
        int count = pendingCount;
        Signal.batch(() -> {
            if (pendingCountSignal != null) pendingCountSignal.set(count);
            if (pendingSignal != null) pendingSignal.set(count > 0);
        });
    }

    /// Reports whether signal writes are allowed in {@code phase}.
    private static boolean isUnguarded(CommitPhase phase) {
        return phase == CommitPhase.IDLE
                || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS;
    }
}
