package org.glavo.oruto.core;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Persistent component state, independent of a mount's subscriptions.
@SuppressWarnings("exports")
@NotNullByDefault
public final class StateOwner {
    /// Process-local identity sequence.
    private static final AtomicLong NEXT = new AtomicLong();
    /// State is confined to its creating writer.
    private final Thread writer = Thread.currentThread();
    /// Stable identity across compatible remounts.
    private final StateOwnerId id = new StateOwnerId(NEXT.incrementAndGet());
    /// A key must retain its type across builds.
    private @Nullable Map<String, Object> state;

    /// Starts with no saved values.
    public StateOwner() {}

    /// Persistent identity.
    public StateOwnerId id() {
        return id;
    }

    /// Drops keys first introduced by a failing build, preserving previously committed values.
    public void initialize(Runnable build) {
        if (Thread.currentThread() != writer) throw new IllegalStateException("Wrong state writer");
        var existing = state == null || state.isEmpty() ? java.util.Set.<String>of() : java.util.Set.copyOf(state.keySet());
        try {
            build.run();
        } catch (RuntimeException | Error failure) {
            if (state != null) state.keySet().retainAll(existing);
            throw failure;
        }
    }

    /// Initializes a key once. Reuse the same type for each key.
    @SuppressWarnings("unchecked")
    public <T> T state(String key, Supplier<T> initializer) {
        if (Thread.currentThread() != writer) throw new IllegalStateException("Wrong state writer");
        Objects.requireNonNull(key);
        @Nullable Object value = state == null ? null : state.get(key);
        if (value == null) {
            value = Objects.requireNonNull(initializer.get());
            if (state == null) state = new HashMap<>();
            state.put(key, value);
        }
        return (T) value;
    }

    /// Returns a persistent integer source.
    public IntSignal intState(String key, int initialValue) {
        return state(key, () -> Signal.ofInt(initialValue));
    }
}
