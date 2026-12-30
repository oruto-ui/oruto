package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualTable}.
///
/// Materializes an independent {@link VirtualTable} on every {@link #materialize()} call.
@NotNullByDefault
public final class VirtualTableSpec<T> extends AbstractWidgetSpec<VirtualTableSpec<T>> {
    /// Optional delta-incremental upstream source.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Optional legacy snapshot signal source.
    private final @Nullable ReadableSignal<List<T>> snapshotSource;
    /// Stable unique row identity extractor.
    private final Function<? super T, ?> keyExtractor;
    /// Immutable column definitions.
    private final @Unmodifiable List<TableColumn<T>> columns;
    /// Optional caller-owned selection model.
    private final @Nullable SelectionModel<Object> selection;
    /// Optional row height sizing policy.
    private final @Nullable RowExtentPolicy<T> rowExtentPolicy;
    /// Optional fixed header bar height.
    private final @Nullable Float headerHeight;
    /// Optional vertical overscan extent.
    private final @Nullable Float overscanExtent;
    /// Optional horizontal scroll controller.
    private final @Nullable ScrollController horizontalController;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController verticalController;

    /// Full immutable constructor.
    private VirtualTableSpec(
            WidgetModifiers modifiers,
            @Nullable ListDeltaSource<T> deltaSource,
            @Nullable ReadableSignal<List<T>> snapshotSource,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns,
            @Nullable SelectionModel<Object> selection,
            @Nullable RowExtentPolicy<T> rowExtentPolicy,
            @Nullable Float headerHeight,
            @Nullable Float overscanExtent,
            @Nullable ScrollController horizontalController,
            @Nullable ScrollController verticalController
    ) {
        super(modifiers);
        this.deltaSource = deltaSource;
        this.snapshotSource = snapshotSource;
        this.keyExtractor = Objects.requireNonNull(keyExtractor, "keyExtractor");
        this.columns = List.copyOf(Objects.requireNonNull(columns, "columns"));
        this.selection = selection;
        this.rowExtentPolicy = rowExtentPolicy;
        this.headerHeight = headerHeight;
        this.overscanExtent = overscanExtent;
        this.horizontalController = horizontalController;
        this.verticalController = verticalController;
    }

    /// Creates a spec backed by an incremental {@link ListDeltaSource}.
    public static <T> VirtualTableSpec<T> of(
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns
    ) {
        return new VirtualTableSpec<>(WidgetModifiers.EMPTY, Objects.requireNonNull(source, "source"),
                null, keyExtractor, columns, null, null, null, null, null, null);
    }

    /// Creates a spec backed by a snapshot {@link ReadableSignal}.
    public static <T> VirtualTableSpec<T> of(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns
    ) {
        return new VirtualTableSpec<>(WidgetModifiers.EMPTY, null, Objects.requireNonNull(items, "items"),
                keyExtractor, columns, null, null, null, null, null, null);
    }

    @Override
    protected VirtualTableSpec<T> withModifiers(WidgetModifiers next) {
        return new VirtualTableSpec<>(next, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, horizontalController, verticalController);
    }

    /// Returns a copy binding a caller-owned {@link SelectionModel}.
    public VirtualTableSpec<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, horizontalController, verticalController);
    }

    /// Returns a copy configuring fixed or variable {@link RowExtentPolicy}.
    public VirtualTableSpec<T> rowExtentPolicy(RowExtentPolicy<T> policy) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, Objects.requireNonNull(policy, "policy"), headerHeight, overscanExtent,
                horizontalController, verticalController);
    }

    /// Returns a copy configuring the fixed header bar height.
    public VirtualTableSpec<T> headerHeight(float headerHeight) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, horizontalController, verticalController);
    }

    /// Returns a copy configuring vertical overscan realization distance.
    public VirtualTableSpec<T> overscanExtent(float overscanExtent) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, horizontalController, verticalController);
    }

    /// Returns a copy binding a horizontal {@link ScrollController}.
    public VirtualTableSpec<T> horizontalController(@Nullable ScrollController controller) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, controller, verticalController);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public VirtualTableSpec<T> verticalController(@Nullable ScrollController controller) {
        return new VirtualTableSpec<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, horizontalController, controller);
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        float initialHeight = rowExtentPolicy instanceof RowExtentPolicy.Fixed<T> fixed ? fixed.rowHeight() : 32f;
        var table = deltaSource != null
                ? new VirtualTable<>(deltaSource, keyExtractor, columns, initialHeight, sel)
                : new VirtualTable<>(Objects.requireNonNull(snapshotSource), keyExtractor, columns, initialHeight, sel);
        if (rowExtentPolicy != null) table.rowExtentPolicy(rowExtentPolicy);
        if (headerHeight != null) table.headerHeight(headerHeight);
        if (overscanExtent != null) table.overscanExtent(overscanExtent);
        if (horizontalController != null) table.horizontalController(horizontalController);
        if (verticalController != null) table.verticalController(verticalController);
        return table;
    }
}
