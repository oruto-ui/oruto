package org.glavo.oruto.widgets;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiPredicate;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Transactional form-level state coordinating per-field dirty tracking, synchronous and cross-field
/// validation, debounced race-free asynchronous validation, and atomic commit/rollback.
@NotNullByDefault
public final class FormState implements EditableTransaction, AutoCloseable {
    /// Internal scope hosting field value watchers until closed or bound scope disposes.
    private final EffectScope internalScope = new EffectScope();
    /// Registered fields in declaration order.
    private final ArrayList<FormFieldState<?>> fields = new ArrayList<>();
    /// Registered cross-field validators.
    private final ArrayList<FormValidator> crossValidators = new ArrayList<>();
    /// Bumped whenever fields are added so aggregate computed signals track newly registered fields.
    private final Signal<Integer> fieldListVersion = Signal.of(0);
    /// Form-level cross-field errors not targeting a specific field.
    private final Signal<@Unmodifiable List<String>> formErrors = Signal.of(List.of());
    /// Aggregate count of dirty fields.
    private final ReadableIntSignal dirtyCount;
    /// Aggregate dirty flag.
    private final ReadableBooleanSignal dirty;
    /// True when no field has errors and {@link #formErrors} is empty.
    private final ReadableBooleanSignal valid;
    /// True when any field is debouncing or awaiting async validation.
    private final ReadableBooleanSignal validating;
    /// True when {@link #valid()} is true and {@link #validating()} is false.
    private final ReadableBooleanSignal canSubmit;
    /// Aggregated list of form-level and per-field errors.
    private final ReadableSignal<@Unmodifiable List<String>> allErrors;

    /// Optional attached UI runtime supplying monotonic debounce deadlines.
    private @Nullable DeadlineScheduler scheduler;
    /// Optional attached UI lifetime governing automatic cancellation on unmount/close.
    private @Nullable EffectScope attachedScope;
    /// Executor marshaling async validator completions back onto the UI writer thread.
    private Executor uiExecutor = Runnable::run;
    /// True while rollback/reset suppresses reactive ON_CHANGE validation.
    private boolean restoring;
    /// True after disposal or attached-scope teardown.
    private boolean disposed;

    /// Creates a detached form state suitable for unit tests and pre-mount configuration.
    private FormState() {
        this.dirtyCount = Signal.computedInt(() -> {
            fieldListVersion.get();
            int count = 0;
            for (int i = 0; i < fields.size(); i++) {
                if (fields.get(i).dirty().get()) count++;
            }
            return count;
        });
        this.dirty = Signal.computedBoolean(() -> dirtyCount.get() > 0);
        this.validating = Signal.computedBoolean(() -> {
            fieldListVersion.get();
            for (int i = 0; i < fields.size(); i++) {
                if (fields.get(i).status().get() == FieldValidationStatus.PENDING) return true;
            }
            return false;
        });
        this.valid = Signal.computedBoolean(() -> {
            fieldListVersion.get();
            if (!formErrors.get().isEmpty()) return false;
            for (int i = 0; i < fields.size(); i++) {
                if (fields.get(i).status().get() == FieldValidationStatus.INVALID) return false;
            }
            return true;
        });
        this.canSubmit = Signal.computedBoolean(() -> valid.get() && !validating.get());
        this.allErrors = Signal.computed(() -> {
            fieldListVersion.get();
            var list = new ArrayList<String>(formErrors.get());
            for (int i = 0; i < fields.size(); i++) {
                list.addAll(fields.get(i).errors().get());
            }
            return list.isEmpty() ? List.of() : List.copyOf(list);
        });
    }

    /// Creates a new form transaction state.
    public static FormState create() {
        return new FormState();
    }

    /// Creates a form transaction state attached to {@code scope} and {@code runtime}.
    public static FormState create(EffectScope scope, UIRuntime runtime) {
        return new FormState().attach(scope, runtime);
    }

    /// Attaches debounce scheduling, UI marshaling, and automatic cancellation to {@code scope} and {@code runtime}.
    public FormState attach(EffectScope scope, UIRuntime runtime) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(runtime, "runtime");
        Executor resolved = Runnable::run;
        @Nullable Widget root = runtime.root();
        if (root != null) {
            Environment env = root.environment();
            @Nullable TaskDispatchers dispatchers = env.get(TaskDispatchers.KEY);
            if (env.containsLocal(Environment.UI_EXECUTOR)) {
                resolved = env.get(Environment.UI_EXECUTOR);
            } else if (dispatchers != null) {
                resolved = dispatchers.uiDispatcher()::accept;
            }
        }
        return attach(scope, runtime.deadlines(), resolved);
    }

    /// Attaches explicit deadline scheduler, UI executor, and disposal scope.
    public FormState attach(EffectScope scope, DeadlineScheduler scheduler, Executor uiExecutor) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(uiExecutor, "uiExecutor");
        if (scope.isDisposed()) {
            throw new IllegalStateException("EffectScope is disposed");
        }
        this.attachedScope = scope;
        this.scheduler = scheduler;
        this.uiExecutor = uiExecutor;
        scope.onDispose(this::close);
        return this;
    }

    /// Binds debounce scheduling, UI marshaling, and disposal to {@code widget}'s active lifetime.
    public FormState bindTo(Widget widget) {
        Objects.requireNonNull(widget, "widget");
        widget.whenActive(scope -> {
            Environment env = widget.environment();
            @Nullable TaskDispatchers dispatchers = env.get(TaskDispatchers.KEY);
            Executor executor = env.containsLocal(Environment.UI_EXECUTOR)
                    ? env.get(Environment.UI_EXECUTOR)
                    : (dispatchers != null ? dispatchers.uiDispatcher()::accept : Runnable::run);
            this.attachedScope = scope;
            this.scheduler = widget.runtime().deadlines();
            this.uiExecutor = executor;
            scope.onDispose(this::cancelAllAsync);
        });
        return this;
    }

    /// Registers a typed field with {@link Objects#equals} dirty comparison.
    public <T> FormFieldState<T> field(String name, T initialValue) {
        return field(name, initialValue, Objects::equals);
    }

    /// Registers a typed field with an explicit equality predicate.
    public <T> FormFieldState<T> field(String name, T initialValue, BiPredicate<T, T> equality) {
        var field = new FormFieldState<>(this, name, initialValue, equality);
        fields.add(field);
        fieldListVersion.set(fieldListVersion.peek() + 1);
        return field;
    }

    /// Convenience helper registering a string field.
    public FormFieldState<String> textField(String name, String initialValue) {
        return field(name, initialValue);
    }

    /// Registers a cross-field validator.
    public FormState validator(FormValidator crossFieldValidator) {
        crossValidators.add(Objects.requireNonNull(crossFieldValidator, "crossFieldValidator"));
        return this;
    }

    /// Reactive dirty flag across all registered fields.
    @Override
    public ReadableBooleanSignal dirty() {
        return dirty;
    }

    /// Reactive count of dirty fields.
    public ReadableIntSignal dirtyCount() {
        return dirtyCount;
    }

    /// Reactive validity flag (true when no sync, cross-field, or async errors are active).
    public ReadableBooleanSignal valid() {
        return valid;
    }

    /// Reactive flag indicating whether any field is debouncing or awaiting async validation.
    public ReadableBooleanSignal validating() {
        return validating;
    }

    /// Reactive flag equal to {@code valid && !validating}.
    public ReadableBooleanSignal canSubmit() {
        return canSubmit;
    }

    /// Form-level errors not targeting a specific field.
    public ReadableSignal<@Unmodifiable List<String>> formErrors() {
        return formErrors;
    }

    /// Combined form-level and per-field errors.
    public ReadableSignal<@Unmodifiable List<String>> allErrors() {
        return allErrors;
    }

    /// Marks all fields touched and executes all synchronous field and cross-field validators.
    /// Returns {@code true} iff no synchronous, cross-field, or confirmed async errors exist.
    public boolean validateSync() {
        Signal.batch(() -> {
            for (int i = 0; i < fields.size(); i++) {
                var f = fields.get(i);
                f.setTouchedSilently();
                f.runSyncValidators();
            }
            runCrossFieldValidators();
            for (int i = 0; i < fields.size(); i++) {
                fields.get(i).recomputeStatusAndErrors();
            }
        });
        return valid.peek();
    }

    /// Executes synchronous validation and awaits any pending asynchronous field validators.
    /// Resolves to {@code true} iff all checks succeed without superseding edits or rollback.
    public CompletableFuture<Boolean> validateAsync() {
        if (!validateSync()) {
            return CompletableFuture.completedFuture(false);
        }
        var pending = new ArrayList<CompletableFuture<Boolean>>();
        for (int i = 0; i < fields.size(); i++) {
            var f = fields.get(i);
            if (!f.hasAsyncValidator()) continue;
            if (f.hasCurrentAsyncResult()) {
                if (!f.isLastAsyncValid()) return CompletableFuture.completedFuture(false);
                continue;
            }
            pending.add(f.startAsyncCheckNow());
        }
        if (pending.isEmpty()) {
            return CompletableFuture.completedFuture(valid.peek() && !validating.peek());
        }
        return CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new))
                .thenApply(_ -> {
                    if (disposed || !valid.peek() || validating.peek()) return false;
                    for (int i = 0; i < pending.size(); i++) {
                        if (!pending.get(i).getNow(false)) return false;
                    }
                    return true;
                });
    }

    /// Validates synchronously and commits baselines atomically when valid and not awaiting async checks.
    public boolean commit() {
        if (!validateSync() || validating.peek()) {
            return false;
        }
        markClean();
        return true;
    }

    /// Awaits full sync + async validation and commits baselines atomically on the UI thread if valid.
    public CompletableFuture<Boolean> commitAsync() {
        return validateAsync().thenApply(ok -> ok && !disposed && commit());
    }

    /// Cancels pending async work, restores every field to its baseline, and clears errors and touched flags.
    public void rollback() {
        Signal.batch(() -> {
            restoring = true;
            try {
                formErrors.set(List.of());
                for (int i = 0; i < fields.size(); i++) {
                    var f = fields.get(i);
                    f.clearErrorsAndTouched();
                    f.restoreBaseline();
                }
            } finally {
                restoring = false;
            }
        });
    }

    /// Promotes every field's current value to the new clean baseline without altering field values.
    public void markClean() {
        Signal.batch(() -> {
            for (int i = 0; i < fields.size(); i++) {
                fields.get(i).commitBaseline();
            }
        });
    }

    @Override
    public void beginEdit() {
        // Current initialValue baselines already define the rollback snapshot.
    }

    @Override
    public boolean commitEdit() {
        return commit();
    }

    @Override
    public void cancelEdit() {
        rollback();
    }

    /// Cancels all pending debounces and in-flight async checks and disposes internal watchers.
    @Override
    public void close() {
        if (disposed) return;
        disposed = true;
        cancelAllAsync();
        internalScope.close();
    }

    /// Cancels all pending debounces and in-flight async checks without disposing field watchers.
    void cancelAllAsync() {
        for (int i = 0; i < fields.size(); i++) {
            fields.get(i).cancelAsync();
        }
    }

    /// Re-evaluates all registered cross-field validators inside a single batch.
    void runCrossFieldValidators() {
        var ctx = new FormValidationContext();
        for (int i = 0; i < crossValidators.size(); i++) {
            crossValidators.get(i).validate(ctx);
        }
        formErrors.set(ctx.formErrors.isEmpty() ? List.of() : List.copyOf(ctx.formErrors));
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            @Nullable var errs = ctx.fieldErrors.get(field);
            field.setCrossFieldErrors(errs == null || errs.isEmpty() ? List.of() : List.copyOf(errs));
        }
    }

    /// Executes {@code action} with ON_CHANGE validation temporarily suppressed.
    void runWithRestoring(Runnable action) {
        boolean prev = restoring;
        restoring = true;
        try {
            action.run();
        } finally {
            restoring = prev;
        }
    }

    /// Returns the internal scope owning field watchers.
    EffectScope internalScope() {
        return internalScope;
    }

    /// Whether rollback or reset is currently suppressing reactive validation.
    boolean isRestoring() {
        return restoring;
    }

    /// Whether this form has been disposed.
    boolean isDisposed() {
        return disposed;
    }

    /// Whether a deadline scheduler is attached for debounced async validation.
    boolean hasDeadlineScheduler() {
        return scheduler != null;
    }

    /// Schedules a debounce timer on the attached deadline scheduler and scope.
    DeadlineHandle scheduleDebounce(Duration delay, Runnable action) {
        var sched = Objects.requireNonNull(scheduler, "scheduler");
        var scope = attachedScope != null && !attachedScope.isDisposed() ? attachedScope : internalScope;
        return sched.scheduleAfter(scope, delay, action);
    }

    /// Marshals an async validator result back onto the UI writer thread.
    void runOnUI(Runnable action) {
        uiExecutor.execute(action);
    }
}
