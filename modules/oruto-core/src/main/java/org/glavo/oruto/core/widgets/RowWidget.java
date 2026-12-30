package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Physical horizontal flex container.
@NotNullByDefault
public final class RowWidget extends FlexWidget {
    /// Creates an empty row.
    public RowWidget() {
        super(FlexDirection.ROW);
    }

    /// Creates an empty row.
    public static RowWidget create() {
        return new RowWidget();
    }
}
