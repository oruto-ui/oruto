package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// A sort column and direction.
@NotNullByDefault
@SuppressWarnings("exports")
public record SortSpec(String columnId, SortDirection direction) {
    /// Requires both components.
    public SortSpec {
        Objects.requireNonNull(columnId);
        Objects.requireNonNull(direction);
    }
}
