package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.WidgetSource;
import java.util.Comparator;
import java.util.Objects;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable column definition. Each table owns its runtime widths, visibility, pin zones, and display order.
/// The builder receives the live row value and its current visual index.
@NotNullByDefault
public record TableColumn<T>(String id, String title, float width, float minWidth, float maxWidth,
                             boolean resizable, @Nullable Comparator<T> comparator,
                             BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSource> cellBuilder,
                             ColumnPin pin, boolean visible, boolean reorderable,
                             @Nullable TableCellEditor<T> editor) implements TableColumnNode<T> {
    /// Requires a positive finite working width inside the permitted interval and non-null metadata.
    public TableColumn {
        Objects.requireNonNull(id);
        Objects.requireNonNull(title);
        Objects.requireNonNull(cellBuilder);
        Objects.requireNonNull(pin);
        if (!(minWidth > 0 && minWidth <= width && width <= maxWidth && Float.isFinite(width))) {
            throw new IllegalArgumentException("Invalid column width");
        }
    }

    /// Backwards-compatible constructor creating an unpinned, visible, reorderable, read-only column.
    public TableColumn(String id, String title, float width, float minWidth, float maxWidth,
                       boolean resizable, @Nullable Comparator<T> comparator,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSource> cellBuilder) {
        this(id, title, width, minWidth, maxWidth, resizable, comparator, cellBuilder,
                ColumnPin.NONE, true, true, null);
    }

    /// Returns whether this column supplies an inline cell editor.
    public boolean editable() {
        return editor != null;
    }

    @Override
    public @Nullable ColumnPin effectivePin() {
        return pin;
    }

    /// Returns a copy configured with the given initial pin zone.
    public TableColumn<T> withPin(ColumnPin nextPin) {
        return new TableColumn<>(id, title, width, minWidth, maxWidth, resizable, comparator, cellBuilder,
                Objects.requireNonNull(nextPin), visible, reorderable, editor);
    }

    /// Returns a copy configured with the given initial visibility.
    public TableColumn<T> withVisible(boolean nextVisible) {
        return new TableColumn<>(id, title, width, minWidth, maxWidth, resizable, comparator, cellBuilder,
                pin, nextVisible, reorderable, editor);
    }

    /// Returns a copy configured with the given header reorderability flag.
    public TableColumn<T> withReorderable(boolean nextReorderable) {
        return new TableColumn<>(id, title, width, minWidth, maxWidth, resizable, comparator, cellBuilder,
                pin, visible, nextReorderable, editor);
    }

    /// Returns a copy configured with the given optional inline cell editor.
    public TableColumn<T> withEditor(@Nullable TableCellEditor<T> nextEditor) {
        return new TableColumn<>(id, title, width, minWidth, maxWidth, resizable, comparator, cellBuilder,
                pin, visible, reorderable, nextEditor);
    }
}
