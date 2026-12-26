package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable node entry inside a {@link SankeyModel}.
@NotNullByDefault
public record SankeyNode(String id, String label, @Nullable Color color, @Nullable Integer fixedColumn) {
    /// Rejects null IDs, null labels, and negative fixed columns.
    public SankeyNode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        if (fixedColumn != null && fixedColumn < 0) {
            throw new IllegalArgumentException("fixedColumn must be >= 0: " + fixedColumn);
        }
    }

    /// Creates a node with automatic column assignment and palette color.
    public static SankeyNode of(String id, String label) {
        return new SankeyNode(id, label, null, null);
    }

    /// Creates a node with an explicit color override.
    public static SankeyNode of(String id, String label, Color color) {
        return new SankeyNode(id, label, Objects.requireNonNull(color, "color"), null);
    }

    /// Creates a node pinned to {@code column}.
    public static SankeyNode atColumn(String id, String label, int column) {
        return new SankeyNode(id, label, null, Math.max(0, column));
    }
}
