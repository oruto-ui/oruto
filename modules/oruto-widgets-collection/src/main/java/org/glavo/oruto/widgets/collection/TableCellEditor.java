package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Factory creating an inline editor widget mounted inside a {@link VirtualTableWidget} cell while editing.
@FunctionalInterface
@NotNullByDefault
public interface TableCellEditor<T> {
    /// Creates an editor widget for the given active cell context.
    Widget createEditor(CellEditContext<T> context);
}
