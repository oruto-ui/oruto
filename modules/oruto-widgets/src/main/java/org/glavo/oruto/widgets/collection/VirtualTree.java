package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Preorder tree with a single focus stop. Data sources may use signals in their accessors.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VirtualTree<T> extends VirtualCells<TreeRow<T>, VirtualTree<T>> {
    /// Preserves the concrete type of fluent scroll settings.
    @Override VirtualTree<T> self() { return this; }

    /// Binds the optional controller to the vertical axis while mounted.
    public VirtualTree<T> controller(@Nullable ScrollController controller) {
        bindController(controller);
        return this;
    }

    /// Ordered child provider.
    private final TreeDataSource<T> model;
    /// Expanded business keys, including those beneath collapsed nodes.
    private final Signal<Set<Object>> expanded = Signal.of(Set.of());
    /// Preorder, rebuilt only when data or disclosure changes.
    private final ReadableSignal<List<TreeRow<T>>> projection;

    /// Starts collapsed with single selection.
    public VirtualTree(TreeDataSource<T> model) {
        this(model, 32, 32, 32, new SelectionModel<>(SelectionMode.SINGLE));
    }

    /// Creates a fixed-pitch tree with explicit selection and realization policy.
    public VirtualTree(TreeDataSource<T> model, float rowHeight, float overscanExtent,
                       int maxRealizationsPerCommit, SelectionModel<Object> selection) {
        super(rowHeight, 0, overscanExtent, maxRealizationsPerCommit, selection);
        this.model = Objects.requireNonNull(model);
        projection = Signal.computed(this::flatten);
    }

    /// Tree role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TREE; }

    /// Replace with immutable sets to programmatically open multiple levels.
    public Signal<Set<Object>> expandedKeys() { return expanded; }

    /// Current preorder excluding collapsed descendants.
    public @Unmodifiable List<TreeRow<T>> visibleRows() { return projection.get(); }

    /// Changes a single disclosure state and clears hidden selection entries when collapsing.
    public void setExpanded(Object key, boolean open) {
        checkMutation();
        var keys = new HashSet<>(expanded.peek());
        if (open) keys.add(key);
        else keys.remove(key);
        expanded.set(Set.copyOf(keys));
        if (!open) {
            var visible = new HashSet<Object>();
            for (var row : projection.peek()) visible.add(row.key());
            selection.retainExisting(visible);
        }
    }

    /// Iterative traversal supports very deep trees.
    private @Unmodifiable List<TreeRow<T>> flatten() {
        var open = expanded.get();
        var rows = new ArrayList<TreeRow<T>>();
        var seen = new HashSet<Object>();
        var stack = new ArrayDeque<Iterator<T>>();
        var parents = new ArrayDeque<Object>();
        stack.push(model.roots().iterator());
        while (!stack.isEmpty()) {
            var cursor = stack.peek();
            if (!cursor.hasNext()) {
                stack.pop();
                if (!parents.isEmpty()) parents.pop();
                continue;
            }
            T item = cursor.next();
            Object id = model.keyOf(item);
            if (!seen.add(id)) throw new IllegalArgumentException("Duplicate tree key or cycle");
            boolean branch = model.hasChildren(item);
            boolean show = branch && open.contains(id);
            rows.add(new TreeRow<>(item, id, parents.size(), branch, show, parents.peek()));
            if (show) {
                parents.push(id);
                stack.push(model.childrenOf(item).iterator());
            }
        }
        return List.copyOf(rows);
    }

    /// Visible projection.
    @Override
    @Unmodifiable List<TreeRow<T>> source() { return visibleRows(); }

    /// Tree identity.
    @Override
    Object keyOf(TreeRow<T> value) { return value.key(); }

    /// Creates the disclosure decoration and label.
    @Override
    Widget build(ReadableSignal<TreeRow<T>> value, ReadableIntSignal index) {
        return new Row(value);
    }

    /// Opens, enters, collapses or climbs according to TreeView conventions.
    @Override
    int destination(PhysicalKey key, int index) {
        var row = values.get(index);
        if (key == PhysicalKey.RIGHT) {
            if (row.expandable() && !row.expanded()) setExpanded(row.key(), true);
            else if (row.expanded() && index + 1 < values.size()
                    && values.get(index + 1).depth() > row.depth()) return index + 1;
            return index;
        }
        if (key == PhysicalKey.LEFT) {
            if (row.expanded()) setExpanded(row.key(), false);
            else if (row.parentKey() != null) return keys.indexOf(row.parentKey());
            return index;
        }
        return super.destination(key, index);
    }

    /// Toggles the disclosure affordance only.
    @Override
    void pressed(int index, float x) {
        var row = values.get(index);
        float left = 16f * row.depth();
        if (row.expandable() && x >= left && x < left + 24) setExpanded(row.key(), !row.expanded());
    }

    /// Presentational row with input delegated to the tree.
    @NotNullByDefault
    private final class Row extends Control<Row, ControlBehavior<Row>> {
        /// Current item and disclosure state.
        private final ReadableSignal<TreeRow<T>> value;
        /// Cached shaped label text.
        private @Nullable String cachedText;
        /// Cached font size backing {@link #cachedLayout}.
        private float cachedFontSize;
        /// Cached shaped label result.
        private @Nullable org.glavo.oruto.text.TextLayoutResult cachedLayout;

        /// Creates a row sharing the tree's focus.
        Row(ReadableSignal<TreeRow<T>> value) {
            super(new Behavior(), new Skin());
            this.value = value;
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        /// Invalidates presentation when disclosure, selection or theme changes without forcing layout.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                value.get();
                Theme.from(environment());
            });
            boolean[] selected = {selection.selectedKeys().peek().contains(value.peek().key())};
            watchPaintChange(() -> {
                boolean next = selection.selectedKeys().get().contains(value.peek().key());
                if (next == selected[0]) return false;
                selected[0] = next;
                return true;
            });
        }

        /// Live labels follow same-key item replacements.
        @Override
        public String semanticName() { return value.peek().item().toString(); }

        /// Exposes the item to assistive clients.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.TREE_ITEM; }

        /// Reports expansion independently of selection without reactive tracking.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            var row = value.peek();
            return (row.expanded() ? SemanticFlag.EXPANDED.mask() : 0)
                    | (selection.selectedKeys().peek().contains(row.key()) ? SemanticFlag.SELECTED.mask() : 0);
        }

        /// Shapes and clips the current label at the active theme size.
        void label(Canvas canvas, float x, float w, float h) {
            var theme = Theme.from(environment());
            String shown = value.peek().item().toString();
            float fontSize = theme.fontSize(ControlSize.M);
            if (!shown.equals(cachedText) || fontSize != cachedFontSize) {
                cachedLayout = shape(shown, 0, WritingMode.HORIZONTAL_TB, fontSize);
                cachedText = shown;
                cachedFontSize = fontSize;
            }
            @Nullable var text = cachedLayout;
            if (text == null || w <= x) return;
            var area = new Rect(x, 0, w - x, h);
            canvas.withClip(area, clip -> clip.drawGlyphRuns(text.glyphRuns(), x,
                    (h - text.extent().height()) / 2, Brush.solid(theme.palette().textPrimary())));
        }
    }

    /// Navigation lives on the parent.
    @NotNullByDefault
    private final class Behavior implements ControlBehavior<Row> {}

    /// Spectrum disclosure chevron and indented label.
    @NotNullByDefault
    private final class Skin implements ControlSkin<Row> {
        /// The parent supplies tight bounds.
        @Override
        public LayoutMetrics measure(Row row, LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }

        /// Paints selection behind the chevron and label so text stays legible.
        @Override
        public void paint(Row row, Canvas canvas, Rect bounds, float scale) {
            var item = row.value.peek();
            var palette = Theme.from(row.environment()).palette();
            if (selection.selectedKeys().peek().contains(item.key())) {
                canvas.fillRect(bounds, Brush.solid(palette.selectionFill()));
            }
            float x = 16f * item.depth();
            if (item.expandable()) {
                var icon = item.expanded() ? StandardIcon.CHEVRON_DOWN : StandardIcon.CHEVRON_RIGHT;
                VectorIcons.paint(canvas, icon, new Rect(x + 4, bounds.centerY() - 8, 16, 16),
                        palette.textPrimary(), 1.5f);
            }
            row.label(canvas, x + 24, bounds.width(), bounds.height());
        }
    }
}
