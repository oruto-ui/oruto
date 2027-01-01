package org.glavo.oruto.core.saveable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Multi-branch saveable state coordinator maintaining isolated {@link SaveableStateRegistry} instances
/// keyed by branch, tab, or stack-entry identity {@code K}.
@NotNullByDefault
public final class SaveableStateHolder<K> {
    /// Thread that owns this holder instance.
    private final Thread writer = Thread.currentThread();
    /// Immutable saved snapshot maps keyed by dormant or checkpointed branch identity.
    private final Map<K, @Unmodifiable Map<String, Object>> savedStates = new HashMap<>();
    /// Currently open registries for mounted branches.
    private final Map<K, SaveableStateRegistry> activeRegistries = new HashMap<>();

    /// Initializes the holder with optional previously saved branch maps.
    private SaveableStateHolder(@Nullable Map<K, Map<String, Object>> initialStates) {
        if (initialStates != null) {
            for (var entry : initialStates.entrySet()) {
                K key = Objects.requireNonNull(entry.getKey(), "key");
                @Nullable var values = entry.getValue();
                if (values != null && !values.isEmpty()) {
                    savedStates.put(key, Map.copyOf(values));
                }
            }
        }
    }

    /// Creates an empty holder.
    public static <K> SaveableStateHolder<K> create() {
        return new SaveableStateHolder<>(null);
    }

    /// Creates a holder seeded with previously saved branch snapshot maps.
    public static <K> SaveableStateHolder<K> create(@Nullable Map<K, Map<String, Object>> initialStates) {
        return new SaveableStateHolder<>(initialStates);
    }

    /// Validates writer-thread confinement.
    private void checkThread() {
        if (Thread.currentThread() != writer) {
            throw new IllegalStateException("SaveableStateHolder accessed off its owning UI thread");
        }
    }

    /// Opens or returns the active {@link SaveableStateRegistry} for {@code key},
    /// seeding a new registry with any saved snapshot map for {@code key}.
    public SaveableStateRegistry openRegistry(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        @Nullable var existing = activeRegistries.get(key);
        if (existing != null) return existing;
        var created = SaveableStateRegistry.create(savedStates.get(key));
        activeRegistries.put(key, created);
        return created;
    }

    /// Snapshots the active registry for {@code key}, stores non-empty results in saved state,
    /// and closes the active registry entry.
    public void saveAndClose(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        @Nullable var registry = activeRegistries.remove(key);
        if (registry == null) return;
        var snapshot = registry.performSave();
        if (snapshot.isEmpty()) {
            savedStates.remove(key);
        } else {
            savedStates.put(key, snapshot);
        }
    }

    /// Closes an active registry entry without overwriting any previously saved snapshot
    /// (for example when branch initialization fails before mount).
    public void closeWithoutSave(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        activeRegistries.remove(key);
    }

    /// Drops the dormant snapshot copy for an already-opened key after its branch mounts cleanly.
    /// Unconsumed restored entries remain available inside the active {@link SaveableStateRegistry}.
    public void commitOpen(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        if (activeRegistries.containsKey(key)) {
            savedStates.remove(key);
        }
    }

    /// Snapshots the active registry for {@code key} without closing it.
    public void save(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        @Nullable var registry = activeRegistries.get(key);
        if (registry == null) return;
        var snapshot = registry.performSave();
        if (snapshot.isEmpty()) {
            savedStates.remove(key);
        } else {
            savedStates.put(key, snapshot);
        }
    }

    /// Deletes any saved snapshot and active registry entry associated with {@code key}.
    public void removeState(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        savedStates.remove(key);
        activeRegistries.remove(key);
    }

    /// Prunes saved snapshots and active registries for keys not contained in {@code allowedKeys}.
    public void retainKeys(Set<? extends K> allowedKeys) {
        checkThread();
        Objects.requireNonNull(allowedKeys, "allowedKeys");
        savedStates.keySet().retainAll(allowedKeys);
        activeRegistries.keySet().retainAll(allowedKeys);
    }

    /// Removes all saved snapshots and active registry entries.
    public void clear() {
        checkThread();
        savedStates.clear();
        activeRegistries.clear();
    }

    /// Snapshots all dormant and active keys into an immutable nested map suitable for persistence.
    public @Unmodifiable Map<K, @Unmodifiable Map<String, Object>> performSaveAll() {
        checkThread();
        var result = new LinkedHashMap<K, @Unmodifiable Map<String, Object>>(savedStates);
        for (var entry : activeRegistries.entrySet()) {
            var snapshot = entry.getValue().performSave();
            if (snapshot.isEmpty()) {
                result.remove(entry.getKey());
            } else {
                result.put(entry.getKey(), snapshot);
            }
        }
        return result.isEmpty() ? Map.of() : Map.copyOf(result);
    }

    /// Reports whether {@code key} currently holds a saved snapshot map.
    public boolean hasSavedState(K key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        return savedStates.containsKey(key);
    }

    /// Returns the number of keys currently holding saved snapshot maps.
    public int savedCount() {
        checkThread();
        return savedStates.size();
    }
}
