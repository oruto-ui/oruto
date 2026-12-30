package org.glavo.oruto.base.reactive;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined boolean value.
@NotNullByDefault
public interface ReadableBooleanSignal {
    /// Subscribes the current computation and returns the latest value.
    boolean get();

    /// Returns the latest value without subscribing.
    boolean peek();

    /// Logical negation derived without boxing.
    default ReadableBooleanSignal not() {
        return new BooleanSignal.Derived(() -> !get());
    }

    /// Short-circuiting logical conjunction; skips reading and subscribing to {@code other} when {@code this} is {@code false}.
    default ReadableBooleanSignal and(ReadableBooleanSignal other) {
        Objects.requireNonNull(other, "other");
        return new BooleanSignal.Derived(() -> get() && other.get());
    }

    /// Short-circuiting logical disjunction; skips reading and subscribing to {@code other} when {@code this} is {@code true}.
    default ReadableBooleanSignal or(ReadableBooleanSignal other) {
        Objects.requireNonNull(other, "other");
        return new BooleanSignal.Derived(() -> get() || other.get());
    }

    /// Maps primitive boolean values to a reference signal without intermediate boxing.
    default <R extends @Nullable Object> ReadableSignal<R> mapToObject(BooleanFunction<? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> mapper.apply(get()));
    }

    /// Lazily gates upstream subscription on {@code active}, sampling {@link #peek()} once on initial inactive pull.
    default ReadableBooleanSignal when(ReadableBooleanSignal active) {
        return new GatedSignals.Bool(this, active);
    }
}
