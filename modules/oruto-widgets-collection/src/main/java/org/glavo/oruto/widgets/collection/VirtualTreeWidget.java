package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Preorder tree with a single focus stop. Data sources may use signals in their accessors.
@NotNullByDefault
public final class VirtualTreeWidget<T> extends VirtualCells<TreeRow<T>, VirtualTreeWidget<T>> {
    /// Preserves the concrete type of fluent scroll settings.
    @Override VirtualTreeWidget<T> self() { return this; }

    /// Binds the optional controller to the vertical axis while mounted.
    public VirtualTreeWidget<T> controller(@Nullable ScrollController controller) {
        bindController(controller);
        return this;
    }

    /// Shared preorder tree projection engine.
    private final TreeProjection<T> projection;

    /// Starts collapsed with single selection.
    public VirtualTreeWidget(TreeDataSource<T> model) {
        this(model, 32, 32, 32, new SelectionModel<>(SelectionMode.SINGLE));
    }

    /// Creates a fixed-pitch tree with explicit selection and realization policy.
    public VirtualTreeWidget(TreeDataSource<T> model, float rowHeight, float overscanExtent,
                       int maxRealizationsPerCommit, SelectionModel<Object> selection) {
        super(rowHeight, 0, overscanExtent, maxRealizationsPerCommit, selection);
        this.projection = new TreeProjection<>(Objects.requireNonNull(model));
    }

    /// Tree role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.TREE; }

    /// Replace with immutable sets to programmatically open multiple levels.
    public Signal<Set<Object>> expandedKeys() { return projection.expandedKeys(); }

    /// Current preorder excluding collapsed descendants, driven by {@link TreeProjection#deltaSignal()}.
    public @Unmodifiable List<TreeRow<T>> visibleRows() {
        projection.expandedKeys().get();
        projection.deltaSignal().get();
        return projection.snapshot();
    }

    /// Changes a single disclosure state and clears hidden selection entries when collapsing.
    public void setExpanded(Object key, boolean open) {
        checkMutation();
        projection.setExpanded(key, open, selection);
    }

    /// Backs {@link VirtualCells} with incremental {@link TreeProjection} deltas.
    @Override
    ListDeltaSource<TreeRow<T>> deltaSource() { return projection; }

    /// Tracks both direct {@link #expandedKeys()} writes and incremental {@link TreeProjection} deltas.
    @Override
    void watchSource() {
        watchLayout(() -> {
            projection.expandedKeys().get();
            projection.deltaSignal().get();
        });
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
        if (key == PhysicalKey.LEFT || key == PhysicalKey.RIGHT) {
            int next = projection.navigate(key, index, values, selection);
            return next < 0 ? index : next;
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
        /// Cached font chain backing {@link #cachedLayout}.
        private @Nullable org.glavo.oruto.text.FontFallbackChain cachedFonts;
        /// Cached font manager revision backing {@link #cachedLayout}.
        private long cachedFontRevision = -1L;
        /// Cached locale backing {@link #cachedLayout}.
        private @Nullable java.util.Locale cachedLocale;
        /// Cached writing mode backing {@link #cachedLayout}.
        private @Nullable WritingMode cachedWritingMode;
        /// Cached display scale backing {@link #cachedLayout}.
        private float cachedScale = Float.NaN;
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
            super.onMount();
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
        void label(Canvas canvas, float x, float y, float w, float h, float scale) {
            var env = environment();
            var theme = Theme.from(env);
            String shown = value.peek().item().toString();
            float fontSize = theme.fontSize(ControlSize.M);
            @Nullable var fonts = env.containsLocal(org.glavo.oruto.core.environment.Environment.FONTS)
                    ? env.get(org.glavo.oruto.core.environment.Environment.FONTS) : null;
            long rev = env.containsLocal(org.glavo.oruto.core.environment.Environment.FONT_MANAGER)
                    ? env.get(org.glavo.oruto.core.environment.Environment.FONT_MANAGER).revision() : 0L;
            var loc = env.get(org.glavo.oruto.core.environment.Environment.LOCALE);
            var mode = env.get(org.glavo.oruto.core.environment.Environment.WRITING_MODE);
            if (!shown.equals(cachedText) || Float.compare(fontSize, cachedFontSize) != 0
                    || fonts != cachedFonts || rev != cachedFontRevision
                    || !java.util.Objects.equals(loc, cachedLocale)
                    || mode != cachedWritingMode || Float.compare(scale, cachedScale) != 0) {
                cachedLayout = shape(shown, rev, mode, fontSize);
                cachedText = shown;
                cachedFontSize = fontSize;
                cachedFonts = fonts;
                cachedFontRevision = rev;
                cachedLocale = loc;
                cachedWritingMode = mode;
                cachedScale = scale;
            }
            @Nullable var text = cachedLayout;
            if (text == null || w <= x) return;
            var area = new Rect(x, y, w - x, h);
            canvas.withClip(area, clip -> clip.drawGlyphRuns(text.glyphRuns(), x,
                    y + (h - text.extent().height()) / 2, Brush.solid(theme.palette().textPrimary())));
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
            row.label(canvas, x + 24, bounds.y(), bounds.width(), bounds.height(), scale);
        }
    }
}
