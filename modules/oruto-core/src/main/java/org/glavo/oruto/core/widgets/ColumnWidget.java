package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical vertical flex container.
@NotNullByDefault
public final class ColumnWidget extends FlexWidget {
    /// Creates an empty column.
    public ColumnWidget() {
        super(FlexDirection.COLUMN);
    }

    /// Creates an empty column.
    public static ColumnWidget create() {
        return new ColumnWidget();
    }
}
