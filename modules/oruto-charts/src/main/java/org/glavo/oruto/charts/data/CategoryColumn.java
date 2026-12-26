package org.glavo.oruto.charts.data;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable categorical label column mapping labels to contiguous zero-based numeric coordinates.
@NotNullByDefault
public final class CategoryColumn {
    /// Shared empty category column.
    public static final CategoryColumn EMPTY = new CategoryColumn(new String[0]);

    /// Immutable category labels in display order.
    private final String @Unmodifiable [] labels;
    /// Reverse lookup from label to first occurrence index.
    private final Map<String, Integer> lookup;
    /// Implicit coordinate column {@code 0, 1, ..., n - 1}.
    private final DoubleColumn indices;

    /// Freezes labels and builds an O(1) lookup table.
    private CategoryColumn(String[] owned) {
        this.labels = owned;
        var map = new HashMap<String, Integer>(Math.max(16, owned.length * 2));
        for (int i = 0; i < owned.length; i++) {
            String label = Objects.requireNonNull(owned[i], "label");
            map.putIfAbsent(label, i);
        }
        this.lookup = map;
        this.indices = owned.length == 0 ? DoubleColumn.EMPTY : DoubleColumn.range(0.0, 1.0, owned.length);
    }

    /// Creates a category column from vararg labels.
    public static CategoryColumn of(String... labels) {
        Objects.requireNonNull(labels, "labels");
        return labels.length == 0 ? EMPTY : new CategoryColumn(labels.clone());
    }

    /// Creates a category column from a list of labels.
    public static CategoryColumn of(List<String> labels) {
        Objects.requireNonNull(labels, "labels");
        return labels.isEmpty() ? EMPTY : new CategoryColumn(labels.toArray(String[]::new));
    }

    /// Number of categories.
    public int size() {
        return labels.length;
    }

    /// True when empty.
    public boolean isEmpty() {
        return labels.length == 0;
    }

    /// Returns the label at {@code index}.
    public String label(int index) {
        return labels[index];
    }

    /// Returns the first zero-based index for {@code label}, or {@code -1} if absent.
    public int indexOf(@Nullable String label) {
        if (label == null) return -1;
        @Nullable Integer idx = lookup.get(label);
        return idx != null ? idx : -1;
    }

    /// Implicit numeric coordinate column ({@code 0, 1, ..., size() - 1}).
    public DoubleColumn asDoubleColumn() {
        return indices;
    }

    /// Returns an immutable list copy of all labels.
    public @Unmodifiable List<String> toList() {
        return List.of(labels);
    }

    /// Compares label sequences by value.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof CategoryColumn c && Arrays.equals(labels, c.labels);
    }

    /// Hashes the label sequence.
    @Override
    public int hashCode() {
        return Arrays.hashCode(labels);
    }
}
