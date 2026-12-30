package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.DoubleFunction;
import java.util.function.DoubleUnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined double value.
@NotNullByDefault
public interface ReadableDoubleSignal {
    /// Subscribes the current computation and returns the latest value.
    double get();

    /// Returns the latest value without subscribing.
    double peek();

    /// Derived primitive mapping without boxing.
    default ReadableDoubleSignal map(DoubleUnaryOperator operator) {
        Objects.requireNonNull(operator, "operator");
        return new DoubleSignal.Derived(() -> operator.applyAsDouble(get()));
    }

    /// Maps primitive double values to a reference signal without intermediate boxing.
    default <R extends @Nullable Object> ReadableSignal<R> mapToObject(DoubleFunction<? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> mapper.apply(get()));
    }

    /// Lazily gates upstream subscription on {@code active}, sampling {@link #peek()} once on initial inactive pull.
    default ReadableDoubleSignal when(ReadableBooleanSignal active) {
        return new GatedSignals.Double(this, active);
    }
}
