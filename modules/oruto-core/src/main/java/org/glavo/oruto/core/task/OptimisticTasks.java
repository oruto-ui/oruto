package org.glavo.oruto.core.task;

import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.OptimisticSignal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.UIRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Bridges {@link OptimisticSignal} overlays with {@link UITask} execution for atomic commit and rollback.
@NotNullByDefault
public final class OptimisticTasks {
    /// Static helper namespace only.
    private OptimisticTasks() {}

    /// Applies {@code optimisticPatch}, runs {@code body} off-thread, commits atomically on success,
    /// and rolls back automatically on failure, cancellation, or scope disposal.
    public static <T extends @Nullable Object, R extends @Nullable Object> UITask<R> run(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITaskBody<R> body,
            @Nullable Consumer<? super R> onSuccess
    ) {
        return run(runtime, scope, dispatchers, target, optimisticPatch, body,
                onSuccess, null, dispatchers.defaultProgressPolicy(), true);
    }

    /// Applies {@code optimisticPatch}, runs {@code body} off-thread, commits atomically on success,
    /// and rolls back automatically on failure, cancellation, or scope disposal with an optional failure hook.
    public static <T extends @Nullable Object, R extends @Nullable Object> UITask<R> run(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITaskBody<R> body,
            @Nullable Consumer<? super R> onSuccess,
            @Nullable Consumer<Throwable> onFailure
    ) {
        return run(runtime, scope, dispatchers, target, optimisticPatch, body,
                onSuccess, onFailure, dispatchers.defaultProgressPolicy(), true);
    }

    /// Applies {@code optimisticPatch}, runs {@code body} with explicit delivery and interruption policies,
    /// commits atomically on success, and rolls back automatically on failure, cancellation, or scope disposal.
    public static <T extends @Nullable Object, R extends @Nullable Object> UITask<R> run(
            UIRuntime runtime,
            EffectScope scope,
            TaskDispatchers dispatchers,
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITaskBody<R> body,
            @Nullable Consumer<? super R> onSuccess,
            @Nullable Consumer<Throwable> onFailure,
            ProgressDeliveryPolicy policy,
            boolean interruptOnCancel
    ) {
        Objects.requireNonNull(runtime, "runtime");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(dispatchers, "dispatchers");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(optimisticPatch, "optimisticPatch");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(policy, "policy");
        if (scope.isDisposed()) {
            throw new IllegalStateException("Effect scope is disposed");
        }
        Subscription patch = target.apply(scope, optimisticPatch);
        UITask<R> task;
        try {
            task = UITask.start(runtime, scope, dispatchers, body, policy, interruptOnCancel);
        } catch (RuntimeException | Error failure) {
            patch.unsubscribe();
            throw failure;
        }
        wireCompletion(scope, target, patch, task, onSuccess, onFailure);
        return task;
    }

    /// Attaches an optimistic overlay to an already-started {@link UITask}.
    /// If {@code task} has already settled, handles its outcome immediately without leaving a lingering patch.
    public static <T extends @Nullable Object, R extends @Nullable Object> Subscription attach(
            EffectScope scope,
            OptimisticSignal<T> target,
            UnaryOperator<T> optimisticPatch,
            UITask<R> task,
            @Nullable Consumer<? super R> onSuccess,
            @Nullable Consumer<Throwable> onFailure
    ) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(optimisticPatch, "optimisticPatch");
        Objects.requireNonNull(task, "task");

        UITaskState currentState = task.stateSignal().peek();
        if (currentState.isTerminal()) {
            if (!scope.isDisposed()) {
                if (currentState == UITaskState.SUCCEEDED && onSuccess != null) {
                    onSuccess.accept(task.valueSignal().peek());
                } else if (currentState == UITaskState.FAILED && onFailure != null) {
                    @Nullable Throwable cause = task.exceptionSignal().peek();
                    cause = unwrapCompletion(cause != null ? cause : new IllegalStateException("Task failed"));
                    onFailure.accept(cause);
                }
            }
            return Subscription.EMPTY;
        }

        if (scope.isDisposed()) {
            throw new IllegalStateException("Effect scope is disposed");
        }
        Subscription patch = target.apply(scope, optimisticPatch);
        wireCompletion(scope, target, patch, task, onSuccess, onFailure);
        return patch;
    }

    /// Wires atomic commit on success and rollback on failure/cancellation onto {@code task.completion()}.
    private static <T extends @Nullable Object, R extends @Nullable Object> void wireCompletion(
            EffectScope scope,
            OptimisticSignal<T> target,
            Subscription patch,
            UITask<R> task,
            @Nullable Consumer<? super R> onSuccess,
            @Nullable Consumer<Throwable> onFailure
    ) {
        task.completion().whenComplete((result, error) -> {
            if (error == null) {
                if (scope.isDisposed()) {
                    patch.unsubscribe();
                } else if (onSuccess != null) {
                    target.commit(patch, () -> onSuccess.accept(result));
                } else {
                    patch.unsubscribe();
                }
            } else {
                patch.unsubscribe();
                if (!scope.isDisposed()
                        && task.stateSignal().peek() == UITaskState.FAILED
                        && onFailure != null) {
                    @Nullable Throwable cause = task.exceptionSignal().peek();
                    onFailure.accept(unwrapCompletion(cause != null ? cause : error));
                }
            }
        });
    }

    /// Unwraps {@link CompletionException} layers so callers receive the underlying root cause.
    private static Throwable unwrapCompletion(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException ce && ce.getCause() != null) {
            cause = ce.getCause();
        }
        return cause;
    }
}
