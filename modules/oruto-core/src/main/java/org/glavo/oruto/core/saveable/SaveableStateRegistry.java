package org.glavo.oruto.core.saveable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Writer-thread-confined registry capturing and restoring compact immutable snapshots for a single UI scope.
///
/// Providers are queried only when {@link #performSave()} is invoked, adding zero per-frame or reactive overhead.
@NotNullByDefault
public final class SaveableStateRegistry {
    /// Thread that owns this registry instance.
    private final Thread writer = Thread.currentThread();
    /// Pending restored values waiting for single-use consumption.
    private final Map<String, Object> restored;
    /// Active value providers keyed by explicit non-empty saveable key.
    private final Map<String, Supplier<@Nullable Object>> providers = new LinkedHashMap<>();

    /// Initializes the registry with optional previously saved values.
    private SaveableStateRegistry(@Nullable Map<String, Object> initialValues) {
        if (initialValues == null || initialValues.isEmpty()) {
            this.restored = new HashMap<>();
        } else {
            this.restored = new HashMap<>(initialValues.size());
            for (var entry : initialValues.entrySet()) {
                String key = requireNonEmptyKey(entry.getKey());
                if (entry.getValue() != null) {
                    this.restored.put(key, entry.getValue());
                }
            }
        }
    }

    /// Creates a registry seeded with {@code initialValues} (or empty when {@code null}).
    public static SaveableStateRegistry create(@Nullable Map<String, Object> initialValues) {
        return new SaveableStateRegistry(initialValues);
    }

    /// Creates an empty registry.
    public static SaveableStateRegistry create() {
        return new SaveableStateRegistry(null);
    }

    /// Validates writer-thread confinement.
    private void checkThread() {
        if (Thread.currentThread() != writer) {
            throw new IllegalStateException("SaveableStateRegistry accessed off its owning UI thread");
        }
    }

    /// Validates that {@code key} is non-null and non-empty.
    private static String requireNonEmptyKey(String key) {
        Objects.requireNonNull(key, "key");
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Saveable key must not be empty");
        }
        return key;
    }

    /// Consumes and removes the restored snapshot stored under {@code key} if present and assignable
    /// to {@code snapshotType}; otherwise returns {@code null}.
    public <S> @Nullable S consumeRestored(String key, Class<S> snapshotType) {
        checkThread();
        requireNonEmptyKey(key);
        Objects.requireNonNull(snapshotType, "snapshotType");
        @Nullable Object value = restored.remove(key);
        return snapshotType.isInstance(value) ? snapshotType.cast(value) : null;
    }

    /// Registers a read-only value provider under {@code key}.
    /// Rejects duplicate active registrations of the same key.
    public AutoCloseable registerProvider(String key, Supplier<@Nullable Object> valueProvider) {
        checkThread();
        requireNonEmptyKey(key);
        Objects.requireNonNull(valueProvider, "valueProvider");
        if (providers.containsKey(key)) {
            throw new IllegalArgumentException("Duplicate active saveable key: " + key);
        }
        providers.put(key, valueProvider);
        return () -> {
            checkThread();
            providers.remove(key, valueProvider);
        };
    }

    /// Registers a read-only value provider automatically unregistered when {@code scope} disposes.
    public void registerProvider(EffectScope scope, String key, Supplier<@Nullable Object> valueProvider) {
        Objects.requireNonNull(scope, "scope");
        var handle = registerProvider(key, valueProvider);
        scope.onDispose(() -> {
            try {
                handle.close();
            } catch (RuntimeException | Error ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to unregister saveable provider: " + key, ex);
            }
        });
    }

    /// Captures snapshots from all active providers while preserving any unconsumed nested restored entries.
    /// Providers must be read-only and must not mutate reactive state.
    public @Unmodifiable Map<String, Object> performSave() {
        checkThread();
        if (restored.isEmpty() && providers.isEmpty()) return Map.of();
        var snapshot = new LinkedHashMap<String, Object>(restored);
        for (var entry : providers.entrySet()) {
            @Nullable Object value = entry.getValue().get();
            if (value == null) {
                snapshot.remove(entry.getKey());
            } else {
                snapshot.put(entry.getKey(), value);
            }
        }
        return snapshot.isEmpty() ? Map.of() : Map.copyOf(snapshot);
    }

    /// Reports whether {@code key} has either an unconsumed restored snapshot or an active provider.
    public boolean hasSavedState(String key) {
        checkThread();
        requireNonEmptyKey(key);
        return restored.containsKey(key) || providers.containsKey(key);
    }

    /// Reports whether this registry holds neither unconsumed restored snapshots nor active providers.
    public boolean isEmpty() {
        checkThread();
        return restored.isEmpty() && providers.isEmpty();
    }
}
