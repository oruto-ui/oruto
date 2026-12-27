package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.widgets.theme.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.time.Duration;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollDriver;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Fixed-height, keyed virtualized table with pinned left/right column zones, column visibility,
/// drag-reorder, double-click auto-fit, multi-column sorting, inline cell editing with automatic
/// {@link OrderLock}, and interactive dual-axis overlay scrollbars.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VirtualTable<T> extends ContainerWidget implements ScrollableViewport, OverlayPainter, VirtualFocusHost {
    /// Seeks the scrollable center and body together.
    @Override public void jumpTo(double hx, double vy) { scrollTo(hx, vy); }

    /// Shared motion for the center columns and data rows.
    private final ScrollDriver driver;
    /// Pointer that started within an inline editor.
    private int editorPressPointer = -1;
    /// Touch candidate retaining a visual order lock until release or cancellation.
    private int touchBodyPointer = -1;
    /// Business identity of the touched row.
    private @Nullable Object touchBodyRowKey;
    /// Original column index of the candidate.
    private int touchBodyCol = -1;
    /// Surface coordinates for tap and double-tap detection.
    private float touchBodyX, touchBodyY;
    /// Selection modifiers at press time.
    private int touchBodyModifiers;
    /// Monotonic time of the initial contact.
    private long touchBodyTimestampNanos;

    /// Settles both axes at the nearest configured stops.
    public VirtualTable<T> snapToNearest() {
        checkMutation();
        driver.snapToNearest();
        return this;
    }

    /// Animates the center columns and body rows together.
    public VirtualTable<T> animateTo(double horizontal, double vertical, Duration duration) {
        checkMutation();
        driver.animateTo(horizontal, vertical, duration);
        return this;
    }

    /// Logical horizontal travel.
    private final AxisScrollPosition horizontalPosition = new AxisScrollPosition(
            ScrollAxis.HORIZONTAL, () -> this.x, () -> 0, this::maxScrollX,
            () -> this.centerViewportWidth, () -> this.centerWidth, v -> scrollTo(v, this.y));

    /// Current horizontal document position.
    @Override public ScrollPosition horizontalScrollPosition() { return horizontalPosition; }

    /// Binds an optional horizontal controller for this viewport's lifetime.
    public VirtualTable<T> horizontalController(@Nullable ScrollController controller) {
        checkMutation();
        horizontalPosition.controller(controller);
        return this;
    }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.y, () -> 0, this::maxScrollY,
            () -> this.body, this::bodyContentHeight, v -> scrollTo(this.x, v));

    /// Input, boundary and chaining policy for this viewport.
    public final ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the input and physics policy.
    public final VirtualTable<T> behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return this;
    }

    /// Current boundary and coasting response.
    public final ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary response independently of snapping.
    public final VirtualTable<T> physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

    /// A disabled viewport leaves all chained travel for its ancestors.
    @Override public final boolean canAcceptChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() && ScrollableViewport.super.canAcceptChainedScroll(axis, delta);
    }

    /// Accepts only the bounded part of a descendant's remaining drag.
    @Override public final double consumeChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() ? ScrollableViewport.super.consumeChainedScroll(axis, delta) : delta;
    }

    /// Whether each gesture is limited to a single adjacent stop.
    private boolean scrollOne;

    /// Whether gestures are limited to one stop.
    public final boolean scrollOne() { return scrollOne; }

    /// Limits snapped gestures to the nearest neighboring stop.
    public final VirtualTable<T> scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return this;
    }

    /// Whether unused travel may reach enclosing viewports.
    @Override public final boolean scrollChaining() { return behavior().scrollChaining(); }

    /// Sets whether unused travel may reach enclosing viewports.
    public final VirtualTable<T> scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags may scroll.
    public final boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags may scroll.
    public final VirtualTable<T> touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags may scroll.
    public final boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags may scroll.
    public final VirtualTable<T> pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Optional horizontal stop policy.
    private @Nullable ScrollSnapPolicy snapPolicyX;

    /// Explicit horizontal stops, or null for continuous travel.
    public final @Nullable ScrollSnapPolicy snapPolicyX() { return snapPolicyX; }

    /// Sets or clears horizontal stops.
    public final VirtualTable<T> snapPolicyX(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicyX = value;
        return this;
    }

    /// Signed horizontal stretch beyond the logical boundary.
    public final double overscrollX() { return driver.overscrollX(); }

    /// Optional vertical stop policy.
    private @Nullable ScrollSnapPolicy snapPolicyY;

    /// Explicit vertical stops, or null for continuous travel.
    public final @Nullable ScrollSnapPolicy snapPolicyY() { return snapPolicyY; }

    /// Sets or clears vertical stops.
    public final VirtualTable<T> snapPolicyY(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicyY = value;
        return this;
    }

    /// Signed vertical stretch beyond the logical boundary.
    public final double overscrollY() { return driver.overscrollY(); }

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    public VirtualTable<T> verticalController(@Nullable ScrollController controller) {
        checkMutation();
        verticalPosition.controller(controller);
        return this;
    }

    /// Drag activation distance for column header reordering in logical units.
    private static final float HEADER_DRAG_THRESHOLD_DP = 5f;
    /// Half-width of the resize handle hit zone along a column's trailing edge.
    private static final float RESIZE_GRIP_DP = 5f;
    /// Maximum interval between two presses treated as a double-click.
    private static final long DOUBLE_CLICK_NANOS = 400_000_000L;
    /// Maximum pointer movement allowed between double-click presses.
    private static final float DOUBLE_CLICK_SLOP_DP = 4f;
    /// Thickness of the interactive scrollbar hit track.
    private static final float SCROLLBAR_HIT_WIDTH = 10f;
    /// Soft drop shadow width drawn beside pinned column boundaries when center content scrolls under them.
    private static final float PIN_SHADOW_WIDTH = 6f;

    /// Immutable row snapshots.
    private final ReadableSignal<List<T>> items;
    /// Unique stable identity.
    private final Function<? super T, ?> key;
    /// Immutable source column definitions.
    private final @Unmodifiable List<TableColumn<T>> columns;
    /// Column identifiers mapped to original positions in {@link #columns}.
    private final Map<String, Integer> positions = new HashMap<>();
    /// Height of both the header and a data row.
    private final float height;
    /// Current runtime column widths indexed by original column position.
    private final float[] widths;
    /// Current runtime column pin zones indexed by original column position.
    private final ColumnPin[] pins;
    /// Current runtime column visibility flags indexed by original column position.
    private final boolean[] visible;
    /// Mutable relative display order of all column indices.
    private final List<Integer> displayOrder;
    /// Active row selection.
    private final SelectionModel<Object> selection;
    /// Active multi-column sort specifications (empty means unsorted).
    private final Signal<@Unmodifiable List<SortSpec>> sorts = Signal.of(List.of());
    /// Active inline cell edit coordinate, or {@code null} when not editing.
    private final Signal<@Nullable CellCoord> editing = Signal.of(null);
    /// Explicit release invalidates the structural selector.
    private final IntSignal refresh = Signal.ofInt(0);
    /// Last reconciled items snapshot reference for short-circuiting unchanged structural updates.
    private @Nullable List<T> lastItems;
    /// Last reconciled sort specification list.
    private @Unmodifiable List<SortSpec> lastSorts = List.of();
    /// Last reconciled refresh counter value.
    private int lastRefresh = -1;
    /// Current visual row index by stable business key, matching {@link #order}.
    private Map<Object, Integer> rowPositions = Map.of();
    /// Font chain backing {@link #sortBadgeCache}.
    private @Nullable FontFallbackChain sortBadgeChain;
    /// Cached shaped multi-sort priority badges keyed by one-based rank.
    private final Map<Integer, TextLayoutResult> sortBadgeCache = new HashMap<>();

    // --- Derived Three-Zone Column Partitions ---

    /// Visible columns pinned to the left edge.
    private int[] leftCols = new int[0];
    /// Prefix edges for {@link #leftCols}.
    private double[] leftEdges = {0d};
    /// Total width of {@link #leftCols}.
    private float leftWidth;
    /// Visible columns scrolling horizontally in the center zone.
    private int[] centerCols = new int[0];
    /// Prefix edges for {@link #centerCols}.
    private double[] centerEdges = {0d};
    /// Total width of {@link #centerCols}.
    private float centerWidth;
    /// Visible columns pinned to the right edge.
    private int[] rightCols = new int[0];
    /// Prefix edges for {@link #rightCols}.
    private double[] rightEdges = {0d};
    /// Total width of {@link #rightCols}.
    private float rightWidth;

    // --- Row & Slot State ---

    /// Retained business keys in visual order.
    private @Unmodifiable List<Object> order = List.of();
    /// Latest values by stable identity.
    private Map<Object, T> data = new HashMap<>();
    /// Visible header cells by original column index.
    private Map<Integer, Slot> headers = new HashMap<>();
    /// Visible data rows by business key.
    private Map<Object, Row> rows = new HashMap<>();
    /// Pressed pointers holding a visual lock.
    private final Set<Integer> presses = new HashSet<>();
    /// Outstanding explicit locks.
    private int locks;
    /// Sorting or membership changes deferred until the last release.
    private boolean pending;

    // --- Viewport & Scroll State ---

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
    /// First intersecting index inside {@link #centerCols}.
    private int first;
    /// Exclusive upper bound inside {@link #centerCols}.
    private int limit;
    /// Vertical scrollbar visibility policy.
    private ScrollBarPolicy vScrollPolicy = ScrollBarPolicy.AUTO;
    /// Horizontal scrollbar visibility policy.
    private ScrollBarPolicy hScrollPolicy = ScrollBarPolicy.AUTO;
    /// Active scrollbar drag axis: 0 none, 1 vertical, 2 horizontal.
    private int scrollDragAxis;
    /// Pointer capturing a scrollbar thumb drag.
    private int scrollDragPointer = -1;
    /// Grab offset along the active scrollbar thumb.
    private float scrollDragGrab;
    /// Hovered scrollbar axis: 0 none, 1 vertical, 2 horizontal.
    private int scrollHoverAxis;

    // --- Header Interaction & Reorder State ---

    /// Pointer tracking a header divider or drag-reorder gesture.
    private int pointer = -1;
    /// Original column index currently being pressed in the header.
    private int pressed = -1;
    /// Whether this header press started in a resize grip.
    private boolean sizing;
    /// Whether this header press has crossed the drag-reorder threshold.
    private boolean reordering;
    /// Target insertion index within the dragged column's pin zone.
    private int reorderTargetIndex = -1;
    /// Current drag ghost X coordinate in table-local coordinates.
    private float reorderPointerX;
    /// Pointer X coordinate at header press.
    private float startX;
    /// Width at resize grab.
    private float startWidth;
    /// Last pointer timestamp for resize-handle double-click auto-fit.
    private long lastGripClickNanos;
    /// Whether {@link #lastGripClickNanos} holds a valid prior press.
    private boolean hasLastGripClick;
    /// Column index of the previous resize-handle press.
    private int lastGripCol = -1;
    /// Previous resize-handle press X coordinate.
    private float lastGripX;
    /// Last pointer timestamp for body cell double-click edit detection.
    private long lastCellClickNanos;
    /// Whether {@link #lastCellClickNanos} holds a valid prior cell press.
    private boolean hasLastCellClick;
    /// Previous clicked row key for double-click editing.
    private @Nullable Object lastCellRowKey;
    /// Previous clicked column index for double-click editing.
    private int lastCellCol = -1;
    /// Previous clicked cell X coordinate.
    private float lastCellX;
    /// Previous clicked cell Y coordinate.
    private float lastCellY;
    /// Dynamic hover cursor shape when resting on resize handles.
    private CursorShape hoverCursor = CursorShape.DEFAULT;

    // --- Callbacks & Inline Editing ---

    /// Optional listener notified when column display order changes.
    private @Nullable Consumer<@Unmodifiable List<String>> orderChangeListener;
    /// Optional listener notified when a column width changes.
    private @Nullable BiConsumer<String, Float> widthChangeListener;
    /// Whether clicking outside the active editor commits instead of cancelling.
    private boolean commitOnBlur = true;
    /// Visual order lock held while a cell is actively editing.
    private @Nullable OrderLock editOrderLock;
    /// Context for the currently active cell editor.
    private @Nullable CellEditContext<T> activeEditContext;
    /// Editor widget currently mounted inside the active cell slot.
    private @Nullable Widget activeEditorWidget;
    /// Slot currently hosting the active cell editor.
    private @Nullable Slot activeEditorSlot;
    /// Whether focus should be moved into the newly mounted editor after commit.
    private boolean focusEditorPending;

    /// Creates a table with a single selection and 32 dp rows.
    public VirtualTable(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                        List<TableColumn<T>> columns) {
        this(items, key, columns, 32, new SelectionModel<>(SelectionMode.SINGLE));
    }

    /// Creates a table with caller-owned selection and unique column identifiers.
    public VirtualTable(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                        List<TableColumn<T>> columns, float rowHeight, SelectionModel<Object> selection) {
        if (columns.isEmpty() || !(rowHeight > 0 && Float.isFinite(rowHeight))) {
            throw new IllegalArgumentException("Missing columns or invalid row height");
        }
        this.items = Objects.requireNonNull(items);
        this.key = Objects.requireNonNull(key);
        this.columns = List.copyOf(columns);
        this.selection = Objects.requireNonNull(selection);
        height = rowHeight;
        int count = columns.size();
        widths = new float[count];
        pins = new ColumnPin[count];
        visible = new boolean[count];
        displayOrder = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            var column = columns.get(i);
            if (positions.put(column.id(), i) != null) throw new IllegalArgumentException("Duplicate column");
            widths[i] = column.width();
            pins[i] = column.pin();
            visible[i] = column.visible();
            displayOrder.add(i);
        }
        rebuildColumnZones();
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

    /// Columns and the item source exclusively determine the child slots.
    @Override public VirtualTable<T> children(Widget... children) {
        throw new UnsupportedOperationException("Table slots are virtualized");
    }

    /// Provides the table landmark.
    @Override public SemanticRole semanticRole() { return SemanticRole.TABLE; }

    /// All cell geometry is relative to the clipped viewport.
    @Override public boolean isViewportClipBoundary() { return true; }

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
        return hoverCursor != CursorShape.DEFAULT ? hoverCursor : fallback;
    }

    /// Clamps to the document at measurement time.
    public VirtualTable<T> scrollTo(double horizontal, double vertical) {
        checkMutation();
        if (!Double.isFinite(horizontal) || !Double.isFinite(vertical)) {
            throw new IllegalArgumentException("Nonfinite offset");
        }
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
    public VirtualTable<T> scrollBy(double dx, double dy) { return scrollTo(x + dx, y + dy); }

    /// Configures vertical overlay scrollbar visibility.
    public VirtualTable<T> verticalScrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        vScrollPolicy = Objects.requireNonNull(policy);
        if (vScrollPolicy == ScrollBarPolicy.NEVER && scrollDragAxis == 1) cancelScrollDrag();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Configures horizontal overlay scrollbar visibility.
    public VirtualTable<T> horizontalScrollBarPolicy(ScrollBarPolicy policy) {
        checkMutation();
        hScrollPolicy = Objects.requireNonNull(policy);
        if (hScrollPolicy == ScrollBarPolicy.NEVER && scrollDragAxis == 2) cancelScrollDrag();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Configures both vertical and horizontal overlay scrollbar policies.
    public VirtualTable<T> scrollBarPolicy(ScrollBarPolicy policy) {
        verticalScrollBarPolicy(policy);
        return horizontalScrollBarPolicy(policy);
    }

    /// Current row selection.
    public SelectionModel<Object> selection() { return selection; }

    /// Committed row keys including offscreen rows.
    public @Unmodifiable List<Object> visualKeys() { return order; }

    /// Primary active sort specification, or {@link SortDirection#NONE} when unsorted.
    public SortSpec sortSpec() {
        var list = sorts.peek();
        return list.isEmpty() ? new SortSpec(columns.getFirst().id(), SortDirection.NONE) : list.getFirst();
    }

    /// Active multi-column sort specifications in priority order.
    public @Unmodifiable List<SortSpec> sortSpecs() {
        return sorts.peek();
    }

    /// Requests a single-column stable sort at the next structural phase.
    public VirtualTable<T> sortBy(SortSpec spec) {
        Objects.requireNonNull(spec);
        return sortBy(spec.direction() == SortDirection.NONE ? List.of() : List.of(spec));
    }

    /// Requests a multi-column stable sort at the next structural phase.
    /// Deduplicates column IDs preserving priority order and drops {@link SortDirection#NONE} entries.
    public VirtualTable<T> sortBy(List<SortSpec> specs) {
        checkMutation();
        Objects.requireNonNull(specs);
        var seen = new HashSet<String>();
        var next = new ArrayList<SortSpec>(specs.size());
        for (var spec : specs) {
            Objects.requireNonNull(spec);
            if (spec.direction() == SortDirection.NONE) continue;
            if (columns.get(index(spec.columnId())).comparator() == null) {
                throw new IllegalArgumentException("Unsortable column: " + spec.columnId());
            }
            if (seen.add(spec.columnId())) next.add(spec);
        }
        sorts.set(List.copyOf(next));
        return this;
    }

    /// Registers a listener notified when column display order changes.
    public VirtualTable<T> onColumnOrderChange(@Nullable Consumer<@Unmodifiable List<String>> listener) {
        checkMutation();
        orderChangeListener = listener;
        return this;
    }

    /// Registers a listener notified when any column width changes.
    public VirtualTable<T> onColumnWidthChange(@Nullable BiConsumer<String, Float> listener) {
        checkMutation();
        widthChangeListener = listener;
        return this;
    }

    /// Finds a valid column index in {@link #columns}.
    private int index(String id) {
        @Nullable Integer i = positions.get(id);
        if (i == null) throw new IllegalArgumentException("Unknown column: " + id);
        return i;
    }

    /// Current width in logical pixels.
    public float columnWidth(String id) { return widths[index(id)]; }

    /// Resizes a mutable column within the configured limits.
    public void resizeColumn(String id, float width) {
        checkMutation();
        if (!Float.isFinite(width)) throw new IllegalArgumentException("Nonfinite width");
        int i = index(id);
        var column = columns.get(i);
        if (!column.resizable()) return;
        float clamped = Math.clamp(width, column.minWidth(), column.maxWidth());
        if (widths[i] == clamped) return;
        widths[i] = clamped;
        rebuildColumnZones();
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
        if (widthChangeListener != null) widthChangeListener.accept(id, clamped);
    }

    /// Shows or hides a column at runtime without rebuilding the table.
    public VirtualTable<T> setColumnVisible(String id, boolean nextVisible) {
        checkMutation();
        int i = index(id);
        if (visible[i] == nextVisible) return this;
        if (!nextVisible && editing.peek() != null && editing.peek().columnId().equals(id)) {
            cancelEdit();
        }
        visible[i] = nextVisible;
        rebuildColumnZones();
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns whether the specified column is currently visible.
    public boolean isColumnVisible(String id) {
        return visible[index(id)];
    }

    /// Returns the immutable set of currently hidden column identifiers.
    public @Unmodifiable Set<String> hiddenColumns() {
        var hidden = new LinkedHashSet<String>();
        for (int i = 0; i < columns.size(); i++) {
            if (!visible[i]) hidden.add(columns.get(i).id());
        }
        return Set.copyOf(hidden);
    }

    /// Changes a column's horizontal pin zone at runtime.
    public VirtualTable<T> pinColumn(String id, ColumnPin pin) {
        checkMutation();
        Objects.requireNonNull(pin);
        int i = index(id);
        if (pins[i] == pin) return this;
        pins[i] = pin;
        rebuildColumnZones();
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the current horizontal pin zone for the specified column.
    public ColumnPin columnPin(String id) {
        return pins[index(id)];
    }

    /// Moves a column to {@code targetIndexInZone} (zero-based, clamped) within its current pin zone.
    public VirtualTable<T> reorderColumn(String columnId, int targetIndexInZone) {
        checkMutation();
        int col = index(columnId);
        ColumnPin zone = pins[col];
        var zoneIndices = new ArrayList<Integer>();
        for (int idx : displayOrder) {
            if (pins[idx] == zone) zoneIndices.add(idx);
        }
        int from = zoneIndices.indexOf(col);
        if (from < 0) return this;
        int to = Math.clamp(targetIndexInZone, 0, zoneIndices.size() - 1);
        if (from == to) return this;
        zoneIndices.remove(from);
        zoneIndices.add(to, col);
        int cursor = 0;
        for (int i = 0; i < displayOrder.size(); i++) {
            if (pins[displayOrder.get(i)] == zone) {
                displayOrder.set(i, zoneIndices.get(cursor++));
            }
        }
        rebuildColumnZones();
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
        if (orderChangeListener != null) orderChangeListener.accept(columnOrder());
        return this;
    }

    /// Returns all column identifiers grouped by pin zone ({@code LEFT}, {@code NONE}, {@code RIGHT})
    /// in their current relative display order.
    public @Unmodifiable List<String> columnOrder() {
        var result = new ArrayList<String>(columns.size());
        for (ColumnPin zone : new ColumnPin[]{ColumnPin.LEFT, ColumnPin.NONE, ColumnPin.RIGHT}) {
            for (int idx : displayOrder) {
                if (pins[idx] == zone) result.add(columns.get(idx).id());
            }
        }
        return List.copyOf(result);
    }

    /// Measures header text and realized visible cells in the specified column, resizing within its bounds.
    public VirtualTable<T> autoFitColumn(String id) {
        checkMutation();
        int col = index(id);
        var column = columns.get(col);
        if (!column.resizable()) return this;
        float needed = measureHeaderWidth(column) + 28f;
        for (var row : rows.values()) {
            @Nullable Slot slot = row.cells.get(col);
            if (slot == null) continue;
            float cellW = measureSubtreeWidth(slot) + 24f;
            if (cellW > needed) needed = cellW;
        }
        float fitted = Math.clamp(needed, column.minWidth(), column.maxWidth());
        resizeColumn(id, fitted);
        return this;
    }

    /// Estimates header label width using the active font chain when available.
    private float measureHeaderWidth(TableColumn<T> column) {
        float extra = column.comparator() == null ? 0f : 22f;
        @Nullable FontFallbackChain chain = resolveFontChain();
        if (chain == null) {
            return column.title().length() * 8f + extra;
        }
        var style = TextStyle.builder(chain, 12.5f).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 1L, 1);
        var engine = isMounted() ? runtime().textLayoutEngine() : new TextLayoutEngine();
        var result = engine.layout(TextParagraph.of(column.title(), style), limits);
        return result.extent().width() + extra;
    }

    /// Computes preferred single-line content width inside a realized cell slot without triggering relayout.
    private float measureSubtreeWidth(Widget widget) {
        if (widget instanceof TextWidget text && text.lastLayoutResult() != null) {
            return text.lastLayoutResult().extent().width();
        }
        float maxChild = 0f;
        var children = widget.children();
        for (int i = 0; i < children.size(); i++) {
            float w = measureSubtreeWidth(children.get(i));
            if (w > maxChild) maxChild = w;
        }
        if (maxChild > 0f) return maxChild;
        @Nullable LayoutGeometry g = widget.layoutGeometry();
        return g == null ? 0f : g.snappedLogicalBounds().width();
    }

    /// Rebuilds the three horizontal partition arrays and prefix sums after any column layout change.
    private void rebuildColumnZones() {
        var left = new ArrayList<Integer>();
        var center = new ArrayList<Integer>();
        var right = new ArrayList<Integer>();
        for (int idx : displayOrder) {
            if (!visible[idx]) continue;
            switch (pins[idx]) {
                case LEFT -> left.add(idx);
                case NONE -> center.add(idx);
                case RIGHT -> right.add(idx);
            }
        }
        leftCols = toArray(left);
        leftEdges = buildEdges(leftCols);
        leftWidth = (float) leftEdges[leftCols.length];

        centerCols = toArray(center);
        centerEdges = buildEdges(centerCols);
        centerWidth = (float) centerEdges[centerCols.length];

        rightCols = toArray(right);
        rightEdges = buildEdges(rightCols);
        rightWidth = (float) rightEdges[rightCols.length];
    }

    /// Converts an integer list into a primitive array.
    private static int[] toArray(List<Integer> list) {
        var out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        return out;
    }

    /// Builds prefix-sum column boundaries for a single zone.
    private double[] buildEdges(int[] cols) {
        var result = new double[cols.length + 1];
        for (int i = 0; i < cols.length; i++) result[i + 1] = result[i] + widths[cols[i]];
        return result;
    }

    /// Invalidates horizontal windows without reconstructing retained cells.
    private void invalidateRows() {
        boolean ticking = isMounted() && runtime().currentPhase() == CommitPhase.REACTIVE_PROPAGATION;
        for (var row : rows.values()) {
            if (ticking) runtime().invalidateTickerOwner(row, DirtyDomain.LAYOUT);
            else row.markDirty(DirtyDomain.LAYOUT);
        }
    }

    /// Whether newer data requires moving rows on release.
    public boolean hasPendingReorder() { return pending; }

    /// Keeps the current visual order until all outstanding locks and pointer presses end.
    public OrderLock freezeVisualOrder() {
        checkMutation();
        locks++;
        return new OrderLock();
    }

    /// Idempotent visual lock owned by this table.
    @NotNullByDefault
    public final class OrderLock implements AutoCloseable {
        /// Created only when the lock count increases.
        private OrderLock() {}

        /// Whether the lock still counts.
        private boolean held = true;

        /// Reconciles at the next commit if this was the final lock.
        @Override public void close() {
            if (!held) return;
            if (isMounted()) runtime().checkThread();
            held = false;
            locks--;
            release();
        }
    }

    /// Coalesces all deferred sorts into one selector invalidation.
    private void release() {
        if (!pending || locks != 0 || !presses.isEmpty() || !isMounted()) return;
        var phase = runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            refresh.inc();
        } else runtime().scheduleAfterCommit(refresh::inc);
    }

    // --- Inline Cell Editing ---

    /// Currently edited cell coordinate, or {@code null} when not editing.
    public @Nullable CellCoord editingCell() {
        return editing.peek();
    }

    /// Reactive signal reporting the currently edited cell coordinate.
    public ReadableSignal<@Nullable CellCoord> editingCellSignal() {
        return editing;
    }

    /// Configures whether clicking outside the active editor commits ({@code true}) or cancels ({@code false}).
    public VirtualTable<T> commitOnBlur(boolean enabled) {
        checkMutation();
        commitOnBlur = enabled;
        return this;
    }

    /// Opens an inline editor for {@code (rowKey, columnId)}, acquiring an automatic {@link OrderLock}.
    /// Returns {@code true} if editing started (or was already active for that exact cell).
    public boolean startEditing(Object rowKey, String columnId) {
        checkMutation();
        if (isDisabled()) return false;
        @Nullable Integer colIdx = positions.get(columnId);
        if (colIdx == null || !visible[colIdx] || columns.get(colIdx).editor() == null) return false;
        int rowIdx = rowPositions.getOrDefault(rowKey, -1);
        if (rowIdx < 0 || !data.containsKey(rowKey)) return false;
        var coord = new CellCoord(rowKey, columnId);
        if (coord.equals(editing.peek())) return true;
        if (editing.peek() != null) commitEdit();
        editOrderLock = freezeVisualOrder();
        scrollCellIntoView(rowIdx, colIdx);
        var context = new CellEditContext<>(data.get(rowKey), rowKey, rowIdx, columnId,
                this::commitEdit, this::cancelEdit);
        activeEditContext = context;
        activeEditorWidget = Objects.requireNonNull(columns.get(colIdx).editor()).createEditor(context);
        focusEditorPending = true;
        editing.set(coord);
        @Nullable Row row = rows.get(rowKey);
        if (row != null) row.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.LAYOUT);
        return true;
    }

    /// Commits the active cell edit, releases its {@link OrderLock}, and returns focus to the table.
    public void commitEdit() {
        checkMutation();
        finishEdit(true);
    }

    /// Cancels the active cell edit without invoking {@link CellEditContext#onCommit(Runnable)}.
    public void cancelEdit() {
        checkMutation();
        finishEdit(false);
    }

    /// Completes or discards an active inline edit cleanly.
    private void finishEdit(boolean commit) {
        @Nullable CellCoord current = editing.peek();
        if (current == null) return;
        @Nullable CellEditContext<T> ctx = activeEditContext;
        @Nullable OrderLock lock = editOrderLock;
        activeEditContext = null;
        activeEditorWidget = null;
        activeEditorSlot = null;
        editOrderLock = null;
        focusEditorPending = false;
        editing.set(null);
        if (ctx != null) {
            if (commit) ctx.runCommitHook();
            else ctx.clearCommitHook();
        }
        @Nullable Row row = rows.get(current.rowKey());
        if (row != null) row.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.LAYOUT);
        if (lock != null) lock.close();
        if (isMounted()) {
            var phase = runtime().currentPhase();
            if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                runtime().focusManager().requestFocus(new FocusTarget(this), false);
            } else {
                runtime().scheduleAfterCommit(() -> {
                    if (isMounted()) runtime().focusManager().requestFocus(new FocusTarget(this), false);
                });
            }
        }
    }

    /// Scrolls a target row and (if unpinned) column completely into view.
    private void scrollCellIntoView(int rowIdx, int colIdx) {
        double nextY = y;
        double top = rowIdx * (double) height;
        if (body > 0) {
            nextY = top < y ? top : Math.max(y, top + height - body);
        }
        double nextX = x;
        if (pins[colIdx] == ColumnPin.NONE && centerViewportWidth > 0) {
            for (int k = 0; k < centerCols.length; k++) {
                if (centerCols[k] == colIdx) {
                    double left = centerEdges[k];
                    double right = centerEdges[k + 1];
                    if (left < x) nextX = left;
                    else if (right > x + centerViewportWidth) nextX = right - centerViewportWidth;
                    break;
                }
            }
        }
        scrollTo(nextX, nextY);
    }

    /// Returns visible editable columns in visual reading order ({@code LEFT}, {@code NONE}, {@code RIGHT}).
    private List<Integer> editableColumnsInOrder() {
        var out = new ArrayList<Integer>();
        for (int idx : leftCols) if (columns.get(idx).editor() != null) out.add(idx);
        for (int idx : centerCols) if (columns.get(idx).editor() != null) out.add(idx);
        for (int idx : rightCols) if (columns.get(idx).editor() != null) out.add(idx);
        return out;
    }

    /// Advances editing to the next or previous visible editable cell, wrapping across rows.
    private void stepEditCell(int delta) {
        @Nullable CellCoord current = editing.peek();
        if (current == null || order.isEmpty()) return;
        var editable = editableColumnsInOrder();
        if (editable.isEmpty()) return;
        int colIdx = index(current.columnId());
        int ec = editable.indexOf(colIdx);
        int ri = rowPositions.getOrDefault(current.rowKey(), -1);
        if (ec < 0 || ri < 0) return;
        int nextEc = ec + delta;
        int nextRi = ri;
        if (nextEc >= editable.size()) {
            nextEc = 0;
            nextRi = Math.min(order.size() - 1, ri + 1);
            if (nextRi == ri) {
                commitEdit();
                return;
            }
        } else if (nextEc < 0) {
            nextEc = editable.size() - 1;
            nextRi = Math.max(0, ri - 1);
            if (nextRi == ri) {
                commitEdit();
                return;
            }
        }
        Object nextRowKey = order.get(nextRi);
        String nextColId = columns.get(editable.get(nextEc)).id();
        commitEdit();
        selection.selectSingle(nextRowKey);
        startEditing(nextRowKey, nextColId);
    }

    /// Tracks input changes and active theme updates without reordering during scrolling.
    @Override protected void onMount() {
        horizontalPosition.mount(runtime(), v -> x = Math.max(0, v));
        verticalPosition.mount(runtime(), v -> y = Math.max(0, v));
        watchLayout(() -> {
            items.get();
            sorts.get();
            refresh.get();
        });
        watchPaint(() -> {
            editing.get();
            Theme.from(environment());
        });
    }

    /// Forgets retired slots and releases any held edit lock safely on unmount.
    @Override protected void onUnmount() {
        driver.onUnmount();
        editorPressPointer = -1;
        clearTouchBody();
        hasLastCellClick = false;
        lastCellRowKey = null;
        horizontalPosition.unmount();
        verticalPosition.unmount();
        presses.clear();
        pressed = -1;
        reordering = false;
        reorderTargetIndex = -1;
        scrollDragAxis = 0;
        scrollDragPointer = -1;
        scrollHoverAxis = 0;
        hoverCursor = CursorShape.DEFAULT;
        @Nullable OrderLock lock = editOrderLock;
        editOrderLock = null;
        if (activeEditContext != null) {
            activeEditContext.clearCommitHook();
            activeEditContext = null;
        }
        activeEditorWidget = null;
        activeEditorSlot = null;
        focusEditorPending = false;
        if (lock != null) lock.close();
        if (!runtime().isClosed() && editing.peek() != null) {
            runtime().scheduleAfterCommit(() -> {
                if (!isMounted()) editing.set(null);
            });
        }
        lastItems = null;
        lastRefresh = -1;
        rows.clear();
        headers.clear();
        clearGenerated();
    }

    /// Updates live values even when the associated row movements are deferred.
    @Override protected void onReconcile() {
        var currentItems = items.peek();
        var activeSorts = sorts.peek();
        int currentRefresh = refresh.peek();
        if (currentItems == lastItems && activeSorts.equals(lastSorts) && currentRefresh == lastRefresh) {
            return;
        }
        var snapshot = new ArrayList<>(currentItems);
        if (!activeSorts.isEmpty()) {
            @Nullable Comparator<T> combined = null;
            for (var spec : activeSorts) {
                var base = Objects.requireNonNull(columns.get(index(spec.columnId())).comparator());
                var step = spec.direction() == SortDirection.ASCENDING ? base : base.reversed();
                combined = combined == null ? step : combined.thenComparing(step);
            }
            if (combined != null) snapshot.sort(combined);
        }
        var next = HashMap.<Object, T>newHashMap(snapshot.size());
        var sorted = new ArrayList<Object>(snapshot.size());
        for (var value : snapshot) {
            var id = Objects.requireNonNull(key.apply(value));
            if (next.put(id, value) != null) throw new IllegalArgumentException("Duplicate row key");
            sorted.add(id);
        }
        pending = !order.isEmpty() && (locks != 0 || !presses.isEmpty()) && !order.equals(sorted);
        if (pending) {
            for (var id : order) next.putIfAbsent(id, data.get(id));
        } else {
            order = List.copyOf(sorted);
            var indexMap = HashMap.<Object, Integer>newHashMap(order.size());
            for (int i = 0; i < order.size(); i++) indexMap.put(order.get(i), i);
            rowPositions = indexMap;
            if (selection.hasMissingKeys(indexMap.keySet())) {
                // An earlier post-commit action may already have replaced the source.
                runtime().scheduleAfterCommit(() -> {
                    if (rowPositions == indexMap && items.peek() == currentItems) {
                        selection.retainExisting(indexMap.keySet());
                    }
                });
            }
        }
        data = next;
        lastItems = currentItems;
        lastSorts = activeSorts;
        lastRefresh = currentRefresh;
        Signal.batch(() -> {
            for (var entry : rows.entrySet()) {
                var id = entry.getKey();
                int idx = rowPositions.getOrDefault(id, -1);
                if (idx >= 0) updateRow(entry.getValue().binding, data.get(id), idx);
            }
        });
    }

    /// Temporarily parents an inline editor widget so it can be re-attached on row rebuilds.
    @NotNullByDefault
    private static final class EditorSlot extends Component {
        /// Active inline editor widget.
        private final Widget child;

        /// Borrows a detached editor widget for this slot mount.
        EditorSlot(Widget child) {
            this.child = child;
        }

        /// Releases the editor on detach so subsequent mounts can adopt it.
        @Override protected Widget build(BuildContext cx) {
            return child;
        }
    }

    /// Accessible cell with a clipped presentation.
    @NotNullByDefault
    private static final class Slot extends ContainerWidget {
        /// Role of this heading or data field.
        private final SemanticRole role;
        /// Whether this slot currently hosts an inline editor widget.
        final boolean editing;
        /// Whether this slot was built with an opaque pinned background.
        final boolean pinned;

        /// Clips the supplied content to its column.
        Slot(SemanticRole role, Box box, boolean editing, boolean pinned) {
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
        var b = base.toLinearSrgb();
        var o = overlay.toLinearSrgb();
        float a = o.alpha();
        float inv = 1f - a;
        return Color.linearSrgb(o.c0() * a + b.c0() * inv, o.c1() * a + b.c1() * inv,
                o.c2() * a + b.c2() * inv, 1f).toSrgb();
    }

    /// A visible business row owns signals shared by its currently visible cells.
    @NotNullByDefault
    private final class Row extends ContainerWidget {
        /// Persistent selection identity.
        private final Object id;
        /// Mutable source forwarded read-only to cells.
        private final RowBinding<T> binding;
        /// Per-row selection signal so selection updates only re-evaluate affected rows' cells.
        private final ReadableBooleanSignal selected;
        /// Only the visible field wrappers remain attached.
        private Map<Integer, Slot> cells = new HashMap<>();

        /// Binds the current row snapshot.
        Row(int i) {
            id = order.get(i);
            binding = VirtualTable.this.bindRow(data.get(id), i);
            var keys = selection.selectedKeys();
            selected = Signal.computedBoolean(() -> keys.get().contains(id));
        }

        /// Tracks selection membership changes to update semantics without forcing layout.
        @Override protected void onMount() {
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
            return selection.selectedKeys().peek().contains(id) ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Creates vertically centered, padded cell content or mounts the active inline editor.
        private Slot cell(int column, boolean isEditing, boolean isPinned) {
            if (isEditing && activeEditorWidget != null) {
                var editorBox = Box.create().child(new EditorSlot(activeEditorWidget))
                        .style(s -> s.paddingInline(4).bind(StyleKey.BACKGROUND, () ->
                                Brush.solid(Theme.from(environment()).palette().surface())));
                var slot = new Slot(SemanticRole.CELL, editorBox, true, isPinned);
                activeEditorSlot = slot;
                if (focusEditorPending) {
                    focusEditorPending = false;
                    Widget editor = activeEditorWidget;
                    runtime().scheduleAfterCommit(() -> {
                        if (isMounted() && editor.isMounted()) {
                            runtime().focusManager().focusInitial(editor, FocusOrigin.PROGRAMMATIC);
                        }
                    });
                }
                return slot;
            }
            var child = columns.get(column).cellBuilder().apply(binding.value(), binding.index());
            var content = org.glavo.oruto.core.widgets.Row.create()
                    .crossAxisAlignment(CrossAxisAlignment.CENTER).children(child);
            var box = Box.create().child(content).style(s -> s.paddingInline(10).bind(StyleKey.BACKGROUND, () -> {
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
            @Nullable CellCoord edit = editing.peek();
            var next = new LinkedHashMap<Integer, Slot>();
            runtime().withVirtualization(this, scope -> {
                for (int k = first; k < limit; k++) {
                    int col = centerCols[k];
                    boolean isEdit = edit != null && edit.rowKey().equals(id) && edit.columnId().equals(columns.get(col).id());
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || old.pinned ? cell(col, isEdit, false) : old);
                }
                for (int col : leftCols) {
                    boolean isEdit = edit != null && edit.rowKey().equals(id) && edit.columnId().equals(columns.get(col).id());
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || !old.pinned ? cell(col, isEdit, true) : old);
                }
                for (int col : rightCols) {
                    boolean isEdit = edit != null && edit.rowKey().equals(id) && edit.columnId().equals(columns.get(col).id());
                    @Nullable Slot old = cells.get(col);
                    next.put(col, old == null || old.editing != isEdit || !old.pinned ? cell(col, isEdit, true) : old);
                }
                if (!children().equals(List.copyOf(next.values()))) {
                    scope.slots(next.values().toArray(Widget[]::new));
                }
            });
            cells = next;
            placeZonedColumns(cx, cells);
            return LayoutMetrics.of(constraints.maxWidth(), height);
        }
    }

    /// Places visible slots for both header and data rows using identical three-zone coordinates.
    private void placeZonedColumns(LayoutContext cx, Map<Integer, Slot> slots) {
        double visualX = horizontalPosition.visualOffset();
        float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
        for (int k = first; k < limit; k++) {
            int col = centerCols[k];
            @Nullable Slot slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, leftWidth + (float) (centerEdges[k] - visualX), 0);
        }
        for (int k = 0; k < leftCols.length; k++) {
            int col = leftCols[k];
            @Nullable Slot slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, (float) leftEdges[k], 0);
        }
        for (int k = 0; k < rightCols.length; k++) {
            int col = rightCols[k];
            @Nullable Slot slot = slots.get(col);
            if (slot == null) continue;
            cx.layout(slot, BoxConstraints.tightFor(widths[col], height), false);
            cx.place(slot, rightStart + (float) rightEdges[k], 0);
        }
    }

    /// Header clicks and drags are handled centrally before child controls.
    private Slot header(int i) {
        var column = columns.get(i);
        var caption = ActionButton.of(column.title(), () -> cycle(i, false))
                .controlStyle(ControlStyle.QUIET).variant(ControlVariant.PRIMARY);
        caption.focusable(false);
        caption.touchSlopEnabled(false);
        float rightPad = column.comparator() == null ? 0f : 22f;
        var box = Box.create().child(rightPad > 0
                ? org.glavo.oruto.core.widgets.Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexItem.grow(1).applyTo(caption), Box.create().size(rightPad, 1))
                : caption)
                .style(s -> s.paddingInline(rightPad > 0 ? 4f : 0f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle())));
        var slot = new Slot(SemanticRole.COLUMN_HEADER, box, false, pins[i] != ColumnPin.NONE);
        slot.semanticName(column.title());
        return slot;
    }

    /// Binary search inside an arbitrary sorted zone edge array.
    private static int at(double[] edges, double px) {
        int i = Arrays.binarySearch(edges, px);
        return i < 0 ? -i - 2 : i;
    }

    /// Resolves the visible column index at table-local viewport X, prioritizing pinned zones.
    private int columnAtViewportX(float vx) {
        if (leftCols.length > 0 && vx >= 0f && vx < leftWidth) {
            int k = at(leftEdges, vx);
            return k >= 0 && k < leftCols.length ? leftCols[k] : -1;
        }
        float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
        if (rightCols.length > 0 && vx >= rightStart && vx < rightStart + rightWidth) {
            int k = at(rightEdges, vx - rightStart);
            return k >= 0 && k < rightCols.length ? rightCols[k] : -1;
        }
        if (centerCols.length > 0 && vx >= leftWidth && vx < rightStart) {
            double px = x + (vx - leftWidth);
            if (px >= 0d && px < centerWidth) {
                int k = at(centerEdges, px);
                return k >= 0 && k < centerCols.length ? centerCols[k] : -1;
            }
        }
        return -1;
    }

    /// Returns the rendered trailing edge X coordinate in viewport space for a visible column.
    private float columnRightViewportX(int col) {
        switch (pins[col]) {
            case LEFT -> {
                for (int k = 0; k < leftCols.length; k++) {
                    if (leftCols[k] == col) return (float) leftEdges[k + 1];
                }
            }
            case RIGHT -> {
                float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
                for (int k = 0; k < rightCols.length; k++) {
                    if (rightCols[k] == col) return rightStart + (float) rightEdges[k + 1];
                }
            }
            case NONE -> {
                for (int k = 0; k < centerCols.length; k++) {
                    if (centerCols[k] == col) return leftWidth + (float) (centerEdges[k + 1] - x);
                }
            }
        }
        return -1f;
    }

    /// Returns the zone-relative insertion boundary X for the dragged column header indicator.
    private float reorderInsertionViewportX(ColumnPin zone, int targetIndex) {
        return switch (zone) {
            case LEFT -> {
                int clamped = Math.clamp(targetIndex, 0, leftCols.length);
                yield (float) leftEdges[clamped];
            }
            case RIGHT -> {
                float rightStart = Math.max(leftWidth, viewportWidth - rightWidth);
                int clamped = Math.clamp(targetIndex, 0, rightCols.length);
                yield rightStart + (float) rightEdges[clamped];
            }
            case NONE -> {
                int clamped = Math.clamp(targetIndex, 0, centerCols.length);
                yield leftWidth + (float) (centerEdges[clamped] - x);
            }
        };
    }

    /// Computes the target slot index within the dragged column's pin zone from pointer X.
    private int reorderTargetForX(ColumnPin zone, float vx) {
        return switch (zone) {
            case LEFT -> nearestBoundary(leftEdges, vx, 0f);
            case RIGHT -> nearestBoundary(rightEdges, vx - Math.max(leftWidth, viewportWidth - rightWidth), 0f);
            case NONE -> nearestBoundary(centerEdges, (float) (x + (vx - leftWidth)), 0f);
        };
    }

    /// Returns the column slot index whose midpoint is closest to the target position.
    private static int nearestBoundary(double[] edges, double pos, float offset) {
        int count = edges.length - 1;
        if (count <= 0) return 0;
        double adjusted = pos - offset;
        for (int i = 0; i < count; i++) {
            double mid = (edges[i] + edges[i + 1]) * 0.5d;
            if (adjusted < mid) return i;
        }
        return count - 1;
    }

    /// Maximum horizontal scroll offset of the center scrollable zone.
    private double maxScrollX() {
        return Math.max(0d, centerWidth - centerViewportWidth);
    }

    /// Data rows excluding the fixed header.
    private double bodyContentHeight() { return order.size() * (double) height; }

    /// Maximum vertical scroll offset of the data body.
    private double maxScrollY() {
        return Math.max(0d, bodyContentHeight() - body);
    }

    /// Computes visible windows in double precision before placement.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float h = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        viewportWidth = w;
        body = Math.max(0, h - height);
        centerViewportWidth = Math.max(0f, w - leftWidth - rightWidth);
        x = Math.min(x, maxScrollX());
        y = Math.min(y, maxScrollY());
        first = centerCols.length == 0 ? 0 : at(centerEdges, x);
        limit = centerViewportWidth <= 0 || centerCols.length == 0 ? first
                : Math.min(centerCols.length, at(centerEdges, Math.nextDown(x + centerViewportWidth)) + 1);
        int start = (int) (y / height);
        int end = body == 0 || w == 0 ? start : Math.min(order.size(), (int) Math.ceil((y + body) / height));
        var nextRows = new LinkedHashMap<Object, Row>();
        var nextHeaders = new LinkedHashMap<Integer, Slot>();
        runtime().withVirtualization(this, scope -> {
            var slots = new ArrayList<Widget>();
            for (int i = start; i < end; i++) {
                var id = order.get(i);
                @Nullable Row row = rows.get(id);
                if (row == null) row = new Row(i);
                nextRows.put(id, row);
                slots.add(row);
            }
            for (int k = first; k < limit; k++) {
                int col = centerCols[k];
                @Nullable Slot head = headers.get(col);
                if (head == null || head.pinned) head = header(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            for (int col : leftCols) {
                @Nullable Slot head = headers.get(col);
                if (head == null || !head.pinned) head = header(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            for (int col : rightCols) {
                @Nullable Slot head = headers.get(col);
                if (head == null || !head.pinned) head = header(col);
                nextHeaders.put(col, head);
                slots.add(head);
            }
            if (!children().equals(slots)) scope.slots(slots.toArray(Widget[]::new));
        });
        headers = nextHeaders;
        rows = nextRows;
        if (focusKey.value() != null) focusKey.realized(runtime(), rows.get(focusKey.value()));
        double visualY = verticalPosition.visualOffset();
        int i = start;
        for (var row : rows.values()) {
            cx.layout(row, BoxConstraints.tightFor(w, height), false);
            cx.place(row, 0, (float) (++i * (double) height - visualY));
        }
        placeZonedColumns(cx, headers);
        horizontalPosition.notifyMetricsChanged();
        verticalPosition.notifyMetricsChanged();
        return LayoutMetrics.of(w, h);
    }

    /// Computes scrollbar visibility and geometry.
    private boolean showVerticalBar() {
        return switch (vScrollPolicy) {
            case NEVER -> false;
            case ALWAYS -> body > 0 && viewportWidth > SCROLLBAR_HIT_WIDTH;
            case AUTO -> order.size() * (double) height > body + 0.5d && body > 0 && viewportWidth > SCROLLBAR_HIT_WIDTH;
        };
    }

    /// Computes horizontal scrollbar visibility across the center zone.
    private boolean showHorizontalBar() {
        return switch (hScrollPolicy) {
            case NEVER -> false;
            case ALWAYS -> centerViewportWidth > SCROLLBAR_HIT_WIDTH && body > SCROLLBAR_HIT_WIDTH;
            case AUTO -> centerWidth > centerViewportWidth + 0.5d && centerViewportWidth > SCROLLBAR_HIT_WIDTH && body > SCROLLBAR_HIT_WIDTH;
        };
    }

    /// Paints pinned dividers/shadows, resize grips, multi-sort badges, reorder cue, border, and dual scrollbars.
    @Override public void paintOverlay(Canvas canvas, Rect bounds) {
        var palette = Theme.from(environment()).palette();
        var activeSorts = sorts.peek();
        float rightStart = Math.max(leftWidth, bounds.width() - rightWidth);
        double visualX = horizontalPosition.visualOffset();
        float centerEnd = leftWidth + (float) (centerWidth - visualX);
        if (centerEnd < rightStart) {
            canvas.fillRect(new Rect(Math.max(leftWidth, centerEnd), 0,
                    rightStart - Math.max(leftWidth, centerEnd), height), Brush.solid(palette.surfaceSubtle()));
        }
        // Center header dividers and sort indicators
        for (int k = first; k < limit; k++) {
            int col = centerCols[k];
            float right = leftWidth + (float) (centerEdges[k + 1] - visualX);
            if (right <= leftWidth || right > rightStart + 1f) continue;
            paintHeaderChrome(canvas, col, right, activeSorts, palette);
        }
        // Left pinned header dividers and sort indicators
        for (int k = 0; k < leftCols.length; k++) {
            paintHeaderChrome(canvas, leftCols[k], (float) leftEdges[k + 1], activeSorts, palette);
        }
        // Right pinned header dividers and sort indicators
        for (int k = 0; k < rightCols.length; k++) {
            paintHeaderChrome(canvas, rightCols[k], rightStart + (float) rightEdges[k + 1], activeSorts, palette);
        }
        // Pinned boundary separator lines and soft shadows when center content is scrolled underneath
        if (leftCols.length > 0 && x > 0.5d) {
            canvas.fillRect(new Rect(leftWidth - 0.5f, 0, 1f, bounds.height()), Brush.solid(palette.border()));
            var grad = Gradient.linear(leftWidth, 0, leftWidth + PIN_SHADOW_WIDTH, 0,
                    Color.argb8(0x20000000), Color.TRANSPARENT);
            canvas.fillRect(new Rect(leftWidth, 0, PIN_SHADOW_WIDTH, bounds.height()), grad);
        }
        if (rightCols.length > 0 && x < maxScrollX() - 0.5d) {
            canvas.fillRect(new Rect(rightStart - 0.5f, 0, 1f, bounds.height()), Brush.solid(palette.border()));
            var grad = Gradient.linear(rightStart - PIN_SHADOW_WIDTH, 0, rightStart, 0,
                    Color.TRANSPARENT, Color.argb8(0x20000000));
            canvas.fillRect(new Rect(rightStart - PIN_SHADOW_WIDTH, 0, PIN_SHADOW_WIDTH, bounds.height()), grad);
        }
        // Active header drag-reorder preview and insertion bar
        if (reordering && pressed >= 0 && reorderTargetIndex >= 0) {
            float ghostW = Math.min(180f, widths[pressed]);
            var ghost = RoundedRect.of(reorderPointerX - ghostW * 0.5f, 1f, ghostW, height - 2f, 4f);
            canvas.fillRoundedRect(ghost, Brush.solid(palette.selectionFill()));
            canvas.strokeRoundedRect(ghost, 1f, Brush.solid(palette.accent()));
            int[] zoneCols = switch (pins[pressed]) {
                case LEFT -> leftCols;
                case NONE -> centerCols;
                case RIGHT -> rightCols;
            };
            int fromVis = -1;
            for (int k = 0; k < zoneCols.length; k++) {
                if (zoneCols[k] == pressed) {
                    fromVis = k;
                    break;
                }
            }
            int insertIdx = reorderTargetIndex + (fromVis >= 0 && reorderTargetIndex > fromVis ? 1 : 0);
            float barX = reorderInsertionViewportX(pins[pressed], insertIdx);
            canvas.fillRect(new Rect(barX - 1f, 0f, 2f, bounds.height()), Brush.solid(palette.accent()));
        }
        canvas.fillRect(new Rect(0, height - 1, bounds.width(), 1), Brush.solid(palette.borderSubtle()));

        // Dual-axis interactive overlay scrollbars
        boolean showV = showVerticalBar();
        boolean showH = showHorizontalBar();
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (showV) {
            double contentH = order.size() * (double) height;
            double maxOffset = Math.max(0d, contentH - body);
            float trackH = Math.max(1f, body - hReserve);
            float thumbH = maxOffset <= 0 ? trackH : Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
            float thumbY = height + (maxOffset <= 0 ? 0f : (float) ((y / maxOffset) * Math.max(0f, trackH - thumbH)));
            boolean hot = scrollHoverAxis == 1 || scrollDragAxis == 1;
            if (hot) {
                canvas.fillRect(new Rect(bounds.width() - SCROLLBAR_HIT_WIDTH, height, SCROLLBAR_HIT_WIDTH, trackH),
                        Brush.solid(palette.surfaceSubtle()));
            }
            float wBar = hot ? 7f : 4f;
            canvas.fillRoundedRect(RoundedRect.of(bounds.width() - wBar - 2f, thumbY, wBar, thumbH, wBar * 0.5f),
                    Brush.solid(hot ? palette.textSecondary() : palette.borderStrong()));
        }
        if (showH) {
            double maxOffset = maxScrollX();
            float trackW = Math.max(1f, centerViewportWidth - vReserve);
            float thumbW = maxOffset <= 0 ? trackW
                    : Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
            float thumbX = leftWidth + (maxOffset <= 0 ? 0f : (float) ((x / maxOffset) * Math.max(0f, trackW - thumbW)));
            boolean hot = scrollHoverAxis == 2 || scrollDragAxis == 2;
            if (hot) {
                canvas.fillRect(new Rect(leftWidth, bounds.height() - SCROLLBAR_HIT_WIDTH, trackW, SCROLLBAR_HIT_WIDTH),
                        Brush.solid(palette.surfaceSubtle()));
            }
            float hBar = hot ? 7f : 4f;
            canvas.fillRoundedRect(RoundedRect.of(thumbX, bounds.height() - hBar - 2f, thumbW, hBar, hBar * 0.5f),
                    Brush.solid(hot ? palette.textSecondary() : palette.borderStrong()));
        }
        if (!bounds.isEmpty()) {
            canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(0.5f, 0.5f), CornerRadii.ZERO),
                    1, Brush.solid(palette.borderSubtle()));
        }
    }

    /// Draws the resize divider, sort chevron, and optional multi-sort priority badge for one header cell.
    private void paintHeaderChrome(Canvas canvas, int col, float right,
                                   @Unmodifiable List<SortSpec> activeSorts, ThemePalette palette) {
        var column = columns.get(col);
        if (column.resizable()) {
            canvas.fillRect(new Rect(right - 2, height * .2f, 1, height * .6f), Brush.solid(palette.border()));
        }
        int sortRank = -1;
        @Nullable SortDirection dir = null;
        for (int s = 0; s < activeSorts.size(); s++) {
            if (activeSorts.get(s).columnId().equals(column.id())) {
                sortRank = s;
                dir = activeSorts.get(s).direction();
                break;
            }
        }
        if (dir != null && dir != SortDirection.NONE) {
            float side = Math.min(12, Math.min(height, widths[col] - 5));
            if (side <= 0) return;
            var icon = dir == SortDirection.ASCENDING ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
            float iconX = right - 5 - side;
            VectorIcons.paint(canvas, icon, new Rect(iconX, (height - side) / 2, side, side),
                    palette.accent(), 1.5f);
            if (activeSorts.size() > 1) {
                @Nullable FontFallbackChain chain = resolveFontChain();
                if (chain != null) {
                    if (!chain.equals(sortBadgeChain)) {
                        sortBadgeChain = chain;
                        sortBadgeCache.clear();
                    }
                    int rank = sortRank + 1;
                    var num = sortBadgeCache.computeIfAbsent(rank, r -> {
                        var style = TextStyle.builder(chain, 9.5f).build();
                        var limits = new TextLayoutConstraints(20f, WritingMode.HORIZONTAL_TB,
                                TextDirection.AUTO, TextAlign.START, 1L, 1);
                        return runtime().textLayoutEngine().layout(TextParagraph.of(Integer.toString(r), style), limits);
                    });
                    float nx = iconX - num.extent().width() - 1f;
                    float ny = (height - num.extent().height()) * 0.5f;
                    var brush = Brush.solid(palette.accent());
                    for (var span : num.positionedGlyphRuns()) {
                        canvas.drawGlyphRun(span.glyphRun(), nx, ny, brush);
                    }
                }
            }
        }
    }

    /// Resolves the inherited font chain without throwing on fontless headless platforms.
    private @Nullable FontFallbackChain resolveFontChain() {
        var env = environment();
        if (env.containsLocal(TextWidget.FONTS)) return env.get(TextWidget.FONTS);
        @Nullable FontManager fm = env.get(Environment.FONT_MANAGER);
        if (fm != null) {
            return fm.resolveChain(List.of("system-ui"), 600f, FontSlant.NORMAL,
                    FontSynthesis.ALL, env.get(Environment.LOCALE));
        }
        return null;
    }

    /// Cycles ordering for a sortable column; with {@code additive} preserves other sort columns.
    private void cycle(int i, boolean additive) {
        var column = columns.get(i);
        if (column.comparator() == null) return;
        var currentList = sorts.peek();
        if (!additive) {
            @Nullable SortDirection current = null;
            if (currentList.size() == 1 && currentList.getFirst().columnId().equals(column.id())) {
                current = currentList.getFirst().direction();
            }
            var next = switch (current == null ? SortDirection.NONE : current) {
                case NONE -> SortDirection.ASCENDING;
                case ASCENDING -> SortDirection.DESCENDING;
                case DESCENDING -> SortDirection.NONE;
            };
            sortBy(new SortSpec(column.id(), next));
            return;
        }
        var nextList = new ArrayList<SortSpec>(currentList);
        int found = -1;
        for (int s = 0; s < nextList.size(); s++) {
            if (nextList.get(s).columnId().equals(column.id())) {
                found = s;
                break;
            }
        }
        if (found < 0) {
            nextList.add(new SortSpec(column.id(), SortDirection.ASCENDING));
        } else if (nextList.get(found).direction() == SortDirection.ASCENDING) {
            nextList.set(found, new SortSpec(column.id(), SortDirection.DESCENDING));
        } else {
            nextList.remove(found);
        }
        sortBy(nextList);
    }

    /// Tests whether a viewport coordinate hits a scrollbar track (1 = vertical, 2 = horizontal, 0 = none).
    private int hitScrollBarAxis(float vx, float vy) {
        boolean showV = showVerticalBar();
        boolean showH = showHorizontalBar();
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (showV && vx >= viewportWidth - SCROLLBAR_HIT_WIDTH && vx <= viewportWidth
                && vy >= height && vy <= height + body - hReserve) {
            return 1;
        }
        if (showH && vx >= leftWidth && vx <= leftWidth + centerViewportWidth - vReserve
                && vy >= height + body - SCROLLBAR_HIT_WIDTH && vy <= height + body) {
            return 2;
        }
        return 0;
    }

    /// Handles pointer press/drag/release on one of the overlay scrollbar tracks.
    private boolean handleScrollBarPointer(PointerEvent e, float vx, float vy) {
        int id = e.pointerId();
        boolean showV = showVerticalBar();
        boolean showH = showHorizontalBar();
        float hReserve = showH ? SCROLLBAR_HIT_WIDTH : 0f;
        float vReserve = showV ? SCROLLBAR_HIT_WIDTH : 0f;
        if (scrollDragAxis == 0) {
            int hit = e.action() == PointerAction.LEAVE || e.action() == PointerAction.CANCEL ? 0 : hitScrollBarAxis(vx, vy);
            if (scrollHoverAxis != hit) {
                scrollHoverAxis = hit;
                markDirty(DirtyDomain.PAINT);
            }
            if (hit == 0 || e.action() != PointerAction.DOWN || e.button() > 1) return false;
            if (hit == 1) {
                double contentH = order.size() * (double) height;
                double maxOffset = Math.max(0d, contentH - body);
                if (maxOffset <= 0d) return false;
                float trackH = Math.max(1f, body - hReserve);
                float thumbH = Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
                float thumbY = height + (float) ((y / maxOffset) * Math.max(0f, trackH - thumbH));
                float grab = vy - thumbY;
                if (grab < 0f || grab > thumbH) {
                    scrollTo(x, Math.clamp(y + (grab < 0f ? -body * 0.9d : body * 0.9d), 0d, maxOffset));
                } else {
                    scrollDragAxis = 1;
                    scrollDragPointer = id;
                    scrollDragGrab = grab;
                    runtime().inputDispatcher().setPointerCapture(id, this, null);
                }
            } else {
                double maxOffset = maxScrollX();
                if (maxOffset <= 0d) return false;
                float trackW = Math.max(1f, centerViewportWidth - vReserve);
                float thumbW = Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
                float thumbX = leftWidth + (float) ((x / maxOffset) * Math.max(0f, trackW - thumbW));
                float grab = vx - thumbX;
                if (grab < 0f || grab > thumbW) {
                    scrollTo(Math.clamp(x + (grab < 0f ? -centerViewportWidth * 0.9d : centerViewportWidth * 0.9d), 0d, maxOffset), y);
                } else {
                    scrollDragAxis = 2;
                    scrollDragPointer = id;
                    scrollDragGrab = grab;
                    runtime().inputDispatcher().setPointerCapture(id, this, null);
                }
            }
            markDirty(DirtyDomain.PAINT);
            return true;
        }
        if (id != scrollDragPointer) return false;
        if (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL) {
            runtime().inputDispatcher().releasePointerCapture(id);
            cancelScrollDrag();
            return true;
        }
        if (e.action() == PointerAction.MOVE) {
            if (scrollDragAxis == 1) {
                double contentH = order.size() * (double) height;
                double maxOffset = Math.max(0d, contentH - body);
                float trackH = Math.max(1f, body - hReserve);
                float thumbH = Math.clamp((float) (trackH * (body / contentH)), Math.min(24f, trackH), trackH);
                float travel = Math.max(1f, trackH - thumbH);
                double nextY = maxOffset * Math.clamp((vy - height - scrollDragGrab) / travel, 0d, 1d);
                scrollTo(x, nextY);
            } else {
                double maxOffset = maxScrollX();
                float trackW = Math.max(1f, centerViewportWidth - vReserve);
                float thumbW = Math.clamp(trackW * (centerViewportWidth / centerWidth), Math.min(24f, trackW), trackW);
                float travel = Math.max(1f, trackW - thumbW);
                double nextX = maxOffset * Math.clamp((vx - leftWidth - scrollDragGrab) / travel, 0d, 1d);
                scrollTo(nextX, y);
            }
            return true;
        }
        return false;
    }

    /// Ends an active scrollbar drag gesture.
    private void cancelScrollDrag() {
        scrollDragAxis = 0;
        scrollDragPointer = -1;
        scrollDragGrab = 0f;
        repaintInteraction();
    }

    /// Cancellation during structural teardown has no remaining frame to repaint.
    private void repaintInteraction() {
        if (isMounted()) {
            var phase = runtime().currentPhase();
            if (phase != CommitPhase.IDLE && phase != CommitPhase.EVENT_BATCH && phase != CommitPhase.POST_COMMIT_EFFECTS) return;
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Returns whether {@code target} lies within the currently active inline editor slot.
    private boolean isInsideActiveEditor(Widget target) {
        @Nullable Slot editorSlot = activeEditorSlot;
        if (editorSlot == null) return false;
        for (@Nullable Widget w = target; w != null; w = w.parent()) {
            if (w == editorSlot) return true;
        }
        return false;
    }

    /// Direct manipulation of chrome or an editor takes precedence over body scrolling.
    private boolean isScrollDragSuppressed(int id) {
        return scrollDragPointer == id || pressed >= 0 && pointer == id || editorPressPointer == id;
    }

    /// Forgets a pending tap without affecting the previous completed click.
    private void clearTouchBody() {
        touchBodyPointer = -1;
        touchBodyRowKey = null;
        touchBodyCol = -1;
    }

    /// Selects a body cell and opens an editable cell on a second nearby press.
    private boolean bodyClick(Object rowKey, int column, float px, float py, int modifiers, long timestamp) {
        boolean twice = hasLastCellClick && Objects.equals(lastCellRowKey, rowKey) && lastCellCol == column
                && timestamp - lastCellClickNanos <= DOUBLE_CLICK_NANOS
                && Math.hypot(px - lastCellX, py - lastCellY) <= DOUBLE_CLICK_SLOP_DP;
        hasLastCellClick = true;
        lastCellClickNanos = timestamp;
        lastCellRowKey = rowKey;
        lastCellCol = column;
        lastCellX = px;
        lastCellY = py;
        choose(rowKey, modifiers);
        runtime().focusManager().requestFocus(new FocusTarget(this), false);
        if (!twice || !columns.get(column).editable()) return false;
        hasLastCellClick = false;
        return startEditing(rowKey, columns.get(column).id());
    }

    /// Ends a body press even when the arena takes ownership before release.
    private void releaseBody(int id) {
        if (id == touchBodyPointer) clearTouchBody();
        if (presses.remove(id)) release();
    }

    /// Handles presses in viewport coordinates, prioritizing scrollbars, resize grips, header drag, and inline edit.
    private void pointerEvent(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() == PointerAction.SCROLL) return;
        int id = e.pointerId();
        if (id == editorPressPointer && (e.action() == PointerAction.CANCEL || e.action() == PointerAction.UP)) {
            editorPressPointer = -1;
        }
        if (e.action() == PointerAction.CANCEL) {
            releaseBody(id);
            if (scrollDragPointer == id) cancelScrollDrag();
            if (pressed >= 0 && pointer == id) {
                pressed = -1;
                reordering = false;
                reorderTargetIndex = -1;
                repaintInteraction();
            }
            return;
        }
        if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) return;
        if (cx.target().isOverlay() && !presses.contains(id)) return;
        if (e.action() == PointerAction.UP && id == touchBodyPointer) {
            Object rowKey = Objects.requireNonNull(touchBodyRowKey);
            int column = touchBodyCol;
            runtime().inputDispatcher().releasePointerCapture(id);
            releaseBody(id);
            if (!isDisabled() && Math.hypot(e.x() - touchBodyX, e.y() - touchBodyY) <= 8
                    && bodyClick(rowKey, column, touchBodyX, touchBodyY, touchBodyModifiers, touchBodyTimestampNanos)) {
                cx.preventDefault();
            }
            return;
        }
        if (isDisabled()) return;
        var frame = Objects.requireNonNull(runtime().lastHitTestSnapshot());
        var bounds = Objects.requireNonNull(frame.entry(this, null)).worldBounds();
        float vx = e.x() - bounds.x();
        float vy = e.y() - bounds.y();

        // Scrollbar hover & drag always takes precedence over row selection / cell editing.
        if (handleScrollBarPointer(e, vx, vy)) {
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }

        // Update resize cursor when hovering header dividers without an active drag.
        if (e.action() == PointerAction.MOVE && pressed < 0) {
            CursorShape nextCursor = CursorShape.DEFAULT;
            if (vy >= 0f && vy < height) {
                int hoverCol = columnAtViewportX(vx);
                if (hoverCol >= 0 && columns.get(hoverCol).resizable()) {
                    float right = columnRightViewportX(hoverCol);
                    if (right >= 0f && right - vx >= 0f && right - vx <= RESIZE_GRIP_DP) {
                        nextCursor = CursorShape.RESIZE_EW;
                    }
                }
            }
            hoverCursor = nextCursor;
        } else if (e.action() == PointerAction.LEAVE) {
            hoverCursor = CursorShape.DEFAULT;
        }

        switch (e.action()) {
            case DOWN -> {
                if (editorPressPointer == id) editorPressPointer = -1;
                if (editing.peek() != null && isInsideActiveEditor(cx.target())) {
                    editorPressPointer = id;
                    return;
                }
                if (editing.peek() != null) {
                    if (commitOnBlur) commitEdit();
                    else cancelEdit();
                }
                int i = columnAtViewportX(vx);
                if (i < 0 || i >= columns.size()) return;
                if (vy < height) {
                    if (pressed != -1) return;
                    float right = columnRightViewportX(i);
                    boolean onGrip = columns.get(i).resizable() && right >= 0f && right - vx <= RESIZE_GRIP_DP;
                    if (onGrip && hasLastGripClick && lastGripCol == i
                            && e.timestampNanos() - lastGripClickNanos <= DOUBLE_CLICK_NANOS
                            && Math.abs(e.x() - lastGripX) <= DOUBLE_CLICK_SLOP_DP) {
                        hasLastGripClick = false;
                        lastGripCol = -1;
                        autoFitColumn(columns.get(i).id());
                        cx.preventDefault();
                        return;
                    }
                    if (onGrip) {
                        hasLastGripClick = true;
                        lastGripClickNanos = e.timestampNanos();
                        lastGripCol = i;
                        lastGripX = e.x();
                    } else {
                        hasLastGripClick = false;
                    }
                    pressed = i;
                    pointer = id;
                    startX = e.x();
                    startWidth = widths[i];
                    sizing = onGrip;
                    reordering = false;
                    reorderTargetIndex = -1;
                    reorderPointerX = vx;
                    cx.preventDefault();
                    runtime().focusManager().requestFocus(new FocusTarget(this), false);
                    runtime().inputDispatcher().setPointerCapture(id, this, null, PointerCaptureMode.EXCLUSIVE);
                    return;
                }
                int row = (int) Math.floor((vy - height + y) / height);
                if (row < 0 || row >= order.size()) return;
                Object rowKey = order.get(row);
                if (e.kind() == PointerKind.TOUCH) {
                    if (touchBodyPointer >= 0) return;
                    // A nested viewport owns its own taps and may capture this contact.
                    for (@Nullable Widget w = cx.target(); w != this && w != null; w = w.parent()) {
                        if (w instanceof ScrollableViewport) return;
                    }
                    touchBodyPointer = id;
                    touchBodyRowKey = rowKey;
                    touchBodyCol = i;
                    touchBodyX = e.x();
                    touchBodyY = e.y();
                    touchBodyModifiers = e.modifiersMask();
                    touchBodyTimestampNanos = e.timestampNanos();
                } else if (bodyClick(rowKey, i, e.x(), e.y(), e.modifiersMask(), e.timestampNanos())) {
                    cx.preventDefault();
                    return;
                }
                presses.add(id);
                runtime().inputDispatcher().setPointerCapture(id, this, null, PointerCaptureMode.INTERRUPTIBLE);
            }
            case MOVE -> {
                if (pressed >= 0 && id == pointer) {
                    if (sizing) {
                        resizeColumn(columns.get(pressed).id(), startWidth + (e.x() - startX));
                    } else if (columns.get(pressed).reorderable()) {
                        if (!reordering && Math.abs(e.x() - startX) >= HEADER_DRAG_THRESHOLD_DP) {
                            reordering = true;
                        }
                        if (reordering) {
                            reorderPointerX = vx;
                            reorderTargetIndex = reorderTargetForX(pins[pressed], vx);
                            markDirty(DirtyDomain.PAINT);
                        }
                    }
                }
            }
            case UP -> {
                if ((pressed >= 0 && id == pointer) || presses.contains(id)) {
                    runtime().inputDispatcher().releasePointerCapture(id);
                }
                if (pressed >= 0 && id == pointer) {
                    int i = pressed;
                    boolean wasSizing = sizing;
                    boolean wasReordering = reordering;
                    int dropTarget = reorderTargetIndex;
                    pressed = -1;
                    sizing = false;
                    reordering = false;
                    reorderTargetIndex = -1;
                    if (wasReordering && dropTarget >= 0) {
                        int mapped = visibleToZoneIndex(pins[i], dropTarget);
                        reorderColumn(columns.get(i).id(), mapped);
                        markDirty(DirtyDomain.PAINT);
                    } else if (!wasSizing && vy >= 0f && vy < height && columnAtViewportX(vx) == i) {
                        cycle(i, (e.modifiersMask() & KeyEvent.SHIFT) != 0);
                    }
                }
                releaseBody(id);
            }
            default -> {}
        }
    }

    /// Maps a visible column slot index within {@code zone} to its position among all columns in that zone.
    private int visibleToZoneIndex(ColumnPin zone, int visibleIndex) {
        int[] visibleCols = switch (zone) {
            case LEFT -> leftCols;
            case NONE -> centerCols;
            case RIGHT -> rightCols;
        };
        if (visibleCols.length == 0) return 0;
        int targetCol = visibleCols[Math.clamp(visibleIndex, 0, visibleCols.length - 1)];
        int zonePos = 0;
        for (int idx : displayOrder) {
            if (pins[idx] != zone) continue;
            if (idx == targetCol) return zonePos;
            zonePos++;
        }
        return zonePos;
    }

    /// Applies desktop selection modifiers.
    private void choose(Object id, int modifiers) {
        if ((modifiers & KeyEvent.SHIFT) != 0) selection.selectRange(order, id);
        else if ((modifiers & environment().get(PlatformEtiquette.KEY).primaryModifierMask()) != 0) selection.toggle(id);
        else selection.selectSingle(id);
    }

    /// Handles keyboard navigation, Escape header-reorder cancel, and F2 inline edit entry.
    private void keyEvent(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() == KeyAction.UP || isDisabled()) return;
        if (e.physicalKey() == PhysicalKey.ESCAPE && reordering) {
            reordering = false;
            pressed = -1;
            reorderTargetIndex = -1;
            runtime().inputDispatcher().releasePointerCapture(pointer);
            markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
            return;
        }
        if (order.isEmpty()) return;
        if (e.physicalKey() == PhysicalKey.F2 && editing.peek() == null) {
            var editable = editableColumnsInOrder();
            if (!editable.isEmpty()) {
                @Nullable Object active = selection.activeKey();
                Object rowKey = active != null && order.contains(active) ? active : order.getFirst();
                startEditing(rowKey, columns.get(editable.getFirst()).id());
                cx.preventDefault();
            }
            return;
        }
        @Nullable Object active = selection.activeKey();
        int current = active == null ? -1 : rowPositions.getOrDefault(active, -1);
        int page = Math.max(1, (int) (body / height));
        int next = switch (e.physicalKey()) {
            case UP -> Math.max(0, current - 1);
            case DOWN -> Math.min(order.size() - 1, current + 1);
            case PAGE_UP -> Math.max(0, current - page);
            case PAGE_DOWN -> Math.min(order.size() - 1, current + page);
            case HOME -> 0;
            case END -> order.size() - 1;
            default -> -1;
        };
        if (next < 0) return;
        cx.preventDefault();
        choose(order.get(next), e.modifiersMask());
        double top = next * (double) height;
        scrollTo(x, top < y ? top : Math.max(y, top + height - body));
    }

    /// Intercepts Escape, Enter, and Tab/Shift+Tab bubbling out of an active inline cell editor.
    private void editingKeyEvent(RoutedEventContext<KeyEvent> cx) {
        if (editing.peek() == null || cx.isDefaultPrevented()) return;
        var e = cx.event();
        if (e.action() != KeyAction.DOWN) return;
        switch (e.physicalKey()) {
            case ESCAPE -> {
                cancelEdit();
                cx.preventDefault();
                cx.stopPropagation();
            }
            case ENTER -> {
                commitEdit();
                cx.preventDefault();
                cx.stopPropagation();
            }
            case TAB -> {
                stepEditCell((e.modifiersMask() & KeyEvent.SHIFT) != 0 ? -1 : 1);
                cx.preventDefault();
                cx.stopPropagation();
            }
            default -> {}
        }
    }

    /// Business identity of the focused slot.
    private final FocusKey focusKey = new FocusKey(this, child -> {
        for (var entry : rows.entrySet()) {
            if (entry.getValue() == child) return entry.getKey();
        }
        return null;
    });

    /// Continues vertical traversal in visual row order.
    @Override public boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin) {
        if (direction == FocusDirection.LEFT || direction == FocusDirection.RIGHT) return false;
        var key = focusKey.value() == null ? selection.activeKey() : focusKey.value();
        int current = key == null ? -1 : rowPositions.getOrDefault(key, -1);
        int next = current + (direction == FocusDirection.DOWN ? 1 : -1);
        if (next < 0 || next >= order.size()) return false;
        var id = order.get(next);
        if (focusKey.value() == null) choose(id, 0);
        else if (!focusKey.move(id, rows.get(id), origin)) return false;
        double top = next * (double) height;
        scrollTo(x, top < y ? top : Math.max(y, top + height - body));
        return true;
    }
}
