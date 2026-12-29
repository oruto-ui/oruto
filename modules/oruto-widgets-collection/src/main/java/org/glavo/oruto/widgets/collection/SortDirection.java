package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;

/// Ordering of equal elements is always stable.
@NotNullByDefault
public enum SortDirection {
    /// Preserve the source order.
    NONE,
    /// Comparator order.
    ASCENDING,
    /// Reverse comparator order.
    DESCENDING
}
