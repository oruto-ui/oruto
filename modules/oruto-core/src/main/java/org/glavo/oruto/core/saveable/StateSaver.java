package org.glavo.oruto.core.saveable;

import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strongly typed, reflection-free contract converting live state into an immutable snapshot and back.
@NotNullByDefault
public interface StateSaver<T, S> {
    /// Converts live state into an immutable snapshot, or {@code null} if nothing should be saved.
    @Nullable S save(T value);

    /// Reconstructs live state from a previously saved snapshot, or {@code null} to fall back to initial state.
    @Nullable T restore(S saved);

    /// Runtime token of the snapshot type used for safe, reflection-free restoration checks.
    Class<S> snapshotType();

    /// Creates a {@link StateSaver} from explicit save and restore functions.
    static <T, S> StateSaver<T, S> of(
            Class<S> snapshotType,
            Function<? super T, ? extends @Nullable S> save,
            Function<? super S, ? extends @Nullable T> restore
    ) {
        Objects.requireNonNull(snapshotType, "snapshotType");
        Objects.requireNonNull(save, "save");
        Objects.requireNonNull(restore, "restore");
        return new StateSaver<>() {
            @Override
            public @Nullable S save(T value) {
                return save.apply(value);
            }

            @Override
            public @Nullable T restore(S saved) {
                return restore.apply(saved);
            }

            @Override
            public Class<S> snapshotType() {
                return snapshotType;
            }
        };
    }
}
