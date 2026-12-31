package org.glavo.oruto.core.focus;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable snapshot of typed contextual values collected along the active focus chain.
@NotNullByDefault
public final class FocusedValues {
    /// Shared empty snapshot when no focused values are active.
    public static final FocusedValues EMPTY = new FocusedValues(Map.of());
    /// Merged contextual gamepad hints collected along the focus chain (innermost wins per trigger).
    public static final FocusedValueKey<@Unmodifiable List<GamepadHint>> GAMEPAD_HINTS =
            FocusedValueKey.of("oruto.gamepadHints");

    /// Identity-keyed immutable map of resolved values.
    private final @Unmodifiable Map<FocusedValueKey<?>, Object> values;

    /// Stores a frozen snapshot of the resolved bindings.
    private FocusedValues(@Unmodifiable Map<FocusedValueKey<?>, Object> values) {
        this.values = values;
    }

    /// Creates an immutable snapshot from a map, returning {@link #EMPTY} when empty.
    static FocusedValues snapshot(Map<FocusedValueKey<?>, Object> source) {
        if (source.isEmpty()) return EMPTY;
        var copy = new IdentityHashMap<FocusedValueKey<?>, Object>(source.size());
        copy.putAll(source);
        return new FocusedValues(Collections.unmodifiableMap(copy));
    }

    /// Returns the resolved value for {@code key}, or {@code null} when absent.
    @SuppressWarnings("unchecked")
    public <T> @Nullable T get(FocusedValueKey<T> key) {
        Objects.requireNonNull(key, "key");
        return (T) values.get(key);
    }

    /// Reports whether {@code key} has a binding in this snapshot.
    public boolean contains(FocusedValueKey<?> key) {
        Objects.requireNonNull(key, "key");
        return values.containsKey(key);
    }

    /// Reports whether this snapshot contains no bindings.
    public boolean isEmpty() {
        return values.isEmpty();
    }

    /// Compares resolved key-value bindings by key identity and value equality.
    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) return true;
        if (!(other instanceof FocusedValues that)) return false;
        if (values.size() != that.values.size()) return false;
        for (var entry : values.entrySet()) {
            if (!Objects.equals(entry.getValue(), that.values.get(entry.getKey()))) return false;
        }
        return true;
    }

    /// Hashes resolved key-value bindings consistently with {@link #equals(Object)}.
    @Override
    public int hashCode() {
        int hash = 0;
        for (var entry : values.entrySet()) {
            hash += System.identityHashCode(entry.getKey()) ^ Objects.hashCode(entry.getValue());
        }
        return hash;
    }

    /// Returns a readable summary of the active bindings.
    @Override
    public String toString() {
        return values.isEmpty() ? "FocusedValues{}" : "FocusedValues" + values;
    }
}
