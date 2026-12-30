package org.glavo.oruto.core.data;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Structured edit operation describing a single transition between two list revisions.
@NotNullByDefault
public sealed interface ListChange<T>
        permits ListChange.Inserted, ListChange.Removed, ListChange.Replaced,
        ListChange.Moved, ListChange.Updated, ListChange.Reset {

    /// One or more contiguous items inserted at {@code index}.
    @NotNullByDefault
    record Inserted<T>(int index, @Unmodifiable List<T> items) implements ListChange<T> {
        /// Validates index and freezes the inserted slice.
        public Inserted {
            if (index < 0) throw new IllegalArgumentException("index must be >= 0");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        }
    }

    /// {@code count} contiguous items removed starting at {@code index}.
    @NotNullByDefault
    record Removed<T>(int index, int count) implements ListChange<T> {
        /// Validates bounds.
        public Removed {
            if (index < 0 || count <= 0) throw new IllegalArgumentException("Invalid removal range");
        }
    }

    /// {@code items.size()} contiguous items replaced in place starting at {@code index}.
    @NotNullByDefault
    record Replaced<T>(int index, @Unmodifiable List<T> items) implements ListChange<T> {
        /// Validates index and freezes the replacement slice.
        public Replaced {
            if (index < 0) throw new IllegalArgumentException("index must be >= 0");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        }
    }

    /// {@code count} contiguous items moved from {@code fromIndex} to {@code toIndex}.
    @NotNullByDefault
    record Moved<T>(int fromIndex, int toIndex, int count) implements ListChange<T> {
        /// Validates bounds.
        public Moved {
            if (fromIndex < 0 || toIndex < 0 || count <= 0) {
                throw new IllegalArgumentException("Invalid move range");
            }
        }
    }

    /// Sort- or filter-relevant metadata change for {@code count} existing items starting at {@code index}.
    @NotNullByDefault
    record Updated<T>(int index, int count) implements ListChange<T> {
        /// Validates bounds.
        public Updated {
            if (index < 0 || count <= 0) throw new IllegalArgumentException("Invalid update range");
        }
    }

    /// Full-resync fallback when changes are too broad or discontinuous to apply incrementally.
    @NotNullByDefault
    record Reset<T>() implements ListChange<T> {}
}
