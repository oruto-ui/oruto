package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link VirtualGridWidget}.
///
/// Materializes an independent {@link VirtualGridWidget} on every {@link #materialize()} invocation.
@NotNullByDefault
public final class VirtualGrid<T> extends AbstractWidgetSpec<VirtualGrid<T>> {
    /// Source item snapshots.
    private final ReadableSignal<List<T>> items;
    /// Stable key extractor.
    private final Function<? super T, ?> keyExtractor;
    /// Cell widget factory.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> cellBuilder;
    /// Fixed cell width.
    private final float cellWidth;
    /// Fixed cell height.
    private final float cellHeight;
    /// Column gap.
    private final float columnGap;
    /// Row gap.
    private final float rowGap;
    /// Explicit fixed column count (`<= 0` for adaptive).
    private final int fixedColumns;
    /// Vertical overscan distance.
    private final float overscanExtent;
    /// Per-commit realization limit.
    private final int maxRealizationsPerCommit;
    /// Optional caller-owned selection model.
    private final @Nullable SelectionModel<Object> selection;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController controller;

    /// Full immutable constructor.
    private VirtualGrid(
            WidgetModifiers modifiers,
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> cellBuilder,
            float cellWidth,
            float cellHeight,
            float columnGap,
            float rowGap,
            int fixedColumns,
            float overscanExtent,
            int maxRealizationsPerCommit,
            @Nullable SelectionModel<Object> selection,
            @Nullable ScrollController controller
    ) {
        super(modifiers);
        this.items = Objects.requireNonNull(items, "items");
        this.keyExtractor = Objects.requireNonNull(keyExtractor, "keyExtractor");
        this.cellBuilder = Objects.requireNonNull(cellBuilder, "cellBuilder");
        this.cellWidth = cellWidth;
        this.cellHeight = cellHeight;
        this.columnGap = columnGap;
        this.rowGap = rowGap;
        this.fixedColumns = fixedColumns;
        this.overscanExtent = overscanExtent;
        this.maxRealizationsPerCommit = maxRealizationsPerCommit;
        this.selection = selection;
        this.controller = controller;
    }

    /// Creates a declarative virtual grid over {@code items}.
    public static <T> VirtualGrid<T> of(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> cellBuilder,
            float cellWidth,
            float cellHeight
    ) {
        return new VirtualGrid<>(WidgetModifiers.EMPTY, items, keyExtractor, cellBuilder,
                cellWidth, cellHeight, 8f, 8f, 0, 128f, 32, null, null);
    }

    @Override
    protected VirtualGrid<T> withModifiers(WidgetModifiers next) {
        return new VirtualGrid<>(next, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting column and row gaps.
    public VirtualGrid<T> gap(float columnGap, float rowGap) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting an explicit fixed column count (`<= 0` for adaptive).
    public VirtualGrid<T> fixedColumns(int count) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, count, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting vertical overscan distance.
    public VirtualGrid<T> overscanExtent(float extent) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, extent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy setting per-commit realization budget.
    public VirtualGrid<T> maxRealizationsPerCommit(int limit) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, limit, selection, controller);
    }

    /// Returns a copy binding a caller-owned {@link SelectionModel}.
    public VirtualGrid<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    /// Returns a copy binding an optional vertical {@link ScrollController}.
    public VirtualGrid<T> controller(@Nullable ScrollController controller) {
        return new VirtualGrid<>(modifiers, items, keyExtractor, cellBuilder, cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, maxRealizationsPerCommit, selection, controller);
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        var grid = new VirtualGridWidget<>(items, keyExtractor,
                (item, idx) -> cellBuilder.apply(item, idx).materialize(), cellWidth, cellHeight,
                columnGap, rowGap, fixedColumns, overscanExtent, maxRealizationsPerCommit, sel);
        if (controller != null) grid.controller(controller);
        return grid;
    }
}
