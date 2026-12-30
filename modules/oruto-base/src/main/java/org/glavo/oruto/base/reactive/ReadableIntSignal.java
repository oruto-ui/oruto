package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined int value.
@NotNullByDefault
public interface ReadableIntSignal {
    /// Subscribes the current computation and returns the latest value.
    int get();

    /// Returns the latest value without subscribing.
    int peek();

    /// Derived primitive mapping without boxing.
    default ReadableIntSignal map(IntUnaryOperator operator) {
        Objects.requireNonNull(operator, "operator");
        return new IntSignal.Derived(() -> operator.applyAsInt(get()));
    }

    /// Maps primitive int values to a reference signal without intermediate boxing.
    default <R extends @Nullable Object> ReadableSignal<R> mapToObject(IntFunction<? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> mapper.apply(get()));
    }

    /// Lazily gates upstream subscription on {@code active}, sampling {@link #peek()} once on initial inactive pull.
    default ReadableIntSignal when(ReadableBooleanSignal active) {
        return new GatedSignals.Int(this, active);
    }
}
