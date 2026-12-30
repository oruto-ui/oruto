package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.jetbrains.annotations.NotNullByDefault;

/// Isolated declarative static entry point for {@code oruto-widgets-collection}.
@NotNullByDefault
public final class CollectionUI {
    /// Non-instantiable namespace.
    private CollectionUI() {}

    /// Creates a reusable {@link WidgetSpec} wrapping a {@link VirtualTable} factory.
    public static <T> WidgetSpec virtualTable(Supplier<VirtualTable<T>> factory) {
        return ComponentSpec.of(Objects.requireNonNull(factory, "factory"));
    }

    /// Creates a reusable {@link WidgetSpec} wrapping a {@link VirtualGrid} factory.
    public static <T> WidgetSpec virtualGrid(Supplier<VirtualGrid<T>> factory) {
        return ComponentSpec.of(Objects.requireNonNull(factory, "factory"));
    }

    /// Creates a reusable {@link WidgetSpec} for a {@link VirtualTree}.
    public static <T> WidgetSpec virtualTree(TreeDataSource<T> model) {
        Objects.requireNonNull(model, "model");
        return ComponentSpec.of(() -> new VirtualTree<>(model));
    }

    /// Creates a reusable {@link WidgetSpec} wrapping a reactive {@link SortFilterProxy} consumer.
    public static <T> WidgetSpec filteredItems(ReadableSignal<List<T>> items,
                                               Function<ReadableSignal<List<T>>, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(builder, "builder");
        return builder.apply(items);
    }

    /// Creates a reusable {@link WidgetSpec} wrapping an incremental {@link ListDeltaSource} consumer.
    public static <T> WidgetSpec filteredItems(ListDeltaSource<T> source,
                                               Function<ListDeltaSource<T>, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(builder, "builder");
        return builder.apply(source);
    }

    /// Creates a reusable {@link VirtualTableSpec} for a delta-incremental {@link VirtualTable}.
    public static <T> VirtualTableSpec<T> virtualTable(ListDeltaSource<T> source,
                                                       Function<? super T, ?> key,
                                                       List<TableColumn<T>> columns) {
        return VirtualTableSpec.of(source, key, columns);
    }

    /// Creates a reusable {@link VirtualTableSpec} for a snapshot-backed {@link VirtualTable}.
    public static <T> VirtualTableSpec<T> virtualTable(ReadableSignal<List<T>> items,
                                                       Function<? super T, ?> key,
                                                       List<TableColumn<T>> columns) {
        return VirtualTableSpec.of(items, key, columns);
    }

    /// Creates a reusable {@link VirtualTreeTableSpec} supporting flat or grouped column headers.
    public static <T> VirtualTreeTableSpec<T> virtualTreeTable(
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes
    ) {
        return VirtualTreeTableSpec.of(model, columnNodes);
    }
}
