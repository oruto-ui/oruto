package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.FixedGridLayout;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.theme.Theme;
import java.util.*;
import java.util.function.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Fixed-size keyed cells with a document-space marquee. Supply immutable data snapshots.
@NotNullByDefault
public final class VirtualGridWidget<T> extends VirtualCells<T, VirtualGridWidget<T>> {
    /// Preserves the concrete type of fluent scroll settings.
    @Override VirtualGridWidget<T> self() { return this; }

    /// Binds the optional controller to the vertical axis while mounted.
    public VirtualGridWidget<T> controller(@Nullable ScrollController controller) {
        bindController(controller);
        return this;
    }

    /// Source snapshots.
    private final ReadableSignal<List<T>> items;
    /// Key extractor.
    private final Function<? super T, ?> key;
    /// Factory for newly visible cells.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder;
    /// Fixed cell width.
    private final float cellWidth;
    /// Shared fixed-cell geometry for explicit or adaptive columns.
    private final FixedGridLayout gridLayout;
    /// Pointer tracking the pending gesture.
    private int pointer = -1;
    /// Whether movement exceeded the drag threshold.
    private boolean dragging;
    /// Horizontal content origin of the gesture.
    private double anchorX;
    /// Vertical content origin of the gesture.
    private double anchorY;
    /// Last pointer X in viewport coordinates.
    private float x;
    /// Last pointer Y in viewport coordinates.
    private float y;
    /// Membership preserved by additive selection.
    private @Unmodifiable Set<Object> retained = Set.of();

    /// Creates a grid with fixed cell metrics and a per-commit mount budget.
    public VirtualGridWidget(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> cellBuilder,
                       float cellWidth, float cellHeight, float columnGap, float rowGap, int fixedColumns,
                       float overscanExtent, int maxRealizationsPerCommit, SelectionModel<Object> selection) {
        super(cellHeight, rowGap, overscanExtent, maxRealizationsPerCommit, selection);
        if (!(cellWidth > 0) || columnGap < 0 || !Float.isFinite(cellWidth + columnGap))
            throw new IllegalArgumentException("Invalid cell dimensions");
        this.items = Objects.requireNonNull(items);
        key = Objects.requireNonNull(keyExtractor);
        builder = Objects.requireNonNull(cellBuilder);
        this.cellWidth = cellWidth;
        gridLayout = FixedGridLayout.fixedCellSize(cellWidth, cellHeight, columnGap, rowGap, fixedColumns);
    }

    /// Grid role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.GRID; }

    /// Number of columns after layout.
    public int columnCount() { return columns; }

    /// Moves along the vertical scrolling axis.
    public void scrollBy(double dx, double dy) {
        if (dx != 0) throw new IllegalArgumentException("Only vertical scrolling is supported");
        scrollBy(dy);
    }

    /// Fits whole columns, excluding a trailing gap.
    @Override
    void configure() {
        var resolved = gridLayout.resolve(width);
        columns = resolved.columns();
        stride = resolved.crossStride();
    }

    /// Cell width excluding gaps.
    @Override
    float cellWidth() { return cellWidth; }

    /// Current signal snapshot.
    @Override
    @Unmodifiable List<T> source() { return items.get(); }

    /// Stable cell key.
    @Override
    Object keyOf(T value) { return key.apply(value); }

    /// Wraps arbitrary cell content in a semantic grid cell.
    @Override
    Widget build(ReadableSignal<T> value, ReadableIntSignal index) {
        return new Cell(keyOf(value.peek())).children(builder.apply(value, index));
    }

    /// Semantic wrapper preserving the supplied content.
    @NotNullByDefault
    private final class Cell extends ContainerWidget {
        /// Stable identity.
        private final Object id;

        /// Creates a slot for a single key.
        Cell(Object id) { this.id = id; }

        /// Tracks selection membership so assistive clients observe SELECTED updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchSemantics(mountScope(), () -> selection.selectedKeys().get().contains(id));
        }

        /// Exposes grid membership.
        @Override
        public SemanticRole semanticRole() { return SemanticRole.GRID_CELL; }

        /// Live selection state without reactive tracking during semantic projection.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            return selection.selectedKeys().peek().contains(id) ? SemanticFlag.SELECTED.mask() : 0;
        }
    }

    /// Reserve the armed marquee even when the first move crosses both drag thresholds.
    @Override boolean isDragSuppressed(int pointerId) { return pointer == pointerId; }

    /// Preserve the membership before a primary-modified press toggles its target.
    @Override
    void beforePress(PointerEvent event) {
        if (event.kind() == PointerKind.TOUCH || selection.mode() != SelectionMode.MULTIPLE) return;
        if (!dragging) reset();
        if (pointer < 0 && additive(event)) retained = selection.selectedKeys().peek();
    }

    /// Starts a marquee when dragging in multiple-selection mode.
    @Override
    void sample(PointerEvent event, float px, float py) {
        if (event.kind() == PointerKind.TOUCH) return;
        if (event.action() == PointerAction.DOWN) {
            if (selection.mode() != SelectionMode.MULTIPLE) return;
            if (!dragging) pointer = -1;
            if (pointer < 0) {
                pointer = event.pointerId();
                anchorX = x = px;
                anchorY = offset + py;
                y = py;
            }
        } else if (event.pointerId() == pointer) {
            x = px;
            y = py;
            if (event.action() == PointerAction.MOVE) {
                if ((event.buttonsMask() & 1) == 0) {
                    if (dragging) runtime().inputDispatcher().releasePointerCapture(pointer);
                    reset();
                    markDirty(DirtyDomain.PAINT);
                    return;
                }
                if (!dragging && Math.hypot(px - anchorX, offset + py - anchorY) >= 4) {
                    runtime().inputDispatcher().setPointerCapture(pointer, this, null);
                    dragging = true;
                }
                scrolled();
            } else if (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL) {
                boolean wasDragging = dragging;
                if (event.action() == PointerAction.UP) scrolled();
                if (wasDragging) runtime().inputDispatcher().releasePointerCapture(pointer);
                reset();
                if (isMounted() && (event.action() == PointerAction.UP || wasDragging)) {
                    var phase = runtime().currentPhase();
                    if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                        markDirty(DirtyDomain.PAINT);
                    }
                }
            }
        }
    }

    /// Drops temporary gesture state.
    private void reset() {
        pointer = -1;
        dragging = false;
        retained = Set.of();
    }

    /// Unmount cancels a pending drag.
    @Override
    protected void onUnmount() {
        reset();
        super.onUnmount();
    }

    /// Selects the intersecting row and column intervals, including unrealized cells.
    @Override
    void scrolled() {
        if (!dragging) return;
        if (runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION) {
            // The ticker places cells now, but selection signals may only change after publication.
            runtime().scheduleAfterCommit(this::scrolled);
            return;
        }
        int start = first(Math.min(anchorY, offset + y));
        int end = Math.min(Math.ceilDiv(keys.size(), columns), (int) Math.ceil(Math.max(anchorY, offset + y) / pitch));
        int left = Math.max(0, (int) (Math.floor((Math.min(anchorX, x) - cellWidth) / stride) + 1));
        int right = Math.min(columns, (int) Math.ceil(Math.max(anchorX, x) / stride));
        var result = new LinkedHashSet<>(retained);
        for (int row = start; row < end; row++) {
            for (int col = left; col < right; col++) {
                int i = row * columns + col;
                if (i < keys.size()) result.add(keys.get(i));
            }
        }
        selection.selectAll(result);
        markDirty(DirtyDomain.PAINT);
    }

    /// Draws a physical-pixel marquee outline.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        super.paintOverlay(canvas, localBounds);
        if (!dragging) return;
        var palette = Theme.from(environment()).palette();
        var accent = palette.accent();
        float ax = (float) anchorX, ay = (float) (anchorY - offset);
        var box = Rect.ofLTRB(Math.min(x, ax), Math.min(y, ay), Math.max(x, ax), Math.max(y, ay));
        canvas.fillRect(box, Brush.solid(org.glavo.oruto.base.color.Color.of(
                accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.20f)));
        canvas.strokeRoundedRect(RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 0),
                1 / Objects.requireNonNull(runtime().lastHitTestSnapshot()).scaleFactor(), Brush.solid(accent));
    }
}
