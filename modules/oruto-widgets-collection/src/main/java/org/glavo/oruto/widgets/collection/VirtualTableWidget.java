package org.glavo.oruto.widgets.collection;

import java.time.Duration;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.OverlayBars;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.VisualOrderFreezeable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Fixed-height, keyed virtualized table with pinned left/right column zones, column visibility,
/// drag-reorder, double-click auto-fit, multi-column sorting, inline cell editing with automatic
/// {@link OrderLock}, and interactive dual-axis overlay scrollbars.
@NotNullByDefault
public final class VirtualTableWidget<T> extends VirtualViewport implements OverlayPainter, VirtualFocusHost, VisualOrderFreezeable {
    /// Height of the total header area (tierHeight * headerDepth).
    private float height;
    /// Per-tier header height (equals {@link #height} for flat tables).
    private float tierHeight;
    /// Optional multi-level grouped header layout (null for flat single-tier tables).
    private @Nullable GroupedHeaderLayout<T> groupedHeader;
    /// Row height sizing policy (Fixed preserves O(1) arithmetic; Variable uses Fenwick sums).
    private RowExtentPolicy<T> rowExtentPolicy;
    /// Uniform row height cached when {@link #rowExtentPolicy} is {@link RowExtentPolicy.Fixed}.
    private float fixedRowHeight;
    /// Fenwick variable-height index; strictly {@code null} when using {@link RowExtentPolicy.Fixed}.
    private @Nullable VariableExtentIndex rowExtents;
    /// Extra vertical realization distance beyond the viewport in variable-height mode.
    private float overscanExtent;
    /// Direction-aware velocity-weighted idle prefetch coordinator.
    private final VirtualPrefetchController prefetch = new VirtualPrefetchController();
    /// Whether a deferred prefetch turn was queued when this table hibernated.
    private boolean resumePrefetchOnActivate;
    /// True after a column width change in variable mode so wrapped heights re-measure.
    private boolean variableWidthsDirty;
    /// Three-zone column layout and auto-fit state.
    private final TableColumnLayout<T> columnLayout;
    /// Row reconciliation, visual order locks, selection, and touch tap tracking.
    private final TableSelectionModel<T> rowModel;
    /// Header slots, multi-column sorting, resize handles, and drag-reorder state.
    private final TableHeaderSection<T> headerSection;
    /// Inline cell editor lifecycle, order lock ownership, and keyboard navigation.
    private final TableInlineEditor<T> inlineEditor;
    /// Dual-axis overlay scrollbar state and drag interaction.
    private final OverlayBars scrollBars;
    /// Shared motion for the center columns and data rows.
    private final ScrollDriver driver;

    /// Returns this viewport's configured motion driver.
    @Override ScrollDriver scrollDriver() { return driver; }


    /// Logical horizontal travel.
    private final AxisScrollPosition horizontalPosition = new AxisScrollPosition(
            ScrollAxis.HORIZONTAL, () -> this.x, () -> 0, this::maxScrollX,
            () -> this.centerViewportWidth, this::centerWidth, v -> scrollTo(v, this.y));
    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.y, () -> 0, this::maxScrollY,
            () -> this.body, this::bodyContentHeight, v -> scrollTo(this.x, v));

    /// Visible header cells by original column index.
    private Map<Integer, Slot> headers = new HashMap<>();
    /// Visible data rows by business key.
    private Map<Object, Row> rows = new HashMap<>();
    /// Horizontal document coordinate of the center zone.
    private double x;
    /// Vertical document coordinate, excluding header.
    private double y;
    /// Viewport height available to rows.
    private float body;
    /// Viewport width available to columns.
    private float viewportWidth;
    /// Viewport width available to the scrollable center zone.
    private float centerViewportWidth;
    /// First intersecting index inside center columns.
    private int first;
    /// Exclusive upper bound inside center columns.
    private int limit;
    /// Optional horizontal stop policy.
    private @Nullable ScrollSnapPolicy snapPolicyX;
    /// Optional vertical stop policy.
    private @Nullable ScrollSnapPolicy snapPolicyY;
    /// Business identity of the focused row slot.
    private final FocusKey focusKey = new FocusKey(this, child -> {
        for (var entry : rows.entrySet()) {
            if (entry.getValue() == child) return entry.getKey();
        }
        return null;
    });

    /// Creates a table with a single selection and 32 dp rows.
    public VirtualTableWidget(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                        List<TableColumn<T>> columns) {
        this(items, key, columns, 32, new SelectionModel<>(SelectionMode.SINGLE));
    }

    /// Creates a delta-incremental table with a single selection and 32 dp rows.
    public VirtualTableWidget(ListDeltaSource<T> source, Function<? super T, ?> key,
                        List<TableColumn<T>> columns) {
        this(source, key, columns, 32, new SelectionModel<>(SelectionMode.SINGLE));
    }

    /// Creates a delta-incremental table with caller-owned selection and unique column identifiers.
    public VirtualTableWidget(ListDeltaSource<T> source, Function<? super T, ?> key,
                        List<TableColumn<T>> columns, float rowHeight, SelectionModel<Object> selection) {
        this(Objects.requireNonNull(source, "source").itemsSignal().map(s -> s), source,
                key, columns, rowHeight, selection);
    }

    /// Creates a table with caller-owned selection and unique column identifiers.
    public VirtualTableWidget(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                        List<TableColumn<T>> columns, float rowHeight, SelectionModel<Object> selection) {
        this(items, null, key, columns, rowHeight, selection);
    }

    /// Full table constructor accepting an optional incremental {@link ListDeltaSource}.
    private VirtualTableWidget(ReadableSignal<List<T>> items, @Nullable ListDeltaSource<T> deltaSource,
                         Function<? super T, ?> key, List<TableColumn<T>> columns,
                         float rowHeight, SelectionModel<Object> selection) {
        if (columns.isEmpty() || !(rowHeight > 0 && Float.isFinite(rowHeight))) {
            throw new IllegalArgumentException("Missing columns or invalid row height");
        }
        Objects.requireNonNull(items);
        Objects.requireNonNull(key);
        Objects.requireNonNull(selection);
        height = rowHeight;
        tierHeight = rowHeight;
        rowExtentPolicy = RowExtentPolicy.fixed(rowHeight);
        fixedRowHeight = rowHeight;
        rowExtents = null;
        columnLayout = new TableColumnLayout<>(columns);
        scrollBars = new OverlayBars(this, this::runtime,
                () -> new OverlayBars.Insets(height, columnLayout.leftWidth, columnLayout.rightWidth));
        rowModel = new TableSelectionModel<>(items, deltaSource, key, selection);
        headerSection = new TableHeaderSection<>(this, columnLayout);
        inlineEditor = new TableInlineEditor<>(this, columnLayout);
        focusable(true);
        driver = new ScrollDriver(this, DirtyDomain.LAYOUT, DirtyDomain.LAYOUT, () -> 0, this::isScrollDragSuppressed,
                () -> snapPolicyX == null ? ScrollSnapPolicy.NONE : snapPolicyX,
                () -> snapPolicyY == null ? ScrollSnapPolicy.NONE : snapPolicyY, this::scrollOne,
                (nextX, nextY) -> {
                    x = Math.clamp(nextX, 0, maxScrollX());
                    y = Math.clamp(nextY, 0, maxScrollY());
                }, (changedX, changedY) -> {
                    if (changedX) invalidateRows();
                });
        horizontalPosition.bindDriver(driver::overscrollX, (target, duration) -> animateTo(target, y, duration));
        verticalPosition.bindDriver(driver::overscrollY, (target, duration) -> animateTo(x, target, duration));
        onPointer(EventPhase.CAPTURING, this::pointerEvent);
        onPointer(EventPhase.AT_TARGET, this::pointerEvent);
        onKey(EventPhase.AT_TARGET, this::keyEvent);
        onKey(EventPhase.BUBBLING, this::editingKeyEvent);
    }

    /// Seeks the scrollable center and body together.
    @Override public void jumpTo(double hx, double vy) { scrollTo(hx, vy); }
    /// Settles both axes at the nearest configured stops.
    public VirtualTableWidget<T> snapToNearest() { checkMutation(); driver.snapToNearest(); return this; }
    /// Animates the center columns and body rows together.
    public VirtualTableWidget<T> animateTo(double horizontal, double vertical, Duration duration) { checkMutation(); driver.animateTo(horizontal, vertical, duration); return this; }
    /// Current horizontal document position.
    @Override public ScrollPosition horizontalScrollPosition() { return horizontalPosition; }
    /// Binds an optional horizontal controller for this viewport's lifetime.
    public VirtualTableWidget<T> horizontalController(@Nullable ScrollController controller) { checkMutation(); horizontalPosition.controller(controller); return this; }
    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }
    /// Binds an optional vertical controller for this viewport's lifetime.
    public VirtualTableWidget<T> verticalController(@Nullable ScrollController controller) { checkMutation(); verticalPosition.controller(controller); return this; }
    /// Replaces the input and physics policy.
    public final VirtualTableWidget<T> behavior(ScrollBehavior value) { checkMutation(); driver.behavior(value); return this; }
    /// Changes boundary response independently of snapping.
    public final VirtualTableWidget<T> physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }
    /// Limits snapped gestures to the nearest neighboring stop.
    public final VirtualTableWidget<T> scrollOne(boolean value) { setScrollOne(value); return this; }
    /// Sets whether unused travel may reach enclosing viewports.
    public final VirtualTableWidget<T> scrollChaining(boolean value) { return behavior(behavior().withScrollChaining(value)); }
    /// Sets whether touch drags may scroll.
    public final VirtualTableWidget<T> touchDragEnabled(boolean value) { return behavior(behavior().withTouchDragEnabled(value)); }
    /// Sets whether mouse and pen drags may scroll.
    public final VirtualTableWidget<T> pointerDragEnabled(boolean value) { return behavior(behavior().withPointerDragEnabled(value)); }
    /// Explicit horizontal stops, or null for continuous travel.
    public final @Nullable ScrollSnapPolicy snapPolicyX() { return snapPolicyX; }
    /// Sets or clears horizontal stops.
    public final VirtualTableWidget<T> snapPolicyX(@Nullable ScrollSnapPolicy value) { checkMutation(); snapPolicyX = value; return this; }
    /// Signed horizontal stretch beyond the logical boundary.
    public final double overscrollX() { return driver.overscrollX(); }
    /// Explicit vertical stops, or null for continuous travel.
    public final @Nullable ScrollSnapPolicy snapPolicyY() { return snapPolicyY; }
    /// Sets or clears vertical stops.
    public final VirtualTableWidget<T> snapPolicyY(@Nullable ScrollSnapPolicy value) { checkMutation(); snapPolicyY = value; return this; }
    /// Columns and the item source exclusively determine the child slots.
    @Override public VirtualTableWidget<T> children(WidgetSource... children) { throw new UnsupportedOperationException("Table slots are virtualized"); }
    /// Provides the table landmark.
    @Override public SemanticRole semanticRole() { return SemanticRole.TABLE; }
    /// Horizontal position for input versioning.
    @Override public double viewportOffsetX() { return x; }
    /// Vertical position for input versioning.
    @Override public double viewportOffsetY() { return y; }
    /// Current horizontal offset of the center scrollable zone.
    public double scrollX() { return x; }
    /// Current vertical offset.
    public double scrollY() { return y; }
    /// Returns the dynamic cursor shape for resize dividers.
    @Override protected CursorShape pointerCursor(CursorShape fallback) {
        return headerSection.hoverCursor() != CursorShape.DEFAULT ? headerSection.hoverCursor() : fallback;
    }

    /// Clamps to the document at measurement time.
    public VirtualTableWidget<T> scrollTo(double horizontal, double vertical) {
        checkMutation();
        if (!Double.isFinite(horizontal) || !Double.isFinite(vertical)) throw new IllegalArgumentException("Nonfinite offset");
        driver.cancelMotion();
        if (x != horizontal) invalidateRows();
        x = Math.max(0, horizontal);
        y = Math.max(0, vertical);
        horizontalPosition.notifyMetricsChanged();
        verticalPosition.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Scrolls by logical distances.
    public VirtualTableWidget<T> scrollBy(double dx, double dy) { return scrollTo(x + dx, y + dy); }
    /// Configures vertical overlay scrollbar visibility.
    public VirtualTableWidget<T> verticalScrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        scrollBars.verticalPolicy(policy);
        return this;
    }
    /// Configures horizontal overlay scrollbar visibility.
    public VirtualTableWidget<T> horizontalScrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        scrollBars.horizontalPolicy(policy);
        return this;
    }
    /// Configures both vertical and horizontal overlay scrollbar policies.
    public VirtualTableWidget<T> scrollBarPolicy(ScrollBarPolicy policy) { verticalScrollBarPolicy(policy); return horizontalScrollBarPolicy(policy); }
    /// Current row selection.
    public SelectionModel<Object> selection() { return rowModel.selection(); }
    /// Committed row keys including offscreen rows.
    public @Unmodifiable List<Object> visualKeys() { return rowModel.order(); }
    /// Primary active sort specification, or {@link SortDirection#NONE} when unsorted.
    public SortSpec sortSpec() { return headerSection.sortSpec(); }
    /// Active multi-column sort specifications in priority order.
    public @Unmodifiable List<SortSpec> sortSpecs() { return headerSection.sortSpecs(); }
    /// Requests a single-column stable sort at the next structural phase.
    public VirtualTableWidget<T> sortBy(SortSpec spec) { checkMutation(); headerSection.sortBy(spec); return this; }
    /// Requests a multi-column stable sort at the next structural phase.
    public VirtualTableWidget<T> sortBy(List<SortSpec> specs) { checkMutation(); headerSection.sortBy(specs); return this; }
    /// Registers a listener notified when column display order changes.
    public VirtualTableWidget<T> onColumnOrderChange(@Nullable Consumer<@Unmodifiable List<String>> listener) { checkMutation(); columnLayout.onOrderChange(listener); return this; }
    /// Registers a listener notified when any column width changes.
    public VirtualTableWidget<T> onColumnWidthChange(@Nullable BiConsumer<String, Float> listener) { checkMutation(); columnLayout.onWidthChange(listener); return this; }
    /// Current width in logical pixels.
    public float columnWidth(String id) { return columnLayout.columnWidth(id); }
    /// Resizes a mutable column within the configured limits.
    public void resizeColumn(String id, float width) { checkMutation(); columnLayout.resizeColumn(id, width, this::onColumnLayoutChanged); }
    /// Shows or hides a column at runtime without rebuilding the table.
    public VirtualTableWidget<T> setColumnVisible(String id, boolean nextVisible) {
        checkMutation();
        columnLayout.setColumnVisible(id, nextVisible, () -> inlineEditor.cancelIfEditing(id), this::onColumnLayoutChanged);
        return this;
    }
    /// Returns whether the specified column is currently visible.
    public boolean isColumnVisible(String id) { return columnLayout.isColumnVisible(id); }
    /// Returns the immutable set of currently hidden column identifiers.
    public @Unmodifiable Set<String> hiddenColumns() { return columnLayout.hiddenColumns(); }
    /// Changes a column's horizontal pin zone at runtime.
    public VirtualTableWidget<T> pinColumn(String id, ColumnPin pin) { checkMutation(); columnLayout.pinColumn(id, pin, this::onColumnLayoutChanged); return this; }
    /// Returns the current horizontal pin zone for the specified column.
    public ColumnPin columnPin(String id) { return columnLayout.columnPin(id); }
    /// Moves a column to {@code targetIndexInZone} (zero-based, clamped) within its current pin zone.
    public VirtualTableWidget<T> reorderColumn(String columnId, int targetIndexInZone) { checkMutation(); columnLayout.reorderColumn(columnId, targetIndexInZone, this::onColumnLayoutChanged); return this; }
    /// Returns all column identifiers grouped by pin zone in their current relative display order.
    public @Unmodifiable List<String> columnOrder() { return columnLayout.columnOrder(); }
    /// Measures header text and realized visible cells in {@code id}, resizing within its bounds.
    public VirtualTableWidget<T> autoFitColumn(String id) {
        checkMutation();
        var realized = new ArrayList<Map<Integer, Slot>>(rows.size());
        for (var row : rows.values()) realized.add(row.cells);
        columnLayout.autoFitColumn(id, realized, resolveFontChain(),
                () -> isMounted() ? runtime().textLayoutEngine() : new TextLayoutEngine(),
                this::onColumnLayoutChanged);
        return this;
    }
    /// Whether newer data requires moving rows on release.
    public boolean hasPendingReorder() { return rowModel.hasPendingReorder(); }
    /// Keeps the current visual order until all outstanding locks and pointer presses end.
    @Override public OrderLock freezeVisualOrder() { checkMutation(); rowModel.incrementLocks(); return new OrderLock(); }
    /// Currently edited cell coordinate, or {@code null} when not editing.
    public @Nullable CellCoord editingCell() { return inlineEditor.editingCell(); }
    /// Reactive signal reporting the currently edited cell coordinate.
    public ReadableSignal<@Nullable CellCoord> editingCellSignal() { return inlineEditor.editingCellSignal(); }
    /// Configures whether clicking outside the active editor commits ({@code true}) or cancels ({@code false}).
    public VirtualTableWidget<T> commitOnBlur(boolean enabled) { checkMutation(); inlineEditor.commitOnBlur(enabled); return this; }
    /// Opens an inline editor for {@code (rowKey, columnId)}, acquiring an automatic {@link OrderLock}.
    public boolean startEditing(Object rowKey, String columnId) {
        checkMutation();
        return inlineEditor.startEditing(rowKey, columnId, rowModel.rowPositions(), rowModel.data(),
                rowIdx -> scrollCellIntoView(rowIdx, columnLayout.index(columnId)),
                rowKeyToMark -> {
                    @Nullable Row row = rows.get(rowKeyToMark);
                    if (row != null) row.markDirty(DirtyDomain.LAYOUT);
                });
    }
    /// Commits the active cell edit, releases its {@link OrderLock}, and returns focus to the table.
    public void commitEdit() { checkMutation(); inlineEditor.finishEdit(true, rows); }
    /// Cancels the active cell edit without invoking {@link CellEditContext#onCommit(Runnable)}.
    public void cancelEdit() { checkMutation(); inlineEditor.finishEdit(false, rows); }

    /// Idempotent visual lock owned by this table.
    @NotNullByDefault
    public final class OrderLock implements VisualOrderFreezeable.VisualOrderLock {
        /// Whether the lock still counts.
        private boolean held = true;
        /// Created only when the lock count increases.
        private OrderLock() {}
        /// Reconciles at the next commit if this was the final lock.
        @Override public void close() {
            if (!held) return;
            if (isMounted()) runtime().checkThread();
            held = false;
            rowModel.decrementLocks(VirtualTableWidget.this);
        }
    }

    /// Configures the header bar height (or per-tier height for grouped headers) before mounting.
    public VirtualTableWidget<T> headerHeight(float headerHeight) {
        checkBeforeMount();
        if (!Float.isFinite(headerHeight) || headerHeight <= 0f) {
            throw new IllegalArgumentException("headerHeight must be finite and > 0");
        }
        tierHeight = headerHeight;
        int depth = groupedHeader == null ? 1 : groupedHeader.depth();
        height = tierHeight * depth;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Attaches a multi-level {@link GroupedHeaderLayout} matching this table's leaf columns.
    public VirtualTableWidget<T> groupedHeader(GroupedHeaderLayout<T> headerLayout) {
        checkBeforeMount();
        Objects.requireNonNull(headerLayout, "headerLayout");
        if (headerLayout.leaves().size() != columnLayout.columns().size()) {
            throw new IllegalArgumentException("Grouped header leaf count must match table column count");
        }
        groupedHeader = headerLayout;
        height = tierHeight * headerLayout.depth();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the total rendered header height (spanning all tiers for grouped headers).
    public float headerHeight() {
        return height;
    }

    /// Returns the active {@link GroupedHeaderLayout}, or {@code null} for flat single-tier headers.
    public @Nullable GroupedHeaderLayout<T> groupedHeaderLayout() {
        return groupedHeader;
    }

    /// Computes dynamic table-local bounds for a grouped header cell, or {@code null} when all
    /// descendant leaf columns are currently hidden.
    public @Nullable Rect groupHeaderBounds(String groupId) {
        if (groupedHeader == null) return null;
        for (var group : groupedHeader.groups()) {
            if (group.id().equals(groupId)) {
                return groupedHeader.computeGroupBounds(group, columnLayout, viewportWidth, x, tierHeight);
            }
        }
        return null;
    }

    /// Creates a table supporting multi-level nested {@link TableColumnGroup} headers.
    public static <T> VirtualTableWidget<T> grouped(
            ListDeltaSource<T> source,
            Function<? super T, ?> key,
            List<? extends TableColumnNode<T>> columnNodes,
            float rowHeight,
            SelectionModel<Object> selection
    ) {
        var headerLayout = new GroupedHeaderLayout<T>(columnNodes);
        var table = new VirtualTableWidget<>(source, key, headerLayout.leaves(), rowHeight, selection);
        return table.groupedHeader(headerLayout);
    }

    /// Configures fixed or variable row height policy before mounting.
    public VirtualTableWidget<T> rowExtentPolicy(RowExtentPolicy<T> policy) {
        checkBeforeMount();
        rowExtentPolicy = Objects.requireNonNull(policy, "policy");
        if (policy instanceof RowExtentPolicy.Fixed<T> fixed) {
            fixedRowHeight = fixed.rowHeight();
            rowExtents = null;
        } else {
            rowExtents = VariableExtentIndex.EMPTY;
        }
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures vertical overscan realization distance in logical pixels.
    public VirtualTableWidget<T> overscanExtent(float overscan) {
        checkMutation();
        if (!Float.isFinite(overscan) || overscan < 0f) {
            throw new IllegalArgumentException("overscanExtent must be finite and >= 0");
        }
        overscanExtent = overscan;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the active {@link VirtualPrefetchPolicy}.
    public VirtualPrefetchPolicy prefetchPolicy() {
        return prefetch.policy();
    }

    /// Configures direction-aware idle prefetching (defaults to {@link VirtualPrefetchPolicy#DISABLED}).
    public VirtualTableWidget<T> prefetchPolicy(VirtualPrefetchPolicy policy) {
        checkMutation();
        prefetch.policy(Objects.requireNonNull(policy, "policy"));
        if (isMounted()) markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns read-only prefetch telemetry for this table.
    public VirtualPrefetchStats prefetchStats() {
        return prefetch.stats();
    }

    /// Reports whether this table allocated a {@link VariableExtentIndex} (false for fixed-height mode).
    public boolean hasVariableExtentIndex() {
        return rowExtents != null;
    }

    /// Rebuilds the variable row extent index directly from {@link TableSelectionModel#order()}.
    private VariableExtentIndex syncRowExtents(@Nullable VariableExtentIndex previous) {
        var varPolicy = (RowExtentPolicy.Variable<T>) rowExtentPolicy;
        var order = rowModel.order();
        if (order.isEmpty()) return VariableExtentIndex.EMPTY;
        var data = rowModel.data();
        var hint = varPolicy.heightHint();
        return VariableExtentIndex.rebuild(
                order,
                k -> k,
                varPolicy.estimatedRowHeight(),
                hint == null ? null : k -> {
                    @Nullable T item = data.get(k);
                    return item == null ? varPolicy.estimatedRowHeight() : hint.applyAsFloat(item);
                },
                previous
        );
    }

    /// Logical top offset of {@code rowIdx} relative to the start of the scrollable body.
    private double rowTop(int rowIdx) {
        return rowExtents == null ? rowIdx * (double) fixedRowHeight : rowExtents.top(rowIdx);
    }

    /// Logical height of {@code rowIdx}.
    private float rowHeightAt(int rowIdx) {
        return rowExtents == null ? fixedRowHeight : rowExtents.extentAt(rowIdx);
    }

    /// Row index intersecting body coordinate {@code coord}, or {@code -1} if negative.
    private int rowIndexAt(double coord) {
        if (coord < 0d) return -1;
        return rowExtents == null ? (int) Math.floor(coord / fixedRowHeight) : rowExtents.indexAt(coord);
    }

    /// Invalidates realized row windows and requests layout after any column geometry mutation.
    private void onColumnLayoutChanged() {
        if (rowExtents != null) {
            variableWidthsDirty = true;
        }
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Invalidates horizontal windows without reconstructing retained cells.
    private void invalidateRows() {
        boolean ticking = isMounted() && runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION;
        for (var row : rows.values()) {
            if (ticking) runtime().invalidateTickerOwner(row, DirtyDomain.LAYOUT);
            else row.markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Scrolls a target row and (if unpinned) column completely into view.
    private void scrollCellIntoView(int rowIdx, int colIdx) {
        double top = rowTop(rowIdx);
        float rh = rowHeightAt(rowIdx);
        double nextY = body > 0 ? (top < y ? top : Math.max(y, top + rh - body)) : y;
        double nextX = columnLayout.scrollXIntoView(colIdx, x, centerViewportWidth);
        scrollTo(nextX, nextY);
    }

    /// Scrolls row {@code rowIdx} completely into vertical view.
    private void scrollRowIntoView(int rowIdx) {
        double top = rowTop(rowIdx);
        float rh = rowHeightAt(rowIdx);
        scrollTo(x, top < y ? top : Math.max(y, top + rh - body));
    }

    /// Total width of the horizontally scrolling center column zone.
    private double centerWidth() { return columnLayout.centerWidth; }
    /// Maximum horizontal scroll offset of the center scrollable zone.
    private double maxScrollX() { return Math.max(0d, columnLayout.centerWidth - centerViewportWidth); }
    /// Total height of data rows excluding the fixed header.
    private double bodyContentHeight() {
        return rowExtents == null
                ? rowModel.order().size() * (double) fixedRowHeight
                : rowExtents.totalExtent();
    }
    /// Maximum vertical scroll offset of the data body.
    private double maxScrollY() { return Math.max(0d, bodyContentHeight() - body); }

    /// Tracks input changes and active theme updates without reordering during scrolling.
    @Override protected void onMount() {
    super.onMount();
        horizontalPosition.mount(runtime(), v -> x = Math.max(0, v));
        verticalPosition.mount(runtime(), v -> y = Math.max(0, v));
        watchLayout(() -> {
            @Nullable var deltaSrc = rowModel.deltaSource();
            if (deltaSrc != null) deltaSrc.deltaSignal().get();
            else rowModel.items().get();
            headerSection.sortsSignal().get();
            rowModel.refresh().get();
        });
        watchPaint(() -> {
            inlineEditor.editingCellSignal().get();
            Theme.from(environment());
        });
    }

    /// Cancels any pending deferred prefetch while hibernated.
    @Override protected void onDeactivate() {
        resumePrefetchOnActivate = prefetch.isDeferredPending();
        prefetch.cancel();
    }

    /// Resumes interrupted deferred prefetch when returning to visibility.
    @Override protected void onActivate(EffectScope activeScope) {
        if (resumePrefetchOnActivate) {
            resumePrefetchOnActivate = false;
            prefetch.scheduleIdlePrefetch(this);
        }
    }

    /// Forgets retired slots and releases any held edit lock safely on unmount.
    @Override protected void onUnmount() {
        resumePrefetchOnActivate = false;
        prefetch.reset();
        driver.onUnmount();
        rowModel.onUnmount();
        headerSection.resetOnUnmount();
        inlineEditor.onUnmount();
        scrollBars.reset();
        horizontalPosition.unmount();
        verticalPosition.unmount();
        rows.clear();
        headers.clear();
        clearGenerated();
    }

    /// Updates live values even when associated row movements are deferred.
    @Override protected void onReconcile() {
        if (!rowModel.reconcile(this, columnLayout, headerSection.sortSpecs())) return;
        @Nullable var updatedKeys = rowModel.lastUpdatedKeys();
        if (rowExtents != null) {
            int appended = rowModel.lastAppendedCount();
            if (appended > 0) {
                var varPolicy = (RowExtentPolicy.Variable<T>) rowExtentPolicy;
                var order = rowModel.order();
                int start = order.size() - appended;
                var hint = varPolicy.heightHint();
                var extents = rowExtents;
                for (int i = start; i < order.size(); i++) {
                    var k = order.get(i);
                    @Nullable T item = rowModel.value(k);
                    float est = (hint == null || item == null) ? varPolicy.estimatedRowHeight()
                            : hint.applyAsFloat(item);
                    extents = extents.append(k, Float.isFinite(est) && est >= 0f ? est : varPolicy.estimatedRowHeight());
                }
                rowExtents = extents;
            } else if (updatedKeys == null) {
                rowExtents = syncRowExtents(rowExtents);
            }
        }
        Signal.batch(() -> {
            if (updatedKeys != null) {
                for (var id : updatedKeys) {
                    @Nullable var row = rows.get(id);
                    if (row == null) continue;
                    int idx = rowModel.rowIndex(id);
                    if (idx >= 0) {
                        updateRow(row.binding, rowModel.value(id), idx);
                        if (rowExtents != null) row.markDirty(DirtyDomain.LAYOUT);
                    }
                }
            } else {
                for (var entry : rows.entrySet()) {
                    var id = entry.getKey();
                    int idx = rowModel.rowIndex(id);
                    if (idx >= 0) updateRow(entry.getValue().binding, rowModel.value(id), idx);
                }
            }
        });
    }

    /// Accessible cell with a clipped presentation.
    @NotNullByDefault
    static final class Slot extends ContainerWidget {
        /// Role of this heading or data field.
        private final SemanticRole role;
        /// Whether this slot currently hosts an inline editor widget.
        final boolean editing;
        /// Whether this slot was built with an opaque pinned background.
        final boolean pinned;

        /// Clips the supplied content to its column.
        Slot(SemanticRole role, BoxWidget box, boolean editing, boolean pinned) {
            this.role = role;
            this.editing = editing;
            this.pinned = pinned;
            children(box.clipContent(true));
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        /// Native table cell role.
        @Override public SemanticRole semanticRole() { return role; }
    }

    /// Alpha-composites {@code overlay} over {@code base} so pinned selected cells stay strictly opaque.
    private static Color blendOpaque(Color base, Color overlay) {
        if (overlay.alpha() <= 0f) return base;
        if (overlay.alpha() >= 1f) return overlay;
        var b = base.toLinearSRGB();
        var o = overlay.toLinearSRGB();
        float a = o.alpha(), inv = 1f - a;
        return Color.linearSRGB(o.c0() * a + b.c0() * inv, o.c1() * a + b.c1() * inv,
                o.c2() * a + b.c2() * inv, 1f).toSRGB();
    }

    /// A visible business row owns signals shared by its currently visible cells.
    @NotNullByDefault
    private final class Row extends ContainerWidget {
        /// Persistent selection identity.
        private final Object id;
        /// Mutable source forwarded read-only to cells.
        private final RowBinding<T> binding;
        /// Per-row selection signal so selection updates only affect matching rows.
        private final ReadableBooleanSignal selected;
        /// Only the visible field wrappers remain attached.
        private Map<Integer, Slot> cells = new HashMap<>();

        /// Binds the current row snapshot.
        Row(int i) {
            id = rowModel.order().get(i);
            binding = VirtualTableWidget.this.bindRow(rowModel.value(id), i);
            var keys = rowModel.selection().selectedKeys();
            selected = Signal.computedBoolean(() -> keys.get().contains(id));
        }

        /// Tracks selection membership changes to update semantics without forcing layout.
        @Override protected void onMount() {
    super.onMount();
            boolean[] last = {selected.peek()};
            watchPaintChange(() -> {
                boolean next = selected.get();
                if (next == last[0]) return false;
                last[0] = next;
                return true;
            });
        }

        /// Announces a table row.
        @Override public SemanticRole semanticRole() { return SemanticRole.ROW; }

        /// Projects selection independently of keyboard focus without reactive tracking.
        @Override public int semanticFlags(@Nullable PartId part) {
            return rowModel.selection().selectedKeys().peek().contains(id) ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Creates vertically centered padded cell content or mounts the active inline editor.
        private Slot cell(int column, boolean isEditing, boolean isPinned) {
            if (isEditing) {
                @Nullable Slot editorSlot = inlineEditor.createEditorSlot(isPinned);
                if (editorSlot != null) return editorSlot;
            }
            var child = columnLayout.column(column).cellBuilder().apply(binding.value(), binding.index()).materialize();
            var content = org.glavo.oruto.core.widgets.RowWidget.create()
                    .crossAxisAlignment(CrossAxisAlignment.CENTER).children(child);
            var box = BoxWidget.create().child(content).style(s -> s.paddingInline(10).bind(StyleKey.BACKGROUND, () -> {
                var palette = Theme.from(environment()).palette();
                boolean isSelected = selected.get();
                if (isPinned) {
                    return Brush.solid(isSelected
                            ? blendOpaque(palette.surface(), palette.selectionFill())
                            : palette.surface());
                }
                return Brush.solid(isSelected ? palette.selectionFill() : Color.TRANSPARENT);
            }));
            return new Slot(SemanticRole.CELL, box, false, isPinned);
        }

        /// Retains visible cells in z-order: center scrollable first, then left pinned, then right pinned.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            var next = new LinkedHashMap<Integer, Slot>();
            runtime().withVirtualization(this, scope -> {
                for (int k = first; k < limit; k++) {
                    int col = columnLayout.centerCols[k];
                    boolean isEdit = inlineEditor.isEditingCell(id, col);
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || old.pinned ? cell(col, isEdit, false) : old);
                }
                for (int col : columnLayout.leftCols) {
                    boolean isEdit = inlineEditor.isEditingCell(id, col);
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || !old.pinned ? cell(col, isEdit, true) : old);
                }
                for (int col : columnLayout.rightCols) {
                    boolean isEdit = inlineEditor.isEditingCell(id, col);
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || !old.pinned ? cell(col, isEdit, true) : old);
                }
                if (!children().equals(List.copyOf(next.values()))) {
                    scope.slots(next.values().toArray(Widget[]::new));
                }
            });
            cells = next;
            if (rowExtents == null) {
                columnLayout.placeZonedColumns(cx, cells, first, limit, viewportWidth, fixedRowHeight,
                        horizontalPosition.visualOffset());
                return LayoutMetrics.of(constraints.maxWidth(), fixedRowHeight);
            }
            var varPolicy = (RowExtentPolicy.Variable<T>) rowExtentPolicy;
            float minH = varPolicy.minRowHeight();
            float maxH = varPolicy.maxRowHeight();
            float rightStart = Math.max(columnLayout.leftWidth, viewportWidth - columnLayout.rightWidth);
            double visualX = horizontalPosition.visualOffset();
            float rowH = minH;
            for (int k = first; k < limit; k++) {
                int col = columnLayout.centerCols[k];
                @Nullable var slot = cells.get(col);
                if (slot == null) continue;
                var m = cx.layout(slot, new BoxConstraints(columnLayout.widths[col], columnLayout.widths[col], minH, maxH), false);
                rowH = Math.max(rowH, m.height());
                cx.place(slot, columnLayout.leftWidth + (float) (columnLayout.centerEdges[k] - visualX), 0);
            }
            for (int k = 0; k < columnLayout.leftCols.length; k++) {
                int col = columnLayout.leftCols[k];
                @Nullable var slot = cells.get(col);
                if (slot == null) continue;
                var m = cx.layout(slot, new BoxConstraints(columnLayout.widths[col], columnLayout.widths[col], minH, maxH), false);
                rowH = Math.max(rowH, m.height());
                cx.place(slot, (float) columnLayout.leftEdges[k], 0);
            }
            for (int k = 0; k < columnLayout.rightCols.length; k++) {
                int col = columnLayout.rightCols[k];
                @Nullable var slot = cells.get(col);
                if (slot == null) continue;
                var m = cx.layout(slot, new BoxConstraints(columnLayout.widths[col], columnLayout.widths[col], minH, maxH), false);
                rowH = Math.max(rowH, m.height());
                cx.place(slot, rightStart + (float) columnLayout.rightEdges[k], 0);
            }
            return LayoutMetrics.of(constraints.maxWidth(), Math.clamp(rowH, minH, maxH));
        }
    }

    /// Computes visible windows in double precision before placement.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float h = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        viewportWidth = w;
        body = Math.max(0, h - height);
        centerViewportWidth = Math.max(0f, w - columnLayout.leftWidth - columnLayout.rightWidth);
        var order = rowModel.order();
        if (rowExtents != null) {
            if (variableWidthsDirty || rowExtents.size() != order.size()) {
                rowExtents = syncRowExtents(variableWidthsDirty ? null : rowExtents);
                variableWidthsDirty = false;
            }
        }
        x = Math.min(x, maxScrollX());
        y = Math.min(y, maxScrollY());
        first = columnLayout.visibleCenterStart(x);
        limit = columnLayout.visibleCenterLimit(x, centerViewportWidth, first);
        int start;
        int end;
        int visStart;
        int visEnd;
        boolean prefetchEnabled = prefetch.policy().enabled();
        boolean deferredPass = prefetch.consumeDeferredPass();
        prefetch.observeScroll(y, runtime().frameTimeNanos());
        double contentH = rowExtents == null ? order.size() * (double) fixedRowHeight : rowExtents.totalExtent();
        var prefetchWindow = prefetchEnabled ? prefetch.computeWindow(y, body, overscanExtent, contentH) : null;
        @Nullable Object anchorKey = null;
        double anchorOffset = 0d;
        if (rowExtents == null) {
            visStart = (int) (y / fixedRowHeight);
            visEnd = body == 0 || w == 0 ? visStart : Math.min(order.size(), (int) Math.ceil((y + body) / fixedRowHeight));
            if (prefetchWindow == null) {
                start = visStart;
                end = visEnd;
            } else {
                start = body == 0 || w == 0 ? 0 : Math.clamp((int) (prefetchWindow.leadingKeepStart() / fixedRowHeight), 0, order.size());
                end = body == 0 || w == 0 ? 0 : Math.min(order.size(), (int) Math.ceil(prefetchWindow.trailingKeepEnd() / fixedRowHeight));
            }
        } else {
            int anchorIdx = order.isEmpty() ? 0 : Math.min(order.size() - 1, rowExtents.indexAt(y));
            if (!order.isEmpty()) {
                anchorKey = order.get(anchorIdx);
                anchorOffset = rowExtents.top(anchorIdx) - y;
            }
            if (body == 0 || w == 0 || order.isEmpty()) {
                start = end = visStart = visEnd = 0;
            } else {
                visStart = rowExtents.indexAt(y);
                visEnd = rowEndFor(y + body, visStart);
                double lead = prefetchWindow == null ? Math.max(0d, y - overscanExtent) : prefetchWindow.leadingKeepStart();
                double trail = prefetchWindow == null ? y + body + overscanExtent : prefetchWindow.trailingKeepEnd();
                start = rowExtents.indexAt(lead);
                end = rowEndFor(trail, start);
            }
        }
        final int winStart = start;
        final int winEnd = end;
        final int visibleStart = visStart;
        final int visibleEnd = visEnd;
        final int travelDir = prefetchWindow == null ? 1 : prefetchWindow.direction();
        final int[] prefetchedNow = new int[1];
        final boolean[] prefetchMissing = new boolean[1];
        var nextRows = new LinkedHashMap<Object, Row>();
        var nextHeaders = new LinkedHashMap<Integer, Slot>();
        runtime().withVirtualization(this, scope -> {
            var slots = new ArrayList<Widget>();
            if (prefetchWindow == null) {
                for (int i = winStart; i < winEnd; i++) {
                    var id = order.get(i);
                    @Nullable Row row = rows.get(id);
                    if (row == null) row = new Row(i);
                    nextRows.put(id, row);
                    slots.add(row);
                }
            } else {
                for (int i = visibleStart; i < visibleEnd; i++) {
                    var id = order.get(i);
                    if (rows.containsKey(id)) prefetch.recordVisibleHit(id);
                }
                var additions = new HashMap<Object, Row>();
                for (int i = visibleStart; i < visibleEnd; i++) {
                    var id = order.get(i);
                    if (!rows.containsKey(id)) additions.put(id, new Row(i));
                }
                if (deferredPass) {
                    int idleBudget = prefetch.policy().idleBudgetPerFrame();
                    if (travelDir >= 0) {
                        for (int i = visibleEnd; i < winEnd && idleBudget > 0; i++) {
                            if (tryPrefetchTableRow(i, additions)) { idleBudget--; prefetchedNow[0]++; }
                        }
                        for (int i = visibleStart - 1; i >= winStart && idleBudget > 0; i--) {
                            if (tryPrefetchTableRow(i, additions)) { idleBudget--; prefetchedNow[0]++; }
                        }
                    } else {
                        for (int i = visibleStart - 1; i >= winStart && idleBudget > 0; i--) {
                            if (tryPrefetchTableRow(i, additions)) { idleBudget--; prefetchedNow[0]++; }
                        }
                        for (int i = visibleEnd; i < winEnd && idleBudget > 0; i++) {
                            if (tryPrefetchTableRow(i, additions)) { idleBudget--; prefetchedNow[0]++; }
                        }
                    }
                }
                for (int i = winStart; i < winEnd; i++) {
                    var id = order.get(i);
                    @Nullable Row row = rows.get(id);
                    if (row == null) row = additions.get(id);
                    if (row != null) {
                        nextRows.put(id, row);
                        slots.add(row);
                    } else if (i < visibleStart || i >= visibleEnd) {
                        prefetchMissing[0] = true;
                    }
                }
            }
            for (int k = first; k < limit; k++) {
                int col = columnLayout.centerCols[k];
                @Nullable Slot head = headers.get(col);
                if (head == null || head.pinned) head = headerSection.createHeaderSlot(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            for (int col : columnLayout.leftCols) {
                @Nullable Slot head = headers.get(col);
                if (head == null || !head.pinned) head = headerSection.createHeaderSlot(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            for (int col : columnLayout.rightCols) {
                @Nullable Slot head = headers.get(col);
                if (head == null || !head.pinned) head = headerSection.createHeaderSlot(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            if (!children().equals(slots)) scope.slots(slots.toArray(Widget[]::new));
        });
        headers = nextHeaders;
        rows = nextRows;
        if (prefetchEnabled) prefetch.retainPrefetched(rows::containsKey);
        if (focusKey.value() != null) focusKey.realized(runtime(), rows.get(focusKey.value()));
        if (rowExtents == null) {
            double visualY = verticalPosition.visualOffset();
            for (var row : rows.values()) {
                int idx = row.binding.index().peek();
                cx.layout(row, BoxConstraints.tightFor(w, fixedRowHeight), false);
                cx.place(row, 0, (float) (height + idx * (double) fixedRowHeight - visualY));
            }
        } else {
            var varPolicy = (RowExtentPolicy.Variable<T>) rowExtentPolicy;
            float minH = varPolicy.minRowHeight();
            float maxH = varPolicy.maxRowHeight();
            for (var row : rows.values()) {
                int idx = row.binding.index().peek();
                var m = cx.layout(row, new BoxConstraints(w, w, minH, maxH), false);
                rowExtents.setMeasuredExtent(idx, m.height());
            }
            // Anchor-stable scroll compensation: keep anchor row pinned at identical viewport Y.
            if (anchorKey != null && y > 0d) {
                @Nullable Integer newAnchorIdx = rowExtents.indexOf(anchorKey);
                if (newAnchorIdx != null) {
                    y = Math.clamp(rowExtents.top(newAnchorIdx) - anchorOffset, 0d, maxScrollY());
                }
            }
            double visualY = y + driver.overscrollY();
            for (var row : rows.values()) {
                int idx = row.binding.index().peek();
                cx.place(row, 0, (float) (height + rowExtents.top(idx) - visualY));
            }
        }
        if (groupedHeader == null || groupedHeader.depth() <= 1) {
            columnLayout.placeZonedColumns(cx, headers, first, limit, viewportWidth, height,
                    horizontalPosition.visualOffset());
        } else {
            VirtualTableHeaderLayout.placeGroupedHeaders(cx, groupedHeader, columnLayout, headers,
                    first, limit, viewportWidth, horizontalPosition.visualOffset(), tierHeight);
        }
        if (prefetchEnabled && prefetchMissing[0] && (!deferredPass || prefetchedNow[0] > 0)) {
            prefetch.scheduleIdlePrefetch(this);
        }
        horizontalPosition.notifyMetricsChanged();
        verticalPosition.notifyMetricsChanged();
        return LayoutMetrics.of(w, h);
    }

    /// Computes exclusive end index for a bottom offset in variable-height mode.
    private int rowEndFor(double bottomLimit, int start) {
        if (rowExtents == null) return start;
        var order = rowModel.order();
        double cursor = rowExtents.top(start);
        int end = start;
        while (end < order.size() && cursor < bottomLimit) {
            cursor += rowExtents.extentAt(end);
            end++;
        }
        return end;
    }

    /// Materializes a single off-screen prefetch table row when missing.
    private boolean tryPrefetchTableRow(int index, Map<Object, Row> additions) {
        var id = rowModel.order().get(index);
        if (rows.containsKey(id) || additions.containsKey(id)) return false;
        additions.put(id, new Row(index));
        prefetch.markPrefetched(id);
        return true;
    }

    /// Paints header chrome, pinned dividers/shadows, reorder cue, border, and dual scrollbars.
    @Override public void paintOverlay(Canvas canvas, Rect bounds) {
        var palette = Theme.from(environment()).palette();
        double maxX = maxScrollX();
        headerSection.paintOverlay(canvas, bounds, height, first, limit, x,
                horizontalPosition.visualOffset(), maxX, palette, this::resolveFontChain);
        if (groupedHeader != null && groupedHeader.depth() > 1 && !bounds.isEmpty()) {
            VirtualTableHeaderLayout.paintGroupedOverlay(canvas, groupedHeader, columnLayout,
                    viewportWidth, horizontalPosition.visualOffset(), tierHeight, palette);
        }
        scrollBars.paint(canvas, bounds);
        if (!bounds.isEmpty()) {
            canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(0.5f, 0.5f), CornerRadii.ZERO),
                    1, Brush.solid(palette.borderSubtle()));
        }
    }

    /// Resolves the inherited font chain without throwing on fontless headless platforms.
    private @Nullable FontFallbackChain resolveFontChain() {
        return VirtualTableHeaderLayout.resolveFontChain(environment());
    }

    /// Package-private bridge accessors for {@link VirtualTableInteraction}.
    float viewportWidth() { return viewportWidth; }
    float bodyHeight() { return body; }
    float pageRowHeight() {
        return rowExtents == null ? fixedRowHeight
                : Math.max(1f, ((RowExtentPolicy.Variable<T>) rowExtentPolicy).estimatedRowHeight());
    }
    int rowIndexAtCoord(double coord) { return rowIndexAt(coord); }
    void scrollRowIntoViewInternal(int rowIdx) { scrollRowIntoView(rowIdx); }
    void onColumnLayoutChangedInternal() { onColumnLayoutChanged(); }
    void repaintInteraction() {
        if (isMounted()) {
            var phase = runtime().currentPhase();
            if (phase != CommitPhase.IDLE && phase != CommitPhase.EVENT_BATCH
                    && phase != CommitPhase.POST_COMMIT_EFFECTS) return;
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Direct manipulation of chrome or an editor takes precedence over body scrolling.
    private boolean isScrollDragSuppressed(int id) {
        return scrollBars.isDragging(id) || headerSection.isDraggingPointer(id)
                || inlineEditor.isEditorPointer(id);
    }

    /// Handles presses in viewport coordinates via {@link VirtualTableInteraction}.
    private void pointerEvent(RoutedEventContext<PointerEvent> cx) {
        VirtualTableInteraction.pointerEvent(this, cx, columnLayout, rowModel, headerSection, inlineEditor, scrollBars);
    }

    /// Handles keyboard navigation, Escape header-reorder cancel, and F2 inline edit entry.
    private void keyEvent(RoutedEventContext<KeyEvent> cx) {
        VirtualTableInteraction.keyEvent(this, cx, columnLayout, rowModel, headerSection, inlineEditor);
    }

    /// Intercepts Escape, Enter, and Tab/Shift+Tab bubbling out of an active inline cell editor.
    private void editingKeyEvent(RoutedEventContext<KeyEvent> cx) {
        inlineEditor.handleEditingKeyEvent(cx, this::cancelEdit, this::commitEdit,
                delta -> inlineEditor.stepEditCell(delta, rowModel.order(), rowModel.rowPositions(),
                        rowModel.selection()::selectSingle, this::commitEdit, this::startEditing));
    }

    /// Continues vertical traversal in visual row order.
    @Override public boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin) {
        return rowModel.moveVirtualFocus(this, focusKey, rows, direction, origin, this::scrollRowIntoView);
    }
}
