package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Identifies a single cell in a {@link VirtualTable} by stable row business key and column identifier.
@SuppressWarnings("exports")
@NotNullByDefault
public record CellCoord(Object rowKey, String columnId) {
    /// Validates both key and column identifier are non-null.
    public CellCoord {
        Objects.requireNonNull(rowKey, "rowKey");
        Objects.requireNonNull(columnId, "columnId");
    }
}
