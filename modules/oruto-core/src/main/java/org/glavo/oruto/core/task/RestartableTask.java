package org.glavo.oruto.core.task;

import java.util.Objects;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.DoubleSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.LatestTaskSlot;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Latest-request-wins restartable background task built atop {@link LatestTaskSlot}.
///
/// Exposes stable reactive signals across multiple runs so declarative {@code View}s bind once.
/// Superseded runs are cancelled, optionally interrupted, and guarded by epoch checks so stale
/// progress or completion callbacks can never overwrite newer state.
@NotNullByDefault
public final class RestartableTask<T extends @Nullable Object> {
    /// Owning UI runtime.
    private final UIRuntime runtime;
    /// Owning scope.
    private final EffectScope owner;
    /// Task dispatchers.
    private final TaskDispatchers dispatchers;
    /// Default progress delivery policy for restarted runs.
    private final ProgressDeliveryPolicy defaultPolicy;
    /// Epoch slot guaranteeing latest-request-wins isolation.
    private final LatestTaskSlot slot;

    /// Stable exposed reactive signals.
    private final Signal<UITaskState> state = Signal.of(UITaskState.READY);
    private final BooleanSignal running = Signal.ofBoolean(false);
    private final DoubleSignal progress = Signal.ofDouble(-1.0);
    private final DoubleSignal workDone = Signal.ofDouble(0.0);
    private final DoubleSignal totalWork = Signal.ofDouble(0.0);
    private final Signal<String> message = Signal.of("");
    private final Signal<@Nullable T> value = Signal.of(null);
    private final Signal<@Nullable Throwable> exception = Signal.of(null);

    /// Currently active task handle, if any.
    private @Nullable UITask<T> currentTask;

    /// Creates a restartable task bound to {@code owner}.
    public RestartableTask(UIRuntime runtime, EffectScope owner, TaskDispatchers dispatchers,
                           ProgressDeliveryPolicy defaultPolicy) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.dispatchers = Objects.requireNonNull(dispatchers, "dispatchers");
        this.defaultPolicy = Objects.requireNonNull(defaultPolicy, "defaultPolicy");
        this.slot = LatestTaskSlot.in(owner);
    }

    /// Creates a restartable task using {@code dispatchers.defaultProgressPolicy()}.
    public RestartableTask(UIRuntime runtime, EffectScope owner, TaskDispatchers dispatchers) {
        this(runtime, owner, dispatchers, dispatchers.defaultProgressPolicy());
    }

    /// Cancels any previous run and starts {@code body} using default policy, interrupt-on-cancel,
    /// and clearing previous value.
    public UITask<T> restart(UITaskBody<T> body) {
        return restart(body, defaultPolicy, true, false);
    }

    /// Cancels any previous run and starts {@code body} with explicit policy and value retention control.
    public UITask<T> restart(
            UITaskBody<T> body,
            ProgressDeliveryPolicy policy,
            boolean interruptOnCancel,
            boolean retainPreviousValue
    ) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(policy, "policy");
        if (currentTask != null) {
            currentTask.cancel();
            currentTask = null;
        }
        var handle = slot.start();
        long epoch = handle.epoch();
        var source = new CancellationSource();
        handle.taskScope().onDispose(source::cancel);

        var task = new UITask<>(runtime, handle.taskScope(), dispatchers, body, policy, interruptOnCancel, source);
        currentTask = task;

        Signal.batch(() -> {
            if (!retainPreviousValue) {
                value.set(null);
            }
            exception.set(null);
            progress.set(-1.0);
            workDone.set(0.0);
            totalWork.set(0.0);
            message.set("");
            running.set(true);
            state.set(UITaskState.RUNNING);
        });

        task.onProgressApplied = () -> {
            slot.runIfCurrent(epoch, () -> Signal.batch(() -> {
                workDone.set(task.workDoneSignal().peek());
                totalWork.set(task.totalWorkSignal().peek());
                progress.set(task.progressSignal().peek());
                message.set(task.messageSignal().peek());
            }));
        };
        task.onSettled = () -> {
            slot.runIfCurrent(epoch, () -> {
                currentTask = null;
                Signal.batch(() -> {
                    workDone.set(task.workDoneSignal().peek());
                    totalWork.set(task.totalWorkSignal().peek());
                    progress.set(task.progressSignal().peek());
                    message.set(task.messageSignal().peek());
                    UITaskState endState = task.stateSignal().peek();
                    if (endState == UITaskState.SUCCEEDED) {
                        value.set(task.valueSignal().peek());
                        exception.set(null);
                    } else if (endState == UITaskState.FAILED) {
                        exception.set(task.exceptionSignal().peek());
                    }
                    running.set(false);
                    state.set(endState);
                });
            });
        };

        task.begin();
        return task;
    }

    /// Cancels the active run if any.
    public void cancel() {
        if (currentTask != null) {
            var t = currentTask;
            currentTask = null;
            t.cancel();
        }
        slot.cancelCurrent();
    }

    /// Cancels any active run and resets all signals back to {@link UITaskState#READY}.
    public void reset() {
        cancel();
        Signal.batch(() -> {
            state.set(UITaskState.READY);
            running.set(false);
            progress.set(-1.0);
            workDone.set(0.0);
            totalWork.set(0.0);
            message.set("");
            value.set(null);
            exception.set(null);
        });
    }

    /// Stable reactive lifecycle state across restarts.
    public ReadableSignal<UITaskState> stateSignal() { return state; }

    /// Stable zero-boxing running flag across restarts.
    public ReadableBooleanSignal runningSignal() { return running; }

    /// Stable normalized progress across restarts.
    public ReadableDoubleSignal progressSignal() { return progress; }

    /// Stable completed work amount across restarts.
    public ReadableDoubleSignal workDoneSignal() { return workDone; }

    /// Stable total work amount across restarts.
    public ReadableDoubleSignal totalWorkSignal() { return totalWork; }

    /// Stable status message across restarts.
    public ReadableSignal<String> messageSignal() { return message; }

    /// Stable latest result across restarts.
    public ReadableSignal<@Nullable T> valueSignal() { return value; }

    /// Stable latest failure cause across restarts.
    public ReadableSignal<@Nullable Throwable> exceptionSignal() { return exception; }
}
