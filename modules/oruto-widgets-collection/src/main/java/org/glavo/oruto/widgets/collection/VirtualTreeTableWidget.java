package org.glavo.oruto.widgets.collection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Hierarchical virtualized tree-table composing the shared {@link TreeProjection} delta engine
/// directly over {@link VirtualTableWidget}.
///
/// Inherits pinned left/right columns, nested grouped headers, column resizing/reordering,
/// variable row heights, incremental expand/collapse deltas, selection, inline editing, and
/// dual-axis overlay scrollbars without duplicating virtualization logic.
@NotNullByDefault
public final class VirtualTreeTableWidget<T> extends Component {
    /// Width and height of the disclosure toggle.
    private static final float DISCLOSURE_SIZE = 18f;
    /// Shared preorder tree projection emitting targeted insert/remove deltas.
    private final TreeProjection<T> projection;
    /// Underlying virtualized table rendering {@link TreeRow} snapshots.
    private final VirtualTableWidget<TreeRow<T>> table;
    /// Column identifier receiving depth indentation, guides, and disclosure chevron.
    private final String treeColumnId;
    /// Horizontal indentation per tree depth level in logical pixels.
    private float indentStep = 16f;
    /// Whether subtle vertical tree guide lines are shown inside indented prefixes.
    private boolean showTreeGuides = true;

    /// Creates a tree-table with flat or nested grouped column nodes.
    public VirtualTreeTableWidget(
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes,
            float rowHeight,
            SelectionModel<Object> selection
    ) {
        this(model, columnNodes, rowHeight, selection, null);
    }

    /// Creates a tree-table designating {@code treeColumnId} as the disclosure/indentation column.
    public VirtualTreeTableWidget(
            TreeDataSource<T> model,
            List<? extends TableColumnNode<T>> columnNodes,
            float rowHeight,
            SelectionModel<Object> selection,
            @Nullable String treeColumnId
    ) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(columnNodes, "columnNodes");
        Objects.requireNonNull(selection, "selection");
        var headerLayout = new GroupedHeaderLayout<T>(columnNodes);
        if (headerLayout.leaves().isEmpty()) {
            throw new IllegalArgumentException("VirtualTreeTable requires at least one leaf column");
        }
        this.treeColumnId = treeColumnId != null ? treeColumnId : headerLayout.leaves().getFirst().id();
        this.projection = new TreeProjection<>(model);

        var decoratedNodes = decorateNodes(columnNodes, this.treeColumnId);
        var decoratedHeader = new GroupedHeaderLayout<TreeRow<T>>(decoratedNodes);
        this.table = new VirtualTableWidget<>(projection, TreeRow::key, decoratedHeader.leaves(), rowHeight, selection);
        if (decoratedHeader.depth() > 1) {
            this.table.groupedHeader(decoratedHeader);
        }
        onKey(EventPhase.CAPTURING, this::handleTreeKey);
    }

    /// Wraps the designated tree column's cell builder with indentation, guides, and disclosure chevron.
    private List<TableColumnNode<TreeRow<T>>> decorateNodes(
            List<? extends TableColumnNode<T>> nodes,
            String targetColumnId
    ) {
        var result = new ArrayList<TableColumnNode<TreeRow<T>>>(nodes.size());
        for (var node : nodes) {
            switch (node) {
                case TableColumn<T> leaf -> {
                    @Nullable Comparator<TreeRow<T>> wrappedCmp = leaf.comparator() == null ? null
                            : (a, b) -> leaf.comparator().compare(a.item(), b.item());
                    BiFunction<ReadableSignal<TreeRow<T>>, ReadableIntSignal, WidgetSource> cellBuilder =
                            leaf.id().equals(targetColumnId)
                                    ? (sig, idx) -> buildTreeCell(leaf, sig, idx)
                                    : (sig, idx) -> leaf.cellBuilder().apply(sig.map(TreeRow::item), idx);
                    @Nullable var editor = leaf.editor();
                    @Nullable TableCellEditor<TreeRow<T>> wrappedEditor = editor == null ? null : context -> {
                        var itemContext = new CellEditContext<>(context.rowValue().item(), context.rowKey(),
                                context.rowIndex(), context.columnId(), context::commit, context::cancel);
                        context.onCommit(itemContext::runCommitHook);
                        return editor.createEditor(itemContext);
                    };
                    result.add(new TableColumn<>(
                            leaf.id(), leaf.title(), leaf.width(), leaf.minWidth(), leaf.maxWidth(),
                            leaf.resizable(), wrappedCmp, cellBuilder, leaf.pin(), leaf.visible(),
                            leaf.reorderable(), wrappedEditor));
                }
                case TableColumnGroup<T> group -> result.add(new TableColumnGroup<>(
                        group.id(), group.title(), decorateNodes(group.children(), targetColumnId), group.pin()));
            }
        }
        return result;
    }

    /// Builds a tree cell containing depth indentation, optional guide, disclosure toggle, and inner cell.
    private Widget buildTreeCell(TableColumn<T> leaf, ReadableSignal<TreeRow<T>> sig, ReadableIntSignal idx) {
        var rowContent = RowWidget.create().crossAxisAlignment(CrossAxisAlignment.CENTER);
        var chevronText = TextWidget.bind(() -> {
            var r = sig.get();
            if (!r.expandable()) return "  ";
            return r.expanded() ? "▾ " : "▸ ";
        });
        var chevronBox = BoxWidget.create().size(DISCLOSURE_SIZE, DISCLOSURE_SIZE).child(chevronText);
        chevronBox.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) {
                var r = sig.peek();
                if (r.expandable()) {
                    setExpanded(r.key(), !r.expanded());
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            }
        });
        var inner = leaf.cellBuilder().apply(sig.map(TreeRow::item), idx);
        return rowContent.children(new TreeIndent(sig), chevronBox, inner);
    }

    /// Reserves one indentation step per ancestor and paints guides behind the disclosure column.
    @NotNullByDefault
    private final class TreeIndent extends Widget implements UnderlayPainter {
        /// Live row binding for recycled table cells.
        private final ReadableSignal<TreeRow<T>> row;

        /// Tracks the depth of the row displayed in this cell.
        private TreeIndent(ReadableSignal<TreeRow<T>> row) {
            this.row = row;
        }

        /// Refreshes the prefix when a row moves or the theme changes.
        @Override protected void onMount() {
            watchLayout(row::get);
            if (showTreeGuides) watchPaint(() -> Theme.from(environment()));
        }

        /// Reserves the prefix width without extending beyond the column.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float width = Math.clamp(indentStep * row.peek().depth(), limits.minWidth(), limits.maxWidth());
            // Variable rows size to their contents, so keep the prefix as tall as the disclosure.
            float height = table.hasVariableExtentIndex() ? DISCLOSURE_SIZE : table.pageRowHeight();
            return LayoutMetrics.of(width, Math.clamp(height, limits.minHeight(), limits.maxHeight()));
        }

        /// Draws a narrow vertical guide at the center of each visible ancestor step.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (!showTreeGuides || bounds.isEmpty() || indentStep == 0f) return;
            var brush = Brush.solid(Theme.from(environment()).palette().borderSubtle());
            float thickness = Math.min(1f, indentStep);
            int depth = row.peek().depth();
            for (int level = 0; level < depth; level++) {
                float offset = level * indentStep + (indentStep - thickness) * 0.5f;
                if (offset + thickness > bounds.width()) break;
                canvas.fillRect(new Rect(bounds.x() + offset, bounds.y(), thickness, bounds.height()), brush);
            }
        }
    }

    /// Intercepts {@code ArrowRight} / {@code ArrowLeft} for tree expand/collapse/parent navigation.
    private void handleTreeKey(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() != KeyAction.DOWN) return;
        var key = e.physicalKey();
        if (key != PhysicalKey.RIGHT && key != PhysicalKey.LEFT) return;
        @Nullable Object active = table.selection().activeKey();
        if (active == null) return;
        int idx = projection.indexOfKey(active);
        if (idx < 0) return;
        var rows = projection.snapshot();
        var row = rows.get(idx);
        if (key == PhysicalKey.RIGHT) {
            if (row.expandable() && !row.expanded()) {
                setExpanded(row.key(), true);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (row.expanded() && idx + 1 < rows.size() && rows.get(idx + 1).depth() > row.depth()) {
                table.selection().selectSingle(rows.get(idx + 1).key());
                cx.preventDefault();
                cx.stopPropagation();
            }
        } else {
            if (row.expanded()) {
                setExpanded(row.key(), false);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (row.parentKey() != null) {
                table.selection().selectSingle(row.parentKey());
                cx.preventDefault();
                cx.stopPropagation();
            }
        }
    }

    @Override
    protected Widget build(org.glavo.oruto.core.component.BuildContext cx) {
        return table;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.TREE;
    }

    /// Returns the shared {@link TreeProjection} powering this tree-table.
    public TreeProjection<T> projection() { return projection; }

    /// Returns the underlying {@link VirtualTableWidget} instance.
    public VirtualTableWidget<TreeRow<T>> table() { return table; }

    /// Returns the active row selection model.
    public SelectionModel<Object> selection() { return table.selection(); }

    /// Returns the visible preorder row snapshot.
    public @Unmodifiable List<TreeRow<T>> visibleRows() { return projection.snapshot(); }

    /// Expands or collapses {@code key}, pruning hidden descendants from selection when collapsing.
    public void setExpanded(Object key, boolean open) {
        checkMutation();
        projection.setExpanded(key, open);
        if (!open) {
            var visible = new HashSet<Object>();
            for (var r : projection.snapshot()) visible.add(r.key());
            table.selection().retainExisting(visible);
        }
        table.markDirty(DirtyDomain.LAYOUT);
    }

    /// Sorts sibling children within every parent while preserving parent-child nesting.
    public VirtualTreeTableWidget<T> sortSiblings(@Nullable Comparator<T> comparator) {
        checkMutation();
        projection.setSiblingComparator(comparator);
        return this;
    }

    /// Applies an ancestor-preserving filter predicate.
    public VirtualTreeTableWidget<T> filter(@Nullable java.util.function.Predicate<T> predicate) {
        checkMutation();
        projection.setFilter(predicate);
        return this;
    }

    /// Configures horizontal indentation step per tree depth level.
    public VirtualTreeTableWidget<T> indentStep(float step) {
        checkBeforeMount();
        if (!Float.isFinite(step) || step < 0f) throw new IllegalArgumentException("Invalid indentStep");
        indentStep = step;
        return this;
    }

    /// Toggles subtle vertical tree guide lines.
    public VirtualTreeTableWidget<T> showTreeGuides(boolean enabled) {
        checkBeforeMount();
        showTreeGuides = enabled;
        return this;
    }

    /// Forwards row extent sizing policy to the underlying {@link VirtualTableWidget}.
    public VirtualTreeTableWidget<T> rowExtentPolicy(RowExtentPolicy<TreeRow<T>> policy) {
        checkBeforeMount();
        table.rowExtentPolicy(policy);
        return this;
    }

    /// Returns the designated tree column identifier.
    public String treeColumnId() {
        return treeColumnId;
    }
}
