package org.glavo.oruto.core.task;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.task.UITaskContext.ProgressSnapshot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Background UI task bridging an off-thread executor with writer-confined reactive signals.
///
/// Separates cancellation (cooperative {@link CancellationSource} plus optional worker thread
/// interrupt), lock-free coalescing (at most one queued UI dispatch), and frame/interval throttling
/// ({@link ProgressDeliveryPolicy}) with zero idle wakeups once settled.
@NotNullByDefault
public final class UITask<T extends @Nullable Object> {
    /// Owning UI runtime for frame-paced / deadline-throttled commits.
    private final UIRuntime runtime;
    /// Lifetime scope whose disposal cancels this task.
    private final EffectScope scope;
    /// Background and UI thread dispatchers.
    private final TaskDispatchers dispatchers;
    /// Progress delivery policy.
    private final ProgressDeliveryPolicy policy;
    /// Whether {@link #cancel()} interrupts the worker thread.
    private final boolean interruptOnCancel;
    /// Cooperative cancellation source (zero allocation flag).
    private final CancellationSource cancellation;
    /// Task execution body.
    private final UITaskBody<T> body;

    /// Reactive signals (strictly mutated on UI writer thread).
    private final Signal<UITaskState> state = Signal.of(UITaskState.READY);
    private final BooleanSignal running = Signal.ofBoolean(false);
    private final DoubleSignal progress = Signal.ofDouble(-1.0);
    private final DoubleSignal workDone = Signal.ofDouble(0.0);
    private final DoubleSignal totalWork = Signal.ofDouble(0.0);
    private final Signal<String> message = Signal.of("");
    private final Signal<@Nullable T> value = Signal.of(null);
    private final Signal<@Nullable Throwable> exception = Signal.of(null);
    private final CompletableFuture<T> completion = new CompletableFuture<>();

    /// Lock-free coalesced progress buffer.
    private final AtomicReference<@Nullable ProgressSnapshot> pendingProgress = new AtomicReference<>();
    /// Ensures at most one flush runnable is queued on {@code uiDispatcher}.
    private final AtomicBoolean flushScheduled = new AtomicBoolean();
    /// Set once a terminal state is requested so trailing worker updates are ignored.
    private final AtomicBoolean terminalRequested = new AtomicBoolean();
    /// Guards single worker start.
    private final AtomicBoolean started = new AtomicBoolean();
    /// Optional backing execution handle for interrupt-on-cancel.
    private final AtomicReference<@Nullable Future<?>> workerFuture = new AtomicReference<>();

    /// Detachable cleanup registered with {@link #scope}.
    private final Subscription scopeCleanup;
    /// Optional pending interval deadline handle (UI thread only).
    private @Nullable DeadlineHandle pendingDeadline;
    /// Optional one-shot pre-commit frame flag (UI thread only).
    private boolean frameFlushQueued;
    /// Last delivery timestamp for {@link ProgressDeliveryPolicy.MinInterval} (UI thread only).
    private long lastDeliveryNanos = Long.MIN_VALUE;
    /// True once terminal UI state has been applied (UI thread only).
    private boolean settled;

    /// Optional internal progress/terminal mirror hooks used by {@link RestartableTask}.
    @Nullable Runnable onProgressApplied;
    @Nullable Runnable onSettled;

    /// Constructs a task in {@link UITaskState#READY}.
    UITask(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            UITaskBody<T> body,
            ProgressDeliveryPolicy policy,
            boolean interruptOnCancel,
            CancellationSource cancellation
    ) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.dispatchers = Objects.requireNonNull(dispatchers, "dispatchers");
        this.body = Objects.requireNonNull(body, "body");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.interruptOnCancel = interruptOnCancel;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.scopeCleanup = scope.onDispose(() -> {
            if (!settled) cancel();
        });
    }

    /// Creates and immediately starts a task attached to {@code scope}.
    public static <T extends @Nullable Object> UITask<T> start(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            UITaskBody<T> body
    ) {
        return start(runtime, scope, dispatchers, body, dispatchers.defaultProgressPolicy(), true);
    }

    /// Creates and immediately starts a task with explicit delivery and interruption policies.
    public static <T extends @Nullable Object> UITask<T> start(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            UITaskBody<T> body,
            ProgressDeliveryPolicy policy,
            boolean interruptOnCancel
    ) {
        var task = new UITask<>(runtime, scope, dispatchers, body, policy, interruptOnCancel, new CancellationSource());
        task.begin();
        return task;
    }

    /// Transitions to {@link UITaskState#RUNNING} and submits the body to {@code backgroundExecutor}.
    void begin() {
        if (!started.compareAndSet(false, true)) return;
        if (cancellation.isCancelled() || scope.isDisposed()) {
            settleOnUI(UITaskState.CANCELLED, null, null);
            return;
        }
        Signal.batch(() -> {
            running.set(true);
            state.set(UITaskState.RUNNING);
        });
        var context = new WorkerContext();
        Runnable work = () -> {
            try {
                T result = body.run(context);
                if (cancellation.isCancelled()) {
                    scheduleTerminal(UITaskState.CANCELLED, null, null);
                } else {
                    scheduleTerminal(UITaskState.SUCCEEDED, result, null);
                }
            } catch (OperationCancelledException _) {
                scheduleTerminal(UITaskState.CANCELLED, null, null);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                if (cancellation.isCancelled()) {
                    scheduleTerminal(UITaskState.CANCELLED, null, null);
                } else {
                    scheduleTerminal(UITaskState.FAILED, null, new InterruptedException("Task interrupted"));
                }
            } catch (Throwable ex) {
                if (cancellation.isCancelled()) {
                    scheduleTerminal(UITaskState.CANCELLED, null, null);
                } else {
                    scheduleTerminal(UITaskState.FAILED, null, ex);
                }
            }
        };

        var futureTask = new java.util.concurrent.FutureTask<Void>(work, null);
        workerFuture.set(futureTask);
        if (cancellation.isCancelled()) {
            if (interruptOnCancel) futureTask.cancel(true);
            scheduleTerminal(UITaskState.CANCELLED, null, null);
            return;
        }
        try {
            dispatchers.backgroundExecutor().execute(futureTask);
        } catch (Throwable ex) {
            scheduleTerminal(UITaskState.FAILED, null, ex);
        }
    }

    /// Enqueues a coalesced progress/message update from any thread.
    private void enqueueProgress(ProgressSnapshot snapshot) {
        if (terminalRequested.get() || cancellation.isCancelled()) return;
        pendingProgress.accumulateAndGet(snapshot, ProgressSnapshot::merge);
        if (flushScheduled.compareAndSet(false, true)) {
            dispatchers.uiDispatcher().accept(this::handleScheduledFlush);
        }
    }

    /// Executes on the UI writer thread according to {@link #policy}.
    private void handleScheduledFlush() {
        if (settled || scope.isDisposed()) {
            pendingProgress.set(null);
            flushScheduled.set(false);
            return;
        }
        switch (policy) {
            case ProgressDeliveryPolicy.CoalescedImmediate _ -> drainAndApplyProgress();
            case ProgressDeliveryPolicy.FramePaced _ -> {
                if (!frameFlushQueued) {
                    frameFlushQueued = true;
                    runtime.runBeforeNextCommit(() -> {
                        frameFlushQueued = false;
                        if (!settled && !scope.isDisposed()) {
                            drainAndApplyProgress();
                        }
                    });
                }
            }
            case ProgressDeliveryPolicy.MinInterval min -> {
                long now = runtime.deadlines().nowNanos();
                long minNanos = min.interval().toNanos();
                if (lastDeliveryNanos == Long.MIN_VALUE || now - lastDeliveryNanos >= minNanos) {
                    lastDeliveryNanos = now;
                    drainAndApplyProgress();
                } else if (pendingDeadline == null) {
                    long delayNanos = Math.max(1L, minNanos - (now - lastDeliveryNanos));
                    pendingDeadline = runtime.deadlines().scheduleAt(scope, now + delayNanos, () -> {
                        pendingDeadline = null;
                        if (!settled && !scope.isDisposed()) {
                            lastDeliveryNanos = runtime.deadlines().nowNanos();
                            drainAndApplyProgress();
                        }
                    });
                }
            }
        }
    }

    /// Drains pending coalesced progress atomically on the UI writer thread and prevents lost wakeups.
    private void drainAndApplyProgress() {
        @Nullable ProgressSnapshot snap = pendingProgress.getAndSet(null);
        flushScheduled.set(false);
        if (snap != null && !settled) {
            Signal.batch(() -> applyProgress(snap));
        }
        // Re-check for concurrent worker write arriving between getAndSet and clearing flushScheduled.
        if (!settled && pendingProgress.get() != null && flushScheduled.compareAndSet(false, true)) {
            dispatchers.uiDispatcher().accept(this::handleScheduledFlush);
        }
    }

    /// Applies one snapshot inside a batch on the UI writer thread.
    private void applyProgress(ProgressSnapshot snap) {
        if (snap.hasProgress()) {
            workDone.set(snap.workDone());
            totalWork.set(snap.totalWork());
            progress.set(snap.progress());
        }
        if (snap.hasMessage() && snap.message() != null) {
            message.set(snap.message());
        }
        if (onProgressApplied != null) onProgressApplied.run();
    }

    /// Marshals terminal completion onto the UI writer thread.
    private void scheduleTerminal(UITaskState terminalState, @Nullable T result, @Nullable Throwable error) {
        if (!terminalRequested.compareAndSet(false, true)) return;
        dispatchers.uiDispatcher().accept(() -> settleOnUI(terminalState, result, error));
    }

    /// Atomically commits final progress, result/error, running=false, and terminal state.
    private void settleOnUI(UITaskState terminalState, @Nullable T result, @Nullable Throwable error) {
        if (settled) return;
        settled = true;
        frameFlushQueued = false;
        if (pendingDeadline != null) {
            pendingDeadline.cancel();
            pendingDeadline = null;
        }
        flushScheduled.set(false);
        @Nullable ProgressSnapshot finalSnap = pendingProgress.getAndSet(null);
        scopeCleanup.unsubscribe();

        UITaskState effective = cancellation.isCancelled() ? UITaskState.CANCELLED : terminalState;
        Signal.batch(() -> {
            if (finalSnap != null) {
                applyProgress(finalSnap);
            }
            if (effective == UITaskState.SUCCEEDED) {
                value.set(result);
                exception.set(null);
            } else if (effective == UITaskState.FAILED) {
                exception.set(error);
            }
            running.set(false);
            state.set(effective);
        });
        if (onSettled != null) onSettled.run();

        switch (effective) {
            case SUCCEEDED -> completion.complete(result);
            case CANCELLED -> completion.cancel(false);
            case FAILED -> completion.completeExceptionally(
                    error != null ? error : new IllegalStateException("Task failed"));
            default -> {}
        }
    }

    /// Cancels this task idempotently, optionally interrupting the blocking worker thread.
    public boolean cancel() {
        boolean first = !cancellation.isCancelled();
        cancellation.cancel();
        @Nullable Future<?> f = workerFuture.get();
        if (f != null && interruptOnCancel) {
            f.cancel(true);
        }
        if (first) {
            if (terminalRequested.compareAndSet(false, true)) {
                dispatchers.uiDispatcher().accept(() -> settleOnUI(UITaskState.CANCELLED, null, null));
            }
        }
        return first;
    }

    /// Returns whether cancellation has been requested.
    public boolean isCancelled() {
        return cancellation.isCancelled();
    }

    /// Current task state.
    public UITaskState state() {
        return state.get();
    }

    /// Reactive lifecycle state.
    public ReadableSignal<UITaskState> stateSignal() { return state; }

    /// Zero-boxing reactive running flag.
    public ReadableBooleanSignal runningSignal() { return running; }

    /// Reactive normalized progress ({@code -1.0} when indeterminate, {@code 0.0..1.0} otherwise).
    public ReadableDoubleSignal progressSignal() { return progress; }

    /// Reactive completed work amount.
    public ReadableDoubleSignal workDoneSignal() { return workDone; }

    /// Reactive total work amount.
    public ReadableDoubleSignal totalWorkSignal() { return totalWork; }

    /// Reactive status message.
    public ReadableSignal<String> messageSignal() { return message; }

    /// Reactive task result (populated atomically on {@link UITaskState#SUCCEEDED}).
    public ReadableSignal<@Nullable T> valueSignal() { return value; }

    /// Reactive failure cause (populated atomically on {@link UITaskState#FAILED}).
    public ReadableSignal<@Nullable Throwable> exceptionSignal() { return exception; }

    /// Completion stage settled on the UI writer thread right after signals update.
    public CompletionStage<T> completion() { return completion; }

    /// Worker-facing context delegating coalesced updates into this task.
    @NotNullByDefault
    private final class WorkerContext implements UITaskContext {
        @Override
        public CancellationToken cancellation() {
            return cancellation.token();
        }

        @Override
        public void updateProgress(double done, double total) {
            double norm = (total > 0.0 && Double.isFinite(total) && Double.isFinite(done))
                    ? Math.clamp(done / total, 0.0, 1.0)
                    : -1.0;
            enqueueProgress(new ProgressSnapshot(done, total, norm, null, true, false));
        }

        @Override
        public void updateIndeterminate() {
            enqueueProgress(new ProgressSnapshot(0.0, 0.0, -1.0, null, true, false));
        }

        @Override
        public void updateMessage(String msg) {
            enqueueProgress(new ProgressSnapshot(0.0, 0.0, -1.0, Objects.requireNonNull(msg, "message"), false, true));
        }
    }
}
