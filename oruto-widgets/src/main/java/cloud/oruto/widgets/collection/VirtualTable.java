package cloud.oruto.widgets.collection;

import cloud.oruto.core.focus.*;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.reactive.*;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.CommitPhase;
import cloud.oruto.core.component.*;
import cloud.oruto.core.control.PartId;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.*;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.semantics.*;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.icon.VectorIcons;
import cloud.oruto.widgets.theme.*;
import java.util.*;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Fixed-height, keyed table with a pinned header and independently virtualized columns.
/// During interaction the order is stable, including rows awaiting removal.
@NotNullByDefault
@SuppressWarnings("exports")
public final class VirtualTable<T> extends ContainerWidget implements OverlayPainter, VirtualFocusHost {
    /// Immutable row snapshots.
    private final ReadableSignal<List<T>> items;
    /// Unique stable identity.
    private final Function<? super T, ?> key;
    /// Shared descriptions in display order.
    private final @Unmodifiable List<TableColumn<T>> columns;
    /// Column identifiers mapped to positions.
    private final Map<String, Integer> positions = new HashMap<>();
    /// Height of both the header and a data row.
    private final float height;
    /// Current column widths.
    private final float[] widths;
    /// Shared column boundaries in document coordinates.
    private final double[] edges;
    /// Active row selection.
    private final SelectionModel<Object> selection;
    /// Requested sort, applied on reconciliation.
    private final Signal<SortSpec> sort;
    /// Explicit release invalidates the structural selector.
    private final IntSignal refresh = Signal.ofInt(0);
    /// Retained business keys in visual order.
    private @Unmodifiable List<Object> order = List.of();
    /// Latest values by stable identity.
    private Map<Object, T> data = new HashMap<>();
    /// Visible header cells by column.
    private Map<Integer, Slot> headers = new HashMap<>();
    /// Visible data rows by business key.
    private Map<Object, Row> rows = new HashMap<>();
    /// Pressed pointers holding a visual lock.
    private final Set<Integer> presses = new HashSet<>();
    /// Outstanding explicit locks.
    private int locks;
    /// Sorting or membership changes deferred until the last release.
    private boolean pending;
    /// Horizontal document coordinate.
    private double x;
    /// Vertical document coordinate, excluding header.
    private double y;
    /// Viewport height available to rows.
    private float body;
    /// Viewport width available to columns.
    private float viewportWidth;
    /// First intersecting column.
    private int first;
    /// Exclusive upper column bound.
    private int limit;
    /// Pointer tracking a divider or header.
    private int pointer;
    /// Column currently being pressed.
    private int pressed = -1;
    /// Whether this press started in the resize handle.
    private boolean sizing;
    /// Pointer position at grab.
    private float startX;
    /// Width at grab.
    private float startWidth;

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
        widths = new float[columns.size()];
        edges = new double[columns.size() + 1];
        for (int i = 0; i < columns.size(); i++) {
            var column = columns.get(i);
            if (positions.put(column.id(), i) != null) throw new IllegalArgumentException("Duplicate column");
            widths[i] = column.width();
        }
        indexWidths();
        sort = Signal.of(new SortSpec(columns.getFirst().id(), SortDirection.NONE));
        focusable(true);
        onPointer(EventPhase.CAPTURING, this::pointerEvent);
        onPointer(EventPhase.AT_TARGET, this::pointerEvent);
        onPointer(EventPhase.BUBBLING, this::pointerEvent);
        onKey(EventPhase.AT_TARGET, this::keyEvent);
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

    /// Current horizontal offset.
    public double scrollX() { return x; }

    /// Current vertical offset.
    public double scrollY() { return y; }

    /// Clamps to the document at measurement time.
    public VirtualTable<T> scrollTo(double horizontal, double vertical) {
        checkMutation();
        if (!Double.isFinite(horizontal) || !Double.isFinite(vertical)) {
            throw new IllegalArgumentException("Nonfinite offset");
        }
        if (x != horizontal) invalidateRows();
        x = Math.max(0, horizontal);
        y = Math.max(0, vertical);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Scrolls by logical distances.
    public VirtualTable<T> scrollBy(double dx, double dy) { return scrollTo(x + dx, y + dy); }

    /// Current row selection.
    public SelectionModel<Object> selection() { return selection; }

    /// Committed row keys including offscreen rows.
    public @Unmodifiable List<Object> visualKeys() { return order; }

    /// Latest requested order.
    public SortSpec sortSpec() { return sort.peek(); }

    /// Requests a stable sort at the next structural phase.
    public VirtualTable<T> sortBy(SortSpec spec) {
        checkMutation();
        if (columns.get(index(spec.columnId())).comparator() == null && spec.direction() != SortDirection.NONE) {
            throw new IllegalArgumentException("Unsortable column");
        }
        sort.set(spec);
        return this;
    }

    /// Finds a valid column.
    private int index(String id) {
        @Nullable Integer i = positions.get(id);
        if (i == null) throw new IllegalArgumentException("Unknown column");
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
        widths[i] = Math.clamp(width, column.minWidth(), column.maxWidth());
        indexWidths();
        invalidateRows();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Recomputes shared edges after a width change.
    private void indexWidths() {
        for (int i = 0; i < widths.length; i++) edges[i + 1] = edges[i] + widths[i];
    }

    /// Invalidates horizontal windows without reconstructing retained cells.
    private void invalidateRows() {
        for (var row : rows.values()) row.markDirty(DirtyDomain.LAYOUT);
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

    /// Tracks input changes and active theme updates without reordering during scrolling.
    @Override protected void onMount() {
        watchLayout(() -> {
            items.get();
            sort.get();
            refresh.get();
            Theme.from(environment());
        });
    }

    /// Forgets retired slots on remount.
    @Override protected void onUnmount() {
        presses.clear();
        pressed = -1;
        rows.clear();
        headers.clear();
        clearGenerated();
    }

    /// Updates live values even when the associated row movements are deferred.
    @Override protected void onReconcile() {
        var spec = sort.peek();
        var snapshot = new ArrayList<>(items.peek());
        if (spec.direction() != SortDirection.NONE) {
            var cmp = Objects.requireNonNull(columns.get(index(spec.columnId())).comparator());
            snapshot.sort(spec.direction() == SortDirection.ASCENDING ? cmp : cmp.reversed());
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
        } else order = List.copyOf(sorted);
        data = next;
        Signal.batch(() -> {
            for (int i = 0; i < order.size(); i++) {
                var id = order.get(i);
                @Nullable Row row = rows.get(id);
                if (row != null) updateRow(row.binding, data.get(id), i);
            }
        });
    }

    /// Accessible cell with a clipped presentation.
    @NotNullByDefault
    private static final class Slot extends ContainerWidget {
        /// Role of this heading or data field.
        private final SemanticRole role;

        /// Clips the supplied content to its column.
        Slot(SemanticRole role, Box box) {
            this.role = role;
            children(box.clipContent(true));
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        /// Native table cell role.
        @Override public SemanticRole semanticRole() { return role; }
    }

    /// A visible business row owns signals shared by its currently visible cells.
    @NotNullByDefault
    private final class Row extends ContainerWidget {
        /// Persistent selection identity.
        private final Object id;
        /// Mutable source forwarded read-only to cells.
        private final RowBinding<T> binding;
        /// Only the visible field wrappers remain attached.
        private Map<Integer, Slot> cells = new HashMap<>();

        /// Binds the current row snapshot.
        Row(int i) {
            id = order.get(i);
            binding = VirtualTable.this.bindRow(data.get(id), i);
        }

        /// Tracks selection membership changes to update semantics without forcing layout.
        @Override protected void onMount() {
            boolean[] selected = {selection.selectedKeys().peek().contains(id)};
            watchPaintChange(() -> {
                boolean next = selection.selectedKeys().get().contains(id);
                if (next == selected[0]) return false;
                selected[0] = next;
                return true;
            });
        }

        /// Announces a table row.
        @Override public SemanticRole semanticRole() { return SemanticRole.ROW; }

        /// Projects selection independently of keyboard focus without reactive tracking.
        @Override public int semanticFlags(@Nullable PartId part) {
            return selection.selectedKeys().peek().contains(id) ? SemanticFlag.SELECTED.mask() : 0;
        }

        /// Creates vertically centered, padded cell content on entry into the horizontal window.
        private Slot cell(int column) {
            var child = columns.get(column).cellBuilder().apply(binding.value(), binding.index());
            var content = cloud.oruto.core.widgets.Row.create()
                    .crossAxisAlignment(CrossAxisAlignment.CENTER).children(child);
            var box = Box.create().child(content).style(s -> s.paddingInline(10).bind(StyleKey.BACKGROUND, () -> {
                var palette = Theme.from(environment()).palette();
                return Brush.solid(selection.selectedKeys().get().contains(id)
                        ? palette.selectionFill() : Color.TRANSPARENT);
            }));
            return new Slot(SemanticRole.CELL, box);
        }

        /// Retains the intersection with the preceding column window.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            var next = new LinkedHashMap<Integer, Slot>();
            runtime().withVirtualization(this, scope -> {
                for (int i = first; i < limit; i++) {
                    @Nullable Slot old = cells.get(i);
                    next.put(i, old == null ? cell(i) : old);
                }
                if (!next.equals(cells)) scope.slots(next.values().toArray(Widget[]::new));
            });
            cells = next;
            placeColumns(cx, cells);
            return LayoutMetrics.of(constraints.maxWidth(), height);
        }
    }

    /// Uses the same boundaries for pinned headings and data cells.
    private void placeColumns(LayoutContext cx, Map<Integer, Slot> slots) {
        for (var entry : slots.entrySet()) {
            int i = entry.getKey();
            cx.layout(entry.getValue(), BoxConstraints.tightFor(widths[i], height), false);
            cx.place(entry.getValue(), (float) (edges[i] - x), 0);
        }
    }

    /// Header clicks and drags are handled centrally before child controls.
    private Slot header(int i) {
        var column = columns.get(i);
        var caption = ActionButton.of(column.title(), () -> cycle(i))
                .controlStyle(ControlStyle.QUIET).variant(ControlVariant.PRIMARY);
        if (column.comparator() == null) caption.style(s -> s.cursor(CursorShape.DEFAULT));
        caption.focusable(false);
        caption.touchSlopEnabled(false);
        float rightPad = column.comparator() == null ? 0f : 18f;
        var box = Box.create().child(rightPad > 0
                ? cloud.oruto.core.widgets.Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        cloud.oruto.core.widgets.FlexItem.grow(1).applyTo(caption), Box.create().size(rightPad, 1))
                : caption)
                .style(s -> s.paddingInline(rightPad > 0 ? 4f : 0f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceSubtle())));
        var slot = new Slot(SemanticRole.COLUMN_HEADER, box);
        slot.semanticName(column.title());
        return slot;
    }

    /// Binary search for a column intersecting a content coordinate.
    private int at(double px) {
        int i = Arrays.binarySearch(edges, px);
        return i < 0 ? -i - 2 : i;
    }

    /// Computes visible windows in double precision before placement.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float w = Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth();
        float h = Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight();
        viewportWidth = w;
        body = Math.max(0, h - height);
        x = Math.min(x, Math.max(0, edges[widths.length] - w));
        y = Math.min(y, Math.max(0, (double) height * order.size() - body));
        first = at(x);
        limit = w == 0 ? first : Math.min(widths.length, at(Math.nextDown(x + w)) + 1);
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
            for (int i = first; i < limit; i++) {
                @Nullable Slot head = headers.get(i);
                if (head == null) head = header(i);
                nextHeaders.put(i, head);
                slots.add(head);
            }
            if (!children().equals(slots)) scope.slots(slots.toArray(Widget[]::new));
        });
        headers = nextHeaders;
        rows = nextRows;
        if (focusKey.value() != null) focusKey.realized(runtime(), rows.get(focusKey.value()));
        int i = start;
        for (var row : rows.values()) {
            cx.layout(row, BoxConstraints.tightFor(w, height), false);
            cx.place(row, 0, (float) (++i * (double) height - y));
        }
        placeColumns(cx, headers);
        return LayoutMetrics.of(w, h);
    }

    /// Marks visible resize grips, sort arrows, header divider, border and scrollbar thumb.
    @Override public void paintOverlay(Canvas canvas, Rect bounds) {
        var palette = Theme.from(environment()).palette();
        var spec = sort.peek();
        float totalW = (float) (edges[widths.length] - x);
        if (totalW < bounds.width()) {
            canvas.fillRect(new Rect(totalW, 0, bounds.width() - totalW, height), Brush.solid(palette.surfaceSubtle()));
        }
        for (int i = first; i < limit; i++) {
            var column = columns.get(i);
            float right = (float) (edges[i + 1] - x);
            if (column.resizable()) {
                canvas.fillRect(new Rect(right - 2, height * .2f, 1, height * .6f), Brush.solid(palette.border()));
            }
            if (column.id().equals(spec.columnId()) && spec.direction() != SortDirection.NONE) {
                float side = Math.min(12, Math.min(height, widths[i] - 5));
                if (side <= 0) continue;
                var icon = spec.direction() == SortDirection.ASCENDING
                        ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN;
                VectorIcons.paint(canvas, icon, new Rect(right - 5 - side, (height - side) / 2, side, side),
                        palette.accent(), 1.5f);
            }
        }
        canvas.fillRect(new Rect(0, height - 1, bounds.width(), 1), Brush.solid(palette.borderSubtle()));
        double contentH = order.size() * (double) height;
        if (contentH > body && body > 0 && bounds.width() > 6) {
            double maxOffset = contentH - body;
            float thumbH = Math.max(20f, (float) (body * body / contentH));
            float thumbY = height + (float) ((y / maxOffset) * Math.max(0, body - thumbH));
            canvas.fillRoundedRect(RoundedRect.of(bounds.width() - 5, thumbY, 4, thumbH, 2),
                    Brush.solid(palette.borderStrong()));
        }
        if (!bounds.isEmpty()) {
            canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(0.5f, 0.5f),
                    cloud.oruto.base.geometry.CornerRadii.ZERO), 1, Brush.solid(palette.borderSubtle()));
        }
    }

    /// Visits all three ordering states of a sortable header.
    private void cycle(int i) {
        var column = columns.get(i);
        if (column.comparator() == null) return;
        var current = sort.peek();
        var direction = column.id().equals(current.columnId()) ? current.direction() : SortDirection.NONE;
        sortBy(new SortSpec(column.id(), switch (direction) {
            case NONE -> SortDirection.ASCENDING;
            case ASCENDING -> SortDirection.DESCENDING;
            case DESCENDING -> SortDirection.NONE;
        }));
    }

    /// Handles presses in viewport coordinates, leaving scroll events to AT_TARGET/BUBBLING.
    private void pointerEvent(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() == PointerAction.SCROLL) {
            if (cx.phase() == EventPhase.CAPTURING || cx.isDefaultPrevented()) return;
            double maxX = Math.max(0d, edges[widths.length] - viewportWidth);
            double maxY = Math.max(0d, order.size() * (double) height - body);
            double nextX = Math.clamp(x + e.scrollDeltaX(), 0d, maxX);
            double nextY = Math.clamp(y + e.scrollDeltaY(), 0d, maxY);
            if (nextX == x && nextY == y) return;
            scrollTo(nextX, nextY);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (cx.phase() == EventPhase.BUBBLING) return;
        if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) return;
        if (cx.target().isOverlay() && !presses.contains(e.pointerId())) return;
        if (e.action() == PointerAction.CANCEL) {
            if (pointer == e.pointerId()) pressed = -1;
            if (presses.remove(e.pointerId())) release();
            return;
        }
        var frame = Objects.requireNonNull(runtime().lastHitTestSnapshot());
        var bounds = Objects.requireNonNull(frame.entry(this, null)).worldBounds();
        double px = x + (e.x() - bounds.x());
        double py = e.y() - bounds.y();
        int id = e.pointerId();
        switch (e.action()) {
            case DOWN -> {
                int i = at(px);
                if (i < 0 || i >= columns.size()) return;
                if (py < height) {
                    if (pressed != -1) return;
                    pressed = i;
                    pointer = id;
                    startX = e.x();
                    startWidth = widths[i];
                    sizing = columns.get(i).resizable() && edges[i + 1] - px <= 5;
                    cx.preventDefault();
                } else {
                    int row = (int) Math.floor((py - height + y) / height);
                    if (row < 0 || row >= order.size()) return;
                    presses.add(id);
                    choose(order.get(row), e.modifiersMask());
                }
                runtime().focusManager().requestFocus(new FocusTarget(this), false);
                runtime().inputDispatcher().setPointerCapture(id, this, null);
            }
            case MOVE -> {
                if (pressed >= 0 && id == pointer && sizing) {
                    resizeColumn(columns.get(pressed).id(), startWidth + (e.x() - startX));
                }
            }
            case UP -> {
                runtime().inputDispatcher().releasePointerCapture(id);
                if (pressed >= 0 && id == pointer) {
                    int i = pressed;
                    pressed = -1;
                    if (!sizing && py >= 0 && py < height && at(px) == i) cycle(i);
                }
                if (presses.remove(id)) release();
            }
            default -> {}
        }
    }

    /// Applies desktop selection modifiers.
    private void choose(Object id, int modifiers) {
        if ((modifiers & KeyEvent.SHIFT) != 0) selection.selectRange(order, id);
        else if ((modifiers & environment().get(PlatformEtiquette.KEY).primaryModifierMask()) != 0) selection.toggle(id);
        else selection.selectSingle(id);
    }

    /// Moves focus and scrolls the new row completely into the body.
    private void keyEvent(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (order.isEmpty() || e.action() == KeyAction.UP || isDisabled()) return;
        @Nullable Object active = selection.activeKey();
        int current = active == null ? -1 : order.indexOf(active);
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
        int current = key == null ? -1 : order.indexOf(key);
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
