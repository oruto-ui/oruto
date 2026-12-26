package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;

/// Horizontal pinning zone for a column inside {@link VirtualTable}.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ColumnPin {
    /// Scrolls horizontally inside the center viewport zone.
    NONE,
    /// Remains pinned at the leading (left) edge of the table.
    LEFT,
    /// Remains pinned at the trailing (right) edge of the table.
    RIGHT
}
