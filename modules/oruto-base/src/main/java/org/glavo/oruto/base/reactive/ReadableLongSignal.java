package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.LongFunction;
import java.util.function.LongUnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined long value.
@NotNullByDefault
public interface ReadableLongSignal {
    /// Subscribes the current computation and returns the latest value.
    long get();

    /// Returns the latest value without subscribing.
    long peek();

    /// Derived primitive mapping without boxing.
    default ReadableLongSignal map(LongUnaryOperator operator) {
        Objects.requireNonNull(operator, "operator");
        return new LongSignal.Derived(() -> operator.applyAsLong(get()));
    }

    /// Maps primitive long values to a reference signal without intermediate boxing.
    default <R extends @Nullable Object> ReadableSignal<R> mapToObject(LongFunction<? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> mapper.apply(get()));
    }

    /// Lazily gates upstream subscription on {@code active}, sampling {@link #peek()} once on initial inactive pull.
    default ReadableLongSignal when(ReadableBooleanSignal active) {
        return new GatedSignals.Long(this, active);
    }
}
