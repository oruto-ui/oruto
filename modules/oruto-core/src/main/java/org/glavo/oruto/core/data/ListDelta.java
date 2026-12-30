package org.glavo.oruto.core.data;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Revision-stamped immutable list snapshot paired with the ordered edits since {@code fromRevision}.
///
/// Equality intentionally compares {@code (toRevision, snapshot identity)} in O(1) so reactive
/// {@code Signal} updates never trigger O(N) element-by-element scans.
@NotNullByDefault
public record ListDelta<T>(
        long fromRevision,
        long toRevision,
        @Unmodifiable List<ListChange<T>> changes,
        @Unmodifiable List<T> snapshot
) {
    /// Freezes the change batch and validates the snapshot reference.
    public ListDelta {
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        Objects.requireNonNull(snapshot, "snapshot");
    }

    /// Creates an initial or full-resync reset delta.
    public static <T> ListDelta<T> reset(long fromRevision, long toRevision, @Unmodifiable List<T> snapshot) {
        return new ListDelta<>(fromRevision, toRevision, List.of(new ListChange.Reset<>()), snapshot);
    }

    /// Reports whether this delta requires full downstream resynchronization.
    public boolean isReset() {
        for (var change : changes) {
            if (change instanceof ListChange.Reset<T>) return true;
        }
        return false;
    }

    /// Reports whether this delta consists solely of a single append at the end of the snapshot.
    public boolean isSingleTailAppend() {
        if (changes.size() != 1) return false;
        if (changes.getFirst() instanceof ListChange.Inserted<T> ins) {
            return ins.index() + ins.items().size() == snapshot.size();
        }
        return false;
    }

    /// Returns the snapshot size at {@link #toRevision()}.
    public int size() {
        return snapshot.size();
    }

    /// O(1) revision + snapshot-identity equality preventing O(N) signal comparisons.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || (other instanceof ListDelta<?> d
                && toRevision == d.toRevision
                && snapshot == d.snapshot);
    }

    @Override
    public int hashCode() {
        return 31 * Long.hashCode(toRevision) + System.identityHashCode(snapshot);
    }
}
