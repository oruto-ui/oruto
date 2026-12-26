package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;

/// Maximum selection cardinality.
@NotNullByDefault
@SuppressWarnings("exports")
public enum SelectionMode {
    /// Allow navigation only.
    NONE,
    /// Select at most one key.
    SINGLE,
    /// Allow ranges and disjoint sets.
    MULTIPLE
}
