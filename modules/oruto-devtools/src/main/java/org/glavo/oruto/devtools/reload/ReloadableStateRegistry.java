package org.glavo.oruto.devtools.reload;

import org.glavo.oruto.base.reactive.EffectScope;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UI-thread state bindings. A stable key must keep the same value type across builds.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ReloadableStateRegistry {
    /// A new mount can briefly overlap the retiring mount during reconciliation.
    private final Map<String, Deque<Binding<?>>> bindings = new LinkedHashMap<>();

    /// Creates an empty registry.
    public ReloadableStateRegistry() {}

    /// Registers a snapshot binding for the lifetime of its owner.
    public <T> void register(EffectScope owner, String key, Supplier<T> capture, Consumer<T> restore) {
        if (key.isBlank() || owner.isDisposed()) throw new IllegalArgumentException("Invalid state registration");
        var entry = new Binding<>(Objects.requireNonNull(capture), Objects.requireNonNull(restore));
        var group = bindings.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        group.addLast(entry);
        owner.onDispose(() -> {
            group.removeIf(binding -> binding == entry);
            if (group.isEmpty()) bindings.remove(key, group);
        });
    }

    /// Reads the latest owner of each key.
    Map<String, Object> capture() {
        Map<String, Object> result = new LinkedHashMap<>();
        bindings.forEach((key, group) -> result.put(key, group.getLast().capture.get()));
        return result;
    }

    /// Restores only keys still present on the replacement tree.
    void restore(Map<String, Object> values) {
        values.forEach((key, value) -> {
            @Nullable var group = bindings.get(key);
            if (group != null) group.getLast().apply(value);
        });
    }

    /// Releases callbacks even when the inspected app remains mounted.
    void clear() {
        bindings.clear();
    }

    /// Encapsulates the stable-key type contract.
    @NotNullByDefault
    private record Binding<T>(Supplier<T> capture, Consumer<T> restore) {
        /// The registration determines the type for this key in both generations.
        @SuppressWarnings("unchecked")
        void apply(Object value) {
            restore.accept((T) value);
        }
    }
}
