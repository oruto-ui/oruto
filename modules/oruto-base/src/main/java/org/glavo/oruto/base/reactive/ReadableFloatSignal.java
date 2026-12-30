package org.glavo.oruto.base.reactive;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined float value.
@NotNullByDefault
public interface ReadableFloatSignal {
    /// Subscribes the current computation and returns the latest value.
    float get();

    /// Returns the latest value without subscribing.
    float peek();

    /// Derived primitive mapping without boxing.
    default ReadableFloatSignal map(FloatUnaryOperator operator) {
        Objects.requireNonNull(operator, "operator");
        return new FloatSignal.Derived(() -> operator.applyAsFloat(get()));
    }

    /// Maps primitive float values to a reference signal without intermediate boxing.
    default <R extends @Nullable Object> ReadableSignal<R> mapToObject(FloatFunction<? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> mapper.apply(get()));
    }

    /// Lazily gates upstream subscription on {@code active}, sampling {@link #peek()} once on initial inactive pull.
    default ReadableFloatSignal when(ReadableBooleanSignal active) {
        return new GatedSignals.Float(this, active);
    }
}
