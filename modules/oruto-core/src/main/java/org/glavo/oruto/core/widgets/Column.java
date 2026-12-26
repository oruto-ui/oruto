package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical vertical flex container.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Column extends Flex {
    /// Creates an empty column.
    public Column() {
        super(FlexDirection.COLUMN);
    }

    /// Creates an empty column.
    public static Column create() {
        return new Column();
    }
}
