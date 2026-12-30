package org.glavo.oruto.base.reactive;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Read access to a thread-confined reference value.
@NotNullByDefault
public interface ReadableSignal<T extends @Nullable Object> {
    /// Subscribes the current computation and returns the latest value.
    T get();

    /// Returns the latest value without subscribing.
    T peek();

    /// Null-safe derived mapping; returns {@code null} without invoking {@code mapper} when upstream is {@code null}.
    default <R extends @Nullable Object> ReadableSignal<@Nullable R> map(
            Function<? super @NotNull T, ? extends R> mapper
    ) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> {
            T current = get();
            return current == null ? null : mapper.apply(current);
        });
    }

    /// Null-safe derived flattening; returns {@code null} without subscribing to any inner signal when upstream is {@code null}.
    default <R extends @Nullable Object> ReadableSignal<@Nullable R> flatMap(
            Function<? super @NotNull T, ? extends @Nullable ReadableSignal<R>> mapper
    ) {
        Objects.requireNonNull(mapper, "mapper");
        return new Signal.Derived<>(() -> {
            T current = get();
            if (current == null) return null;
            @Nullable ReadableSignal<R> inner = mapper.apply(current);
            return inner == null ? null : inner.get();
        });
    }

    /// Returns {@code fallback} whenever the upstream value is {@code null}.
    default ReadableSignal<T> orElse(T fallback) {
        return new Signal.Derived<>(() -> {
            T current = get();
            return current != null ? current : fallback;
        });
    }

    /// Evaluates {@code fallback} lazily whenever the upstream value is {@code null}.
    default ReadableSignal<T> orElseGet(Supplier<? extends T> fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return new Signal.Derived<>(() -> {
            T current = get();
            return current != null ? current : fallback.get();
        });
    }

    /// Lazily gates upstream subscription on {@code active}.
    /// When {@code active} is {@code false}, upstream edges are disconnected in {@link Computation#collect()}.
    /// On an initial inactive pull, {@link #peek()} is sampled once untracked.
    default ReadableSignal<T> when(ReadableBooleanSignal active) {
        return new GatedSignals.Ref<>(this, active);
    }

    /// Projects non-null values to a primitive boolean signal, returning {@code false} when upstream is {@code null}.
    default ReadableBooleanSignal mapToBoolean(Predicate<? super @NotNull T> predicate) {
        return mapToBoolean(predicate, false);
    }

    /// Projects non-null values to a primitive boolean signal, returning {@code nullDefault} when upstream is {@code null}.
    default ReadableBooleanSignal mapToBoolean(Predicate<? super @NotNull T> predicate, boolean nullDefault) {
        Objects.requireNonNull(predicate, "predicate");
        return new BooleanSignal.Derived(() -> {
            T current = get();
            return current == null ? nullDefault : predicate.test(current);
        });
    }

    /// Projects non-null values to a primitive int signal, returning {@code nullDefault} when upstream is {@code null}.
    default ReadableIntSignal mapToInt(ToIntFunction<? super @NotNull T> mapper, int nullDefault) {
        Objects.requireNonNull(mapper, "mapper");
        return new IntSignal.Derived(() -> {
            T current = get();
            return current == null ? nullDefault : mapper.applyAsInt(current);
        });
    }

    /// Projects non-null values to a primitive long signal, returning {@code nullDefault} when upstream is {@code null}.
    default ReadableLongSignal mapToLong(ToLongFunction<? super @NotNull T> mapper, long nullDefault) {
        Objects.requireNonNull(mapper, "mapper");
        return new LongSignal.Derived(() -> {
            T current = get();
            return current == null ? nullDefault : mapper.applyAsLong(current);
        });
    }

    /// Projects non-null values to a primitive float signal, returning {@code nullDefault} when upstream is {@code null}.
    default ReadableFloatSignal mapToFloat(ToFloatFunction<? super @NotNull T> mapper, float nullDefault) {
        Objects.requireNonNull(mapper, "mapper");
        return new FloatSignal.Derived(() -> {
            T current = get();
            return current == null ? nullDefault : mapper.applyAsFloat(current);
        });
    }

    /// Projects non-null values to a primitive double signal, returning {@code nullDefault} when upstream is {@code null}.
    default ReadableDoubleSignal mapToDouble(ToDoubleFunction<? super @NotNull T> mapper, double nullDefault) {
        Objects.requireNonNull(mapper, "mapper");
        return new DoubleSignal.Derived(() -> {
            T current = get();
            return current == null ? nullDefault : mapper.applyAsDouble(current);
        });
    }
}
