package org.glavo.oruto.core.dnd;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable typed map exchanged between a drag source and drop targets without reflection.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DragPayload {
    /// Shared empty payload instance.
    public static final DragPayload EMPTY = new DragPayload(Map.of());

    /// Immutable identity-keyed entries.
    private final @Unmodifiable Map<DragDataKey<?>, Object> entries;

    /// Stores a frozen snapshot of payload entries.
    private DragPayload(@Unmodifiable Map<DragDataKey<?>, Object> entries) {
        this.entries = entries;
    }

    /// Creates a payload containing a single typed value.
    public static <T> DragPayload of(DragDataKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return new DragPayload(Map.of(key, value));
    }

    /// Starts building a multi-entry immutable payload.
    public static Builder builder() {
        return new Builder();
    }

    /// Looks up a typed entry by identity key, or returns {@code null} if absent.
    @SuppressWarnings("unchecked")
    public <T> @Nullable T get(DragDataKey<T> key) {
        Objects.requireNonNull(key, "key");
        return (T) entries.get(key);
    }

    /// Returns whether this payload carries a value for the given key.
    public boolean contains(DragDataKey<?> key) {
        Objects.requireNonNull(key, "key");
        return entries.containsKey(key);
    }

    /// Returns the immutable set of keys present in this payload.
    public @Unmodifiable Set<DragDataKey<?>> keys() {
        return entries.keySet();
    }

    /// Returns whether this payload contains no entries.
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /// Mutable builder producing an immutable {@link DragPayload}.
    @NotNullByDefault
    public static final class Builder {
        /// Staged entries keyed by token identity.
        private final Map<DragDataKey<?>, Object> values = new IdentityHashMap<>();

        /// Starts with an empty entry set.
        private Builder() {}

        /// Associates a non-null value with the supplied key.
        public <T> Builder put(DragDataKey<T> key, T value) {
            values.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
            return this;
        }

        /// Freezes staged entries into an immutable payload.
        public DragPayload build() {
            return values.isEmpty() ? EMPTY : new DragPayload(Map.copyOf(values));
        }
    }
}
