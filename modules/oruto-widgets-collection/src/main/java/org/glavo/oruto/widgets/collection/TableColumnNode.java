package org.glavo.oruto.widgets.collection;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Node in a flat or nested grouped table header tree ({@link TableColumn} leaf or {@link TableColumnGroup}).
@NotNullByDefault
public sealed interface TableColumnNode<T> permits TableColumn, TableColumnGroup {
    /// Stable unique identifier within the table's column tree.
    String id();

    /// Display header title.
    String title();

    /// Optional explicit horizontal pin zone ({@code null} inherits enclosing group pin or defaults to {@link ColumnPin#NONE}).
    @Nullable ColumnPin effectivePin();
}
