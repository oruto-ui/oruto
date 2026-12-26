package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical horizontal flex container.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Row extends Flex {
    /// Creates an empty row.
    public Row() {
        super(FlexDirection.ROW);
    }

    /// Creates an empty row.
    public static Row create() {
        return new Row();
    }
}
