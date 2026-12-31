package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A writable reference value owned by its creating thread.
@NotNullByDefault
public final class Signal<T extends @Nullable Object> extends Node implements ReadableSignal<T> {
    /// Latest value, immediately visible within a batch.
    private T value;

    /// Optional diagnostic name, independent of source identity.
    private @Nullable String debugLabel;

    /// Creates a source without publishing a change.
    Signal(T initial) {
        value = initial;
    }

    /// Creates a writable reference source.
    public static <T extends @Nullable Object> Signal<T> of(T initial) {
        return new Signal<>(initial);
    }

    /// Creates a source whose diagnostic label is visible to the writer's observer.
    public static <T extends @Nullable Object> Signal<T> of(T initial, String debugLabel) {
        var signal = new Signal<T>(initial);
        signal.debugLabel = Objects.requireNonNull(debugLabel);
        return signal;
    }

    /// Optional diagnostic name.
    public @Nullable String debugLabel() {
        return debugLabel;
    }

    /// Lazily derives a reference value and suppresses equal results.
    public static <T extends @Nullable Object> ReadableSignal<T> computed(Supplier<T> supplier) {
        return new Signal.Derived<>(supplier);
    }

    /// Lazily derives a reference value, passing the last committed value (or {@code null} on the
    /// first evaluation) to {@code compute} and suppressing propagation when the result is equal.
    public static <T extends @Nullable Object> ReadableSignal<T> computedWithPrevious(
            UnaryOperator<@Nullable T> compute) {
        return new Signal.DerivedWithPrevious<>(null, compute);
    }

    /// Lazily derives a reference value, passing {@code initialPrevious} on the first evaluation
    /// and the last committed value thereafter, suppressing propagation when the result is equal.
    @SuppressWarnings("unchecked")
    public static <T extends @Nullable Object> ReadableSignal<T> computedWithPrevious(
            T initialPrevious, UnaryOperator<T> compute) {
        Objects.requireNonNull(compute, "compute");
        return new Signal.DerivedWithPrevious<>(initialPrevious, (UnaryOperator<@Nullable T>) compute);
    }

    /// Creates a writable int source.
    public static IntSignal ofInt(int initial) {
        return new IntSignal(initial);
    }

    /// Lazily derives an int value and suppresses equal results.
    public static ReadableIntSignal computedInt(IntSupplier supplier) {
        return new IntSignal.Derived(supplier);
    }

    /// Creates a writable long source.
    public static LongSignal ofLong(long initial) {
        return new LongSignal(initial);
    }

    /// Lazily derives a long value and suppresses equal results.
    public static ReadableLongSignal computedLong(LongSupplier supplier) {
        return new LongSignal.Derived(supplier);
    }

    /// Creates a writable float source.
    public static FloatSignal ofFloat(float initial) {
        return new FloatSignal(initial);
    }

    /// Lazily derives a float value and suppresses equal results.
    public static ReadableFloatSignal computedFloat(FloatSupplier supplier) {
        return new FloatSignal.Derived(supplier);
    }

    /// Creates a writable double source.
    public static DoubleSignal ofDouble(double initial) {
        return new DoubleSignal(initial);
    }

    /// Lazily derives a double value and suppresses equal results.
    public static ReadableDoubleSignal computedDouble(DoubleSupplier supplier) {
        return new DoubleSignal.Derived(supplier);
    }

    /// Creates a writable boolean source.
    public static BooleanSignal ofBoolean(boolean initial) {
        return new BooleanSignal(initial);
    }

    /// Lazily derives a boolean value and suppresses equal results.
    public static ReadableBooleanSignal computedBoolean(BooleanSupplier supplier) {
        return new BooleanSignal.Derived(supplier);
    }

    /// Defers effect scheduling to the outermost batch. Writes are never rolled back.
    public static void batch(Runnable body) {
        ReactiveContext.current().batch(body);
    }

    /// Reads without subscribing the caller. Nested computations still track their own inputs.
    public static <R extends @Nullable Object> R untracked(Supplier<R> body) {
        var context = ReactiveContext.current();
        @Nullable Computation previous = context.tracker;
        context.tracker = null;
        try {
            return body.get();
        } finally {
            context.tracker = previous;
        }
    }

    /// Executes without subscribing the caller.
    public static void untracked(Runnable body) {
        var context = ReactiveContext.current();
        @Nullable Computation previous = context.tracker;
        context.tracker = null;
        try {
            body.run();
        } finally {
            context.tracker = previous;
        }
    }

    /// Returns the current value and records this dependency.
    @Override
    public T get() {
        read(true);
        return value;
    }

    /// Reads without registering this dependency.
    @Override
    public T peek() {
        read(false);
        return value;
    }

    /// Publishes a change only for a distinct value.
    public void set(T next) {
        beforeWrite();
        publish(next);
    }

    /// Compares a candidate after its mutation policy has passed.
    private void publish(T next) {
        if (Objects.equals(value, next)) return;
        value = next;
        changed();
    }

    /// Applies an update without subscribing to this source.
    public void update(UnaryOperator<T> update) {
        beforeWrite();
        publish(update.apply(value));
    }

    /// Independently typed cache with no writable handle.
    @NotNullByDefault
    static final class Derived<T extends @Nullable Object> extends Computation implements ReadableSignal<T> {
        /// Tracked computation.
        private final Supplier<T> supplier;
        /// Valid after the first successful pull.
        private @Nullable T value;

        /// Captures the supplier without evaluating it.
        Derived(Supplier<T> supplier) {
            this.supplier = Objects.requireNonNull(supplier);
        }

        /// Updates the cache and reports a distinct result.
        @Override
        boolean evaluate() {
            T next = supplier.get();
            if (Objects.equals(value, next)) return false;
            value = next;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public T get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public T peek() {
            read(false);
            return value;
        }
    }

    /// Independently typed derived cache receiving its previous committed value on evaluation.
    @NotNullByDefault
    static final class DerivedWithPrevious<T extends @Nullable Object> extends Computation implements ReadableSignal<T> {
        /// Tracked derivation function receiving the previous committed value or seed.
        private final UnaryOperator<@Nullable T> compute;
        /// Seed value before the first commit, and the last committed result thereafter.
        private @Nullable T value;
        /// Whether at least one evaluation has committed successfully.
        private boolean initialized;

        /// Captures the derivation function and initial seed without evaluating it.
        DerivedWithPrevious(@Nullable T initialPrevious, UnaryOperator<@Nullable T> compute) {
            this.compute = Objects.requireNonNull(compute, "compute");
            this.value = initialPrevious;
        }

        /// Evaluates using the previous committed value and suppresses equal results after initialization.
        @Override
        boolean evaluate() {
            T next = compute.apply(value);
            if (initialized && Objects.equals(value, next)) return false;
            value = next;
            initialized = true;
            return true;
        }

        /// Pulls and subscribes.
        @Override
        public T get() {
            read(true);
            return value;
        }

        /// Pulls without subscribing the caller.
        @Override
        public T peek() {
            read(false);
            return value;
        }
    }
}
