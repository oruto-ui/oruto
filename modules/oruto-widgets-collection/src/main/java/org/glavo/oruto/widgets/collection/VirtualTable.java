package org.glavo.oruto.widgets.collection;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.VirtualPrefetchPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualTableWidget}.
///
/// Materializes an independent {@link VirtualTableWidget} on every {@link #materialize()} call.
@NotNullByDefault
public final class VirtualTable<T> extends AbstractWidgetSpec<VirtualTable<T>> {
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
    /// Optional direction-aware idle prefetch policy.
    private final @Nullable VirtualPrefetchPolicy prefetchPolicy;
    /// Optional horizontal scroll controller.
    private final @Nullable ScrollController horizontalController;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController verticalController;
    /// Optional initial primary sort specification.
    private final @Nullable SortSpec sortBy;
    /// Optional multi-column initial sort specifications.
    private final @Nullable @Unmodifiable List<SortSpec> sortSpecs;
    /// Optional scrollbar visibility policies.
    private final @Nullable ScrollBarPolicy verticalScrollBarPolicy, horizontalScrollBarPolicy;
    /// Optional scroll behavior override.
    private final @Nullable ScrollBehavior behavior;
    /// Optional column reorder listener.
    private final @Nullable Consumer<@Unmodifiable List<String>> onColumnOrderChange;
    /// Optional column resize listener.
    private final @Nullable BiConsumer<String, Float> onColumnWidthChange;
    /// Optional inline edit commit-on-blur policy.
    private final @Nullable Boolean commitOnBlur;
    /// Optional multi-level grouped header layout.
    private final @Nullable GroupedHeaderLayout<T> groupedHeader;

    /// Full immutable constructor.
    private VirtualTable(
            WidgetModifiers modifiers,
            @Nullable ListDeltaSource<T> deltaSource,
            @Nullable ReadableSignal<List<T>> snapshotSource,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns,
            @Nullable SelectionModel<Object> selection,
            @Nullable RowExtentPolicy<T> rowExtentPolicy,
            @Nullable Float headerHeight,
            @Nullable Float overscanExtent,
            @Nullable VirtualPrefetchPolicy prefetchPolicy,
            @Nullable ScrollController horizontalController,
            @Nullable ScrollController verticalController,
            @Nullable SortSpec sortBy,
            @Nullable @Unmodifiable List<SortSpec> sortSpecs,
            @Nullable ScrollBarPolicy verticalScrollBarPolicy,
            @Nullable ScrollBarPolicy horizontalScrollBarPolicy,
            @Nullable ScrollBehavior behavior,
            @Nullable Consumer<@Unmodifiable List<String>> onColumnOrderChange,
            @Nullable BiConsumer<String, Float> onColumnWidthChange,
            @Nullable Boolean commitOnBlur,
            @Nullable GroupedHeaderLayout<T> groupedHeader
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
        this.prefetchPolicy = prefetchPolicy;
        this.horizontalController = horizontalController;
        this.verticalController = verticalController;
        this.sortBy = sortBy;
        this.sortSpecs = sortSpecs;
        this.verticalScrollBarPolicy = verticalScrollBarPolicy;
        this.horizontalScrollBarPolicy = horizontalScrollBarPolicy;
        this.behavior = behavior;
        this.onColumnOrderChange = onColumnOrderChange;
        this.onColumnWidthChange = onColumnWidthChange;
        this.commitOnBlur = commitOnBlur;
        this.groupedHeader = groupedHeader;
    }

    /// Creates a spec backed by an incremental {@link ListDeltaSource}.
    public static <T> VirtualTable<T> of(
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns
    ) {
        return new VirtualTable<>(WidgetModifiers.EMPTY, Objects.requireNonNull(source, "source"),
                null, keyExtractor, columns, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    /// Creates a spec supporting multi-level nested {@link TableColumnGroup} headers.
    public static <T> VirtualTable<T> grouped(
            ListDeltaSource<T> source,
            Function<? super T, ?> keyExtractor,
            List<? extends TableColumnNode<T>> columnNodes,
            float rowHeight,
            SelectionModel<Object> selection
    ) {
        var headerLayout = new GroupedHeaderLayout<T>(columnNodes);
        return of(source, keyExtractor, headerLayout.leaves())
                .rowExtentPolicy(RowExtentPolicy.fixed(rowHeight))
                .selection(selection)
                .groupedHeader(headerLayout);
    }

    /// Creates a spec backed by a snapshot {@link ReadableSignal}.
    public static <T> VirtualTable<T> of(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyExtractor,
            List<TableColumn<T>> columns
    ) {
        return new VirtualTable<>(WidgetModifiers.EMPTY, null, Objects.requireNonNull(items, "items"),
                keyExtractor, columns, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    @Override
    protected VirtualTable<T> withModifiers(WidgetModifiers next) {
        return new VirtualTable<>(next, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy binding a caller-owned {@link SelectionModel}.
    public VirtualTable<T> selection(@Nullable SelectionModel<Object> selection) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring fixed or variable {@link RowExtentPolicy}.
    public VirtualTable<T> rowExtentPolicy(RowExtentPolicy<T> policy) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, Objects.requireNonNull(policy, "policy"), headerHeight, overscanExtent, prefetchPolicy,
                horizontalController, verticalController, sortBy, sortSpecs,
                verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring the fixed header bar height.
    public VirtualTable<T> headerHeight(float headerHeight) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring vertical overscan realization distance.
    public VirtualTable<T> overscanExtent(float overscanExtent) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring direction-aware idle prefetching.
    public VirtualTable<T> prefetchPolicy(VirtualPrefetchPolicy policy) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, Objects.requireNonNull(policy, "policy"),
                horizontalController, verticalController, sortBy, sortSpecs,
                verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy binding a horizontal {@link ScrollController}.
    public VirtualTable<T> horizontalController(@Nullable ScrollController controller) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, controller, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public VirtualTable<T> verticalController(@Nullable ScrollController controller) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, controller,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring an initial single-column {@link SortSpec}.
    public VirtualTable<T> sortBy(SortSpec spec) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                Objects.requireNonNull(spec, "spec"), null, verticalScrollBarPolicy, horizontalScrollBarPolicy,
                behavior, onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring multi-column {@link SortSpec}s.
    public VirtualTable<T> sortBy(List<SortSpec> specs) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                null, List.copyOf(Objects.requireNonNull(specs, "specs")),
                verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy setting both scrollbar visibility policies.
    public VirtualTable<T> scrollBarPolicy(ScrollBarPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, policy, policy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy setting the vertical scrollbar visibility policy.
    public VirtualTable<T> verticalScrollBarPolicy(ScrollBarPolicy policy) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, Objects.requireNonNull(policy, "policy"), horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy setting the horizontal scrollbar visibility policy.
    public VirtualTable<T> horizontalScrollBarPolicy(ScrollBarPolicy policy) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, Objects.requireNonNull(policy, "policy"), behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring scroll behavior.
    public VirtualTable<T> behavior(ScrollBehavior behavior) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy,
                Objects.requireNonNull(behavior, "behavior"),
                onColumnOrderChange, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy updating scroll boundary and coasting physics.
    public VirtualTable<T> physics(ScrollPhysics physics) {
        return behavior((behavior == null ? ScrollBehavior.DEFAULT : behavior)
                .withPhysics(Objects.requireNonNull(physics, "physics")));
    }

    /// Returns a copy observing column order changes.
    public VirtualTable<T> onColumnOrderChange(@Nullable Consumer<@Unmodifiable List<String>> listener) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                listener, onColumnWidthChange, commitOnBlur, groupedHeader);
    }

    /// Returns a copy observing column width changes.
    public VirtualTable<T> onColumnWidthChange(@Nullable BiConsumer<String, Float> listener) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, listener, commitOnBlur, groupedHeader);
    }

    /// Returns a copy configuring whether inline edits commit on focus loss.
    public VirtualTable<T> commitOnBlur(boolean enabled) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, enabled, groupedHeader);
    }

    /// Returns a copy installing a multi-level grouped column header layout.
    public VirtualTable<T> groupedHeader(GroupedHeaderLayout<T> headerLayout) {
        return new VirtualTable<>(modifiers, deltaSource, snapshotSource, keyExtractor, columns,
                selection, rowExtentPolicy, headerHeight, overscanExtent, prefetchPolicy, horizontalController, verticalController,
                sortBy, sortSpecs, verticalScrollBarPolicy, horizontalScrollBarPolicy, behavior,
                onColumnOrderChange, onColumnWidthChange, commitOnBlur,
                Objects.requireNonNull(headerLayout, "headerLayout"));
    }

    @Override
    protected Widget createWidget() {
        var sel = selection != null ? selection : new SelectionModel<>(SelectionMode.SINGLE);
        float initialHeight = rowExtentPolicy instanceof RowExtentPolicy.Fixed<T> fixed ? fixed.rowHeight() : 32f;
        var table = deltaSource != null
                ? new VirtualTableWidget<>(deltaSource, keyExtractor, columns, initialHeight, sel)
                : new VirtualTableWidget<>(Objects.requireNonNull(snapshotSource), keyExtractor, columns, initialHeight, sel);
        if (rowExtentPolicy != null) table.rowExtentPolicy(rowExtentPolicy);
        if (headerHeight != null) table.headerHeight(headerHeight);
        if (overscanExtent != null) table.overscanExtent(overscanExtent);
        if (prefetchPolicy != null) table.prefetchPolicy(prefetchPolicy);
        if (horizontalController != null) table.horizontalController(horizontalController);
        if (verticalController != null) table.verticalController(verticalController);
        if (verticalScrollBarPolicy != null) table.verticalScrollBarPolicy(verticalScrollBarPolicy);
        if (horizontalScrollBarPolicy != null) table.horizontalScrollBarPolicy(horizontalScrollBarPolicy);
        if (behavior != null) table.behavior(behavior);
        if (onColumnOrderChange != null) table.onColumnOrderChange(onColumnOrderChange);
        if (onColumnWidthChange != null) table.onColumnWidthChange(onColumnWidthChange);
        if (commitOnBlur != null) table.commitOnBlur(commitOnBlur);
        if (groupedHeader != null) table.groupedHeader(groupedHeader);
        if (sortBy != null) table.sortBy(sortBy);
        else if (sortSpecs != null) table.sortBy(sortSpecs);
        return table;
    }
}
