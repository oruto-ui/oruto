package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.widgets.theme.*;
import java.util.*;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Common fixed-pitch virtualizer. Slot identities and bindings survive reordering.
@NotNullByDefault
abstract class VirtualCells<T> extends ContainerWidget implements ScrollableViewport, OverlayPainter, VirtualFocusHost {
    /// This viewport scrolls vertically only.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() { return null; }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.offset, () -> 0, this::limit,
            () -> this.viewport, this::contentExtent, this::scrollTo);

    /// Current vertical document position.
    @Override public ScrollPosition verticalScrollPosition() { return verticalPosition; }

    /// Binds an optional vertical controller for this viewport's lifetime.
    final void bindController(@Nullable ScrollController controller) {
        checkMutation();
        verticalPosition.controller(controller);
    }

    /// Bound content owned by one visible key.
    @NotNullByDefault
    private record Slot<T>(RowBinding<T> binding, Widget widget) {}

    /// Membership and navigation by key.
    final SelectionModel<Object> selection;
    /// Logical row height excluding the gap.
    final float height;
    /// Distance between row origins.
    final double pitch;
    /// Additional realization margin above and below the viewport.
    private final float overscan;
    /// Upper bound on new slots in one commit.
    private final int budget;
    /// Current projection in document order.
    @Unmodifiable List<T> values = List.of();
    /// Keys in document order.
    @Unmodifiable List<Object> keys = List.of();
    /// Positions in the full projection.
    private final Map<Object, Integer> positions = new HashMap<>();
    /// Mounted slots only.
    private Map<Object, Slot<T>> slots = new LinkedHashMap<>();
    /// Horizontal pitch including the gap.
    double stride;
    /// Visible width.
    float width;
    /// Logical viewport height.
    float viewport;
    /// Number of slots per row.
    int columns = 1;
    /// Absolute document offset.
    double offset;

    /// Installs keyboard and pointer routing for the single focus stop.
    @SuppressWarnings("this-escape")
    VirtualCells(float height, float rowGap, float overscan, int budget, SelectionModel<Object> selection) {
        if (!(height > 0) || rowGap < 0 || overscan < 0 || budget <= 0
                || !Float.isFinite(height + rowGap + overscan)) throw new IllegalArgumentException("Invalid viewport");
        this.height = height;
        this.overscan = overscan;
        this.budget = budget;
        this.selection = Objects.requireNonNull(selection);
        pitch = (double) height + rowGap;
        focusable(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);
        onPointer(EventPhase.AT_TARGET, this::pointer);
        onPointer(EventPhase.BUBBLING, this::pointer);
        onKey(EventPhase.AT_TARGET, this::key);
    }

    /// Snapshot with stable identity between data changes.
    abstract @Unmodifiable List<T> source();

    /// Stable business key.
    abstract Object keyOf(T value);

    /// Creates one slot and its bindings.
    abstract Widget build(ReadableSignal<T> value, ReadableIntSignal index);

    /// Selection shared with the caller.
    public final SelectionModel<Object> selection() { return selection; }

    /// Logical viewport origin.
    public final double scrollY() { return offset; }

    /// Scroll revision input.
    @Override
    public final double viewportOffsetY() { return offset; }

    /// Maximum logical offset.
    private double limit() {
        return Math.max(0, contentExtent() - viewport);
    }

    /// Document length excluding the trailing row gap.
    private double contentExtent() {
        return values.isEmpty() ? 0 : (Math.ceilDiv(values.size(), columns) - 1) * pitch + height;
    }

    /// Seeks vertically with double precision.
    public final void scrollTo(double y) {
        checkMutation();
        if (!Double.isFinite(y)) throw new IllegalArgumentException("Invalid scroll");
        offset = Math.clamp(y, 0, viewport == 0 ? Double.MAX_VALUE : limit());
        scrolled();
        verticalPosition.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Moves by logical units.
    public final void scrollBy(double dy) { scrollTo(offset + dy); }

    /// Recomputes any ongoing interaction in content coordinates.
    void scrolled() {}

    /// Mounted cell at an index or null outside the realization window.
    public final @Nullable Widget realizedItem(int index) {
        if (index < 0 || index >= keys.size()) return null;
        @Nullable var slot = slots.get(keys.get(index));
        return slot == null ? null : slot.widget();
    }

    /// The viewport owns its realized slots.
    @Override
    public final ContainerWidget children(Widget... widgets) {
        throw new UnsupportedOperationException("Use the data source");
    }

    /// Tracks projection and selection throughout this mount.
    @Override
    protected final void onMount() {
        verticalPosition.mount(runtime(), v -> offset = Math.max(0, v));
        watchLayout(this::source);
        watchPaint(() -> {
            selection.selectedKeys().get();
            Theme.from(environment());
        });
    }

    /// Refreshes retained bindings before measurement.
    @Override
    protected final void onReconcile() {
        var next = source();
        if (next != values) updateProjection(next);
        if (selection.hasMissingKeys(positions.keySet())) {
            // An earlier post-commit action may already have replaced the source.
            runtime().scheduleAfterCommit(() -> {
                if (values == next && source() == next) selection.retainExisting(positions.keySet());
            });
        }
    }

    /// Reindexes the new snapshot and updates retained cells without changing selection.
    private void updateProjection(@Unmodifiable List<T> next) {
        var order = new ArrayList<Object>(next.size());
        positions.clear();
        for (T item : next) {
            var id = Objects.requireNonNull(keyOf(item));
            if (positions.put(id, order.size()) != null) throw new IllegalArgumentException("Duplicate key");
            order.add(id);
        }
        keys = List.copyOf(order);
        values = next;
        for (var entry : slots.entrySet()) {
            @Nullable Integer i = positions.get(entry.getKey());
            if (i == null) continue;
            var slot = entry.getValue();
            updateRow(slot.binding(), values.get(i), i);
        }
    }

    /// Discards bindings at the end of this mount.
    @Override
    protected void onUnmount() {
        verticalPosition.unmount();
        slots.clear();
        clearGenerated();
    }

    /// This viewport clips all slot drawings.
    @Override
    public final boolean isViewportClipBoundary() { return true; }

    /// A viewport does not expose content baselines.
    @Override
    public final boolean exportsDynamicBaseline() { return false; }

    /// Number of columns and pitch for this viewport.
    void configure() {
        stride = width;
    }

    /// Single-column trees fill the viewport.
    float cellWidth() { return width; }

    /// Index of the first row whose content intersects a position.
    final int first(double y) {
        return Math.max(0, (int) (Math.floor((y - height) / pitch) + 1));
    }

    /// Reuses keyed slots, only converting the viewport-relative difference to float.
    @Override
    public final LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        width = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : limits.minWidth();
        viewport = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : limits.minHeight();
        configure();
        offset = Math.min(offset, limit());
        int start = first(Math.max(0, offset - overscan));
        int end = Math.min(Math.ceilDiv(values.size(), columns), (int) Math.ceil((offset + viewport + overscan) / pitch));
        int across = width == 0 || viewport == 0 ? 0 : Math.min(columns, (int) Math.ceil(width / stride));
        var next = new LinkedHashMap<Object, Slot<T>>();
        runtime().withVirtualization(this, scope -> {
            int left = budget;
            for (int row = start; row < end; row++) {
                for (int col = 0; col < across; col++) {
                    int i = row * columns + col;
                    if (i >= keys.size()) break;
                    Object key = keys.get(i);
                    @Nullable Slot<T> slot = slots.get(key);
                    if (slot == null) {
                        if (left == 0) {
                            cx.requestNextLayout();
                            continue;
                        }
                        left--;
                        var binding = bindRow(values.get(i), i);
                        slot = new Slot<>(binding, build(binding.value(), binding.index()));
                    }
                    next.put(key, slot);
                }
            }
            var children = next.values().stream().map(Slot::widget).toArray(Widget[]::new);
            if (!children().equals(Arrays.asList(children))) scope.slots(children);
        });
        slots = next;
        var focusedSlot = focusKey.value() == null ? null : slots.get(focusKey.value());
        if (focusedSlot != null) focusKey.realized(runtime(), focusedSlot.widget());
        var tight = BoxConstraints.tightFor(cellWidth(), height);
        for (var slot : slots.values()) {
            int i = slot.binding().index().peek();
            cx.layout(slot.widget(), tight);
            cx.place(slot.widget(), (float) ((i % columns) * stride), (float) ((i / columns) * pitch - offset));
        }
        verticalPosition.notifyMetricsChanged();
        return LayoutMetrics.of(width, viewport);
    }

    /// Current index or -1 before navigation.
    final int active() {
        @Nullable Object id = selection.activeKey();
        return id == null ? -1 : positions.getOrDefault(id, -1);
    }

    /// Arrow-key destination in row-major order.
    int destination(PhysicalKey key, int index) {
        int page = Math.max(1, (int) (viewport / pitch));
        return switch (key) {
            case HOME -> 0;
            case END -> keys.size() - 1;
            case LEFT -> index - 1;
            case RIGHT -> index + 1;
            case UP -> index - columns;
            case DOWN -> index + columns;
            case PAGE_UP -> index - page * columns;
            case PAGE_DOWN -> index + page * columns;
            default -> Integer.MIN_VALUE;
        };
    }

    /// Moves the active key and keeps the entire row visible when possible.
    private void key(RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (event.action() == KeyAction.UP || keys.isEmpty() || isDisabled()) return;
        int current = active();
        int index = Math.max(0, current);
        if (event.physicalKey() == PhysicalKey.SPACE) {
            selection.toggle(keys.get(index));
        } else {
            int next = current < 0 && (event.physicalKey() == PhysicalKey.DOWN
                    || (this instanceof VirtualGrid<?> && event.physicalKey() == PhysicalKey.RIGHT))
                    ? 0 : destination(event.physicalKey(), index);
            if (next == Integer.MIN_VALUE) return;
            next = Math.clamp(next, 0, keys.size() - 1);
            if ((event.modifiersMask() & KeyEvent.SHIFT) != 0) {
                if (selection.anchorKey() == null) selection.activate(keys.get(index));
                selection.selectRange(keys, keys.get(next));
            } else if (selection.mode() == SelectionMode.SINGLE) selection.selectSingle(keys.get(next));
            else selection.activate(keys.get(next));
            double top = (next / columns) * pitch;
            if (top < offset) scrollTo(top);
            else if (top + height > offset + viewport) scrollTo(top + height - viewport);
        }
        markDirty(DirtyDomain.PAINT);
        cx.preventDefault();
    }

    /// Saves pre-press selection for a possible drag.
    void beforePress(PointerEvent event) {}

    /// Routes samples in viewport coordinates including ancestor scrolling.
    private void pointer(RoutedEventContext<PointerEvent> cx) {
        if (isDisabled() || cx.isDefaultPrevented()) return;
        var event = cx.event();
        if (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP) {
            if (event.button() > 1) return;
        }
        if (event.action() == PointerAction.SCROLL) {
            double next = Math.clamp(offset + event.scrollDeltaY(), 0d, limit());
            if (next == offset) return;
            scrollTo(next);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if (event.action() == PointerAction.CANCEL) {
            sample(event, 0, 0);
            return;
        }
        var frame = Objects.requireNonNull(runtime().lastHitTestSnapshot());
        var bounds = Objects.requireNonNull(frame.entry(this, null)).worldBounds();
        float x = event.x() - bounds.x(), y = event.y() - bounds.y();
        if (event.action() == PointerAction.DOWN) {
            runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
            beforePress(event);
            int row = (int) Math.floor((offset + y) / pitch);
            int col = (int) Math.floor(x / stride);
            int i = row * columns + col;
            if (col >= 0 && col < columns && row >= 0 && i >= 0 && i < keys.size() && x - col * stride < cellWidth()
                    && offset + y - row * pitch < height) {
                Object id = keys.get(i);
                if ((event.modifiersMask() & KeyEvent.SHIFT) != 0) selection.selectRange(keys, id);
                else if (additive(event)) selection.toggle(id);
                else selection.selectSingle(id);
                pressed(i, x);
            } else if (!additive(event)) selection.clear();
        }
        sample(event, x, y);
    }

    /// Tests the platform primary modifier.
    final boolean additive(PointerEvent event) {
        return (event.modifiersMask() & environment().get(PlatformEtiquette.KEY).primaryModifierMask()) != 0;
    }

    /// Handles disclosure clicks.
    void pressed(int index, float x) {}

    /// Tracks any pointer gesture.
    void sample(PointerEvent event, float x, float y) {}

    /// Draws selected slots, keyboard focus outline, and scrollbar without obscuring cell content.
    @Override
    public void paintOverlay(Canvas canvas, Rect localBounds) {
        var theme = Theme.from(environment());
        var palette = theme.palette();
        boolean tree = this instanceof VirtualTree<?>;
        var selected = selection.selectedKeys().peek();
        @Nullable Object activeKey = selection.activeKey();
        float alpha = switch (theme.appearance()) {
            case LIGHT -> 0.24f;
            case DARK -> 0.32f;
            case HIGH_CONTRAST -> 0.40f;
        };
        var accent = palette.accent();
        var tint = Brush.solid(org.glavo.oruto.base.color.Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), alpha));
        for (var entry : slots.entrySet()) {
            var slot = entry.getValue();
            int i = slot.binding().index().peek();
            float x = (float) ((i % columns) * stride), y = (float) ((i / columns) * pitch - offset);
            if (!tree && selected.contains(entry.getKey())) {
                canvas.fillRect(new Rect(x, y, cellWidth(), height), tint);
            }
            if (entry.getKey().equals(activeKey)) {
                canvas.strokeRoundedRect(RoundedRect.of(x + 0.5f, y + 0.5f,
                        Math.max(0, cellWidth() - 1), Math.max(0, height - 1), 0), 1, Brush.solid(accent));
            }
        }
        int rows = Math.ceilDiv(values.size(), columns);
        double total = Math.max(0, (rows - 1) * pitch + height);
        if (total > viewport && viewport > 0 && width > 6) {
            double maxOffset = total - viewport;
            float thumbH = Math.max(20f, (float) (viewport * viewport / total));
            float thumbY = (float) ((offset / maxOffset) * Math.max(0, viewport - thumbH));
            canvas.fillRoundedRect(RoundedRect.of(width - 5, thumbY, 4, thumbH, 2),
                    Brush.solid(palette.borderStrong()));
        }
    }

    /// Business identity of the focused slot.
    private final FocusKey focusKey = new FocusKey(this, child -> {
        for (var entry : slots.entrySet()) {
            if (entry.getValue().widget() == child) return entry.getKey();
        }
        return null;
    });

    /// Preserves the column when stepping across row boundaries.
    @Override public boolean moveVirtualFocus(FocusDirection direction, FocusOrigin origin) {
        int current = focusKey.value() == null ? active() : keys.indexOf(focusKey.value());
        int next = current < 0 ? 0 : destination(PhysicalKey.valueOf(direction.name()), current);
        if (next < 0 || next >= keys.size()) return false;
        Object id = keys.get(next);
        if (focusKey.value() == null) {
            if (selection.mode() == SelectionMode.SINGLE) selection.selectSingle(id);
            else selection.activate(id);
        } else if (!focusKey.move(id, realizedItem(next), origin)) return false;
        double top = (next / columns) * pitch;
        if (top < offset) scrollTo(top);
        else if (top + height > offset + viewport) scrollTo(top + height - viewport);
        return true;
    }
}
