package org.glavo.oruto.widgets;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.DeadlineHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Strongly typed reactive state, dirty tracking, and sync/async validation for a single form field.
@NotNullByDefault
public final class FormFieldState<T> {
    /// Owning form transaction state.
    private final FormState owner;
    /// Stable field identifier.
    private final String name;
    /// Equality comparator determining dirty status.
    private final BiPredicate<T, T> equality;
    /// Live uncommitted value.
    private final Signal<T> value;
    /// Committed baseline value restored on {@link FormState#rollback()}.
    private final Signal<T> initialValue;
    /// Derived dirty flag (`!equality.test(value, initialValue)`).
    private final ReadableBooleanSignal dirty;
    /// Whether the user has blurred/interacted with this field or explicit validation ran.
    private final BooleanSignal touched = Signal.ofBoolean(false);
    /// Aggregate validation status.
    private final Signal<FieldValidationStatus> status = Signal.of(FieldValidationStatus.VALID);
    /// Ordered list of active sync, cross-field, and async error messages.
    private final Signal<@Unmodifiable List<String>> errors = Signal.of(List.of());
    /// First active error message, or {@code null} when valid (directly bindable to {@code FormField.error}).
    private final ReadableSignal<@Nullable String> firstError =
            errors.map(list -> list.isEmpty() ? null : list.getFirst());

    /// Registered synchronous field validators in declaration order.
    private final ArrayList<FieldValidator<T>> syncValidators = new ArrayList<>();
    /// Optional asynchronous validator.
    private @Nullable AsyncFieldValidator<T> asyncValidator;
    /// Optional debounce delay applied before invoking {@link #asyncValidator}.
    private Duration asyncDebounce = Duration.ZERO;
    /// When reactive validation executes.
    private ValidationTrigger trigger = ValidationTrigger.ON_CHANGE;

    /// Active synchronous field errors.
    private @Unmodifiable List<String> syncErrors = List.of();
    /// Active cross-field errors assigned by {@link FormValidator}s.
    private @Unmodifiable List<String> crossFieldErrors = List.of();
    /// Active asynchronous validation error, if any.
    private @Nullable String asyncError;
    /// True while debouncing or awaiting an async validator result.
    private boolean asyncPending;
    /// Monotonic generation guarding against out-of-order async completion overwrites.
    private long asyncGeneration;
    /// Cancellation source for the active async validation call.
    private @Nullable CancellationSource activeCancel;
    /// Active debounce deadline handle scheduled on the attached runtime.
    private @Nullable DeadlineHandle pendingDebounce;
    /// Future tracking the currently active async check (if any).
    private @Nullable CompletableFuture<Boolean> activeAsyncFuture;
    /// Whether {@link #lastAsyncValidatedValue} holds a completed async validation result.
    private boolean hasLastAsyncValue;
    /// Last value whose async validation finished without cancellation.
    private @Nullable T lastAsyncValidatedValue;

    /// Creates a field owned by {@code owner}.
    FormFieldState(FormState owner, String name, T initialValue, BiPredicate<T, T> equality) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.name = Objects.requireNonNull(name, "name");
        this.equality = Objects.requireNonNull(equality, "equality");
        this.value = Signal.of(initialValue);
        this.initialValue = Signal.of(initialValue);
        this.dirty = Signal.computedBoolean(() -> !this.equality.test(this.value.get(), this.initialValue.get()));
        owner.internalScope().watch(this.value, (_, _) -> onValueChanged(), WatchOptions.DEFAULT);
    }

    /// Stable identifier of this field.
    public String name() {
        return name;
    }

    /// Writable live value signal.
    public Signal<T> value() {
        return value;
    }

    /// Read-only committed baseline value signal.
    public ReadableSignal<T> initialValue() {
        return initialValue;
    }

    /// Derived flag reporting whether the current value differs from {@link #initialValue()}.
    public ReadableBooleanSignal dirty() {
        return dirty;
    }

    /// Whether the field has been blurred, touched, or explicitly validated.
    public ReadableBooleanSignal touched() {
        return touched;
    }

    /// Reactive validation status (`VALID`, `INVALID`, or `PENDING`).
    public ReadableSignal<FieldValidationStatus> status() {
        return status;
    }

    /// Ordered list of all active errors for this field.
    public ReadableSignal<@Unmodifiable List<String>> errors() {
        return errors;
    }

    /// First active error message, or {@code null} when valid.
    public ReadableSignal<@Nullable String> firstError() {
        return firstError;
    }

    /// Appends a synchronous field validator.
    public FormFieldState<T> validator(FieldValidator<T> validator) {
        syncValidators.add(Objects.requireNonNull(validator, "validator"));
        return this;
    }

    /// Installs an asynchronous validator without debounce delay.
    public FormFieldState<T> asyncValidator(@Nullable AsyncFieldValidator<T> validator) {
        return asyncValidator(Duration.ZERO, validator);
    }

    /// Installs an asynchronous validator with an optional non-negative debounce delay.
    public FormFieldState<T> asyncValidator(Duration debounce, @Nullable AsyncFieldValidator<T> validator) {
        Objects.requireNonNull(debounce, "debounce");
        if (debounce.isNegative()) throw new IllegalArgumentException("debounce must be non-negative");
        cancelAsync();
        this.asyncDebounce = debounce;
        this.asyncValidator = validator;
        recomputeStatusAndErrors();
        return this;
    }

    /// Sets the reactive validation trigger mode (defaults to {@link ValidationTrigger#ON_CHANGE}).
    public FormFieldState<T> trigger(ValidationTrigger trigger) {
        this.trigger = Objects.requireNonNull(trigger, "trigger");
        return this;
    }

    /// Returns the configured validation trigger mode.
    public ValidationTrigger trigger() {
        return trigger;
    }

    /// Marks this field touched without triggering {@link ValidationTrigger#ON_BLUR} side effects.
    void setTouchedSilently() {
        touched.set(true);
    }

    /// Marks this field touched and validates immediately if configured with {@link ValidationTrigger#ON_BLUR}.
    public void markTouched() {
        boolean first = !touched.peek();
        touched.set(true);
        if (first && trigger == ValidationTrigger.ON_BLUR && !owner.isRestoring()) {
            Signal.batch(() -> {
                runSyncValidators();
                owner.runCrossFieldValidators();
                scheduleAsyncIfEligible();
            });
        }
    }

    /// Restores this field to its baseline value, cancelling async work and clearing errors and touched state.
    public void reset() {
        reset(initialValue.peek());
    }

    /// Rebases this field to {@code nextInitial}, clearing dirty, touched, and validation errors.
    public void reset(T nextInitial) {
        Signal.batch(() -> {
            cancelAsync();
            syncErrors = List.of();
            crossFieldErrors = List.of();
            owner.runWithRestoring(() -> {
                initialValue.set(nextInitial);
                value.set(nextInitial);
            });
            touched.set(false);
            recomputeStatusAndErrors();
        });
    }

    /// Promotes the current value to the new clean baseline without modifying {@link #value()}.
    public void commitBaseline() {
        initialValue.set(value.peek());
    }

    /// Restores {@link #value()} to {@link #initialValue()} without wildcard capture issues.
    void restoreBaseline() {
        value.set(initialValue.peek());
    }

    /// Returns whether an async validator is configured on this field.
    boolean hasAsyncValidator() {
        return asyncValidator != null;
    }

    /// Returns whether this field's cached async check still matches the current value.
    boolean hasCurrentAsyncResult() {
        return hasLastAsyncValue && !asyncPending && equality.test(lastAsyncValidatedValue, value.peek());
    }

    /// Returns whether the last completed async validation succeeded without error.
    boolean isLastAsyncValid() {
        return asyncError == null;
    }

    /// Runs all synchronous field validators and records {@link #syncErrors}.
    void runSyncValidators() {
        T current = value.peek();
        if (syncValidators.isEmpty()) {
            syncErrors = List.of();
            return;
        }
        @Nullable ArrayList<String> list = null;
        for (int i = 0; i < syncValidators.size(); i++) {
            @Nullable String err = syncValidators.get(i).validate(current);
            if (err != null && !err.isBlank()) {
                if (list == null) list = new ArrayList<>(2);
                list.add(err);
            }
        }
        syncErrors = list == null ? List.of() : List.copyOf(list);
    }

    /// Replaces active cross-field errors assigned by {@link FormValidator}s.
    void setCrossFieldErrors(@Unmodifiable List<String> next) {
        crossFieldErrors = next;
        recomputeStatusAndErrors();
    }

    /// Clears all error state without altering the field value.
    void clearErrorsAndTouched() {
        cancelAsync();
        syncErrors = List.of();
        crossFieldErrors = List.of();
        touched.set(false);
        recomputeStatusAndErrors();
    }

    /// Recomputes {@link #errors} and {@link #status} from the three independent error buckets.
    void recomputeStatusAndErrors() {
        int total = syncErrors.size() + crossFieldErrors.size() + (asyncError != null ? 1 : 0);
        if (total == 0) {
            errors.set(List.of());
            status.set(asyncPending ? FieldValidationStatus.PENDING : FieldValidationStatus.VALID);
            return;
        }
        var combined = new ArrayList<String>(total);
        combined.addAll(syncErrors);
        combined.addAll(crossFieldErrors);
        if (asyncError != null) combined.add(asyncError);
        errors.set(List.copyOf(combined));
        status.set(FieldValidationStatus.INVALID);
    }

    /// Handles value edits respecting trigger mode and superseding any prior async run.
    private void onValueChanged() {
        if (owner.isRestoring()) return;
        cancelAsync();
        boolean shouldValidate = trigger == ValidationTrigger.ON_CHANGE
                || (trigger == ValidationTrigger.ON_BLUR && touched.peek());
        if (shouldValidate) {
            Signal.batch(() -> {
                runSyncValidators();
                owner.runCrossFieldValidators();
                scheduleAsyncIfEligible();
            });
        } else {
            recomputeStatusAndErrors();
            if (touched.peek()) {
                owner.runCrossFieldValidators();
            }
        }
    }

    /// Schedules debounced or immediate async validation when sync and cross-field checks pass.
    void scheduleAsyncIfEligible() {
        if (asyncValidator == null || !syncErrors.isEmpty() || !crossFieldErrors.isEmpty()) {
            recomputeStatusAndErrors();
            return;
        }
        if (asyncDebounce.isZero()) {
            startAsyncCheckNow();
            return;
        }
        if (!owner.hasDeadlineScheduler()) {
            throw new IllegalStateException("Debounced async validator requires FormState.attach(scope, runtime) or bindTo(widget)");
        }
        cancelAsync();
        long gen = ++asyncGeneration;
        asyncPending = true;
        recomputeStatusAndErrors();
        pendingDebounce = owner.scheduleDebounce(asyncDebounce, () -> {
            if (owner.isDisposed() || gen != asyncGeneration) return;
            pendingDebounce = null;
            startAsyncCheckNow();
        });
    }

    /// Starts the async validator immediately, cancelling any pending debounce or stale in-flight request.
    CompletableFuture<Boolean> startAsyncCheckNow() {
        @Nullable AsyncFieldValidator<T> validator = asyncValidator;
        if (validator == null) {
            return CompletableFuture.completedFuture(syncErrors.isEmpty() && crossFieldErrors.isEmpty());
        }
        cancelAsync();
        long gen = ++asyncGeneration;
        var cancel = new CancellationSource();
        var outcome = new CompletableFuture<Boolean>();
        activeCancel = cancel;
        activeAsyncFuture = outcome;
        asyncPending = true;
        recomputeStatusAndErrors();

        T candidate = value.peek();
        CompletableFuture<@Nullable String> future;
        try {
            future = Objects.requireNonNull(validator.validate(candidate, cancel.token()), "async validator future");
        } catch (RuntimeException ex) {
            future = CompletableFuture.failedFuture(ex);
        }
        future.whenComplete((error, failure) -> owner.runOnUI(() -> {
            if (owner.isDisposed() || gen != asyncGeneration || cancel.isCancelled()) {
                outcome.complete(false);
                return;
            }
            activeCancel = null;
            activeAsyncFuture = null;
            asyncPending = false;
            hasLastAsyncValue = true;
            lastAsyncValidatedValue = candidate;
            if (failure != null) {
                @Nullable String msg = failure.getMessage();
                asyncError = (msg == null || msg.isBlank()) ? failure.getClass().getSimpleName() : msg;
            } else {
                asyncError = (error == null || error.isBlank()) ? null : error;
            }
            recomputeStatusAndErrors();
            outcome.complete(asyncError == null);
        }));
        return outcome;
    }

    /// Cancels any pending debounce timer or in-flight async validation run immediately.
    void cancelAsync() {
        asyncGeneration++;
        if (pendingDebounce != null) {
            var handle = pendingDebounce;
            pendingDebounce = null;
            handle.cancel();
        }
        if (activeCancel != null) {
            var cancel = activeCancel;
            activeCancel = null;
            cancel.cancel();
        }
        if (activeAsyncFuture != null) {
            var future = activeAsyncFuture;
            activeAsyncFuture = null;
            future.complete(false);
        }
        asyncPending = false;
        asyncError = null;
        hasLastAsyncValue = false;
        lastAsyncValidatedValue = null;
    }
}
