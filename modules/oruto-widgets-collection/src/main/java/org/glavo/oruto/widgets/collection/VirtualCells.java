package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.core.animation.TransactionPolicy;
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
import org.glavo.oruto.theme.*;
import java.util.*;
import java.time.Duration;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollDriver;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;

/// Common fixed-pitch virtualizer. Slot identities and bindings survive reordering.
@NotNullByDefault
abstract class VirtualCells<T, V extends VirtualCells<T, V>> extends ContainerWidget implements ScrollableViewport, OverlayPainter, VirtualFocusHost {
    /// Concrete viewport returned by fluent configuration methods.
    abstract V self();

    /// Shared vertical gesture and motion state.
    private final ScrollDriver driver;
    /// Contact awaiting a tap, or -1 when idle.
    private int touchPointer = -1;
    /// Initial contact in viewport coordinates.
    private float touchX, touchY;
    /// Selection modifiers at press time.
    private int touchModifiers;

    /// Logical travel is already reflected in slot placement.
    @Override public final double scrollTranslationY() { return driver.overscrollY(); }

    /// Aligns resting offsets to row origins, including inter-row gaps.
    public final ScrollSnapPolicy rowSnapPolicy() { return ScrollSnapPolicy.interval(pitch); }

    /// Settles at the nearest configured row or custom stop.
    public final void snapToNearest() {
        checkMutation();
        driver.snapToNearest();
    }

    /// Animates a bounded seek in document coordinates.
    public final void animateTo(double y, Duration duration) {
        checkMutation();
        driver.animateTo(ScrollAxis.VERTICAL, y, duration);
    }

    /// Whether a competing viewport interaction owns this pointer.
    boolean isDragSuppressed(int pointerId) { return false; }

    /// This viewport scrolls vertically only.
    @Override public @Nullable ScrollPosition horizontalScrollPosition() { return null; }

    /// Logical vertical travel.
    private final AxisScrollPosition verticalPosition = new AxisScrollPosition(
            ScrollAxis.VERTICAL, () -> this.offset, () -> 0, this::limit,
            () -> this.viewport, this::contentExtent, this::scrollTo);

    /// Input, boundary and chaining policy for this viewport.
    public final ScrollBehavior behavior() { return driver.behavior(); }

    /// Replaces the input and physics policy.
    public final V behavior(ScrollBehavior value) {
        checkMutation();
        driver.behavior(value);
        return self();
    }

    /// Current boundary and coasting response.
    public final ScrollPhysics physics() { return behavior().physics(); }

    /// Changes boundary response independently of snapping.
    public final V physics(ScrollPhysics value) { return behavior(behavior().withPhysics(value)); }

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
    public final V scrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
        return self();
    }

    /// Whether unused travel may reach enclosing viewports.
    @Override public final boolean scrollChaining() { return behavior().scrollChaining(); }

    /// Sets whether unused travel may reach enclosing viewports.
    public final V scrollChaining(boolean value) {
        return behavior(behavior().withScrollChaining(value));
    }

    /// Whether touch drags may scroll.
    public final boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Sets whether touch drags may scroll.
    public final V touchDragEnabled(boolean value) {
        return behavior(behavior().withTouchDragEnabled(value));
    }

    /// Whether mouse and pen drags may scroll.
    public final boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Sets whether mouse and pen drags may scroll.
    public final V pointerDragEnabled(boolean value) {
        return behavior(behavior().withPointerDragEnabled(value));
    }

    /// Optional vertical stop policy.
    private @Nullable ScrollSnapPolicy snapPolicy;

    /// Explicit vertical stops, or null for continuous travel.
    public final @Nullable ScrollSnapPolicy snapPolicy() { return snapPolicy; }

    /// Sets or clears vertical stops.
    public final V snapPolicy(@Nullable ScrollSnapPolicy value) {
        checkMutation();
        snapPolicy = value;
        return self();
    }

    /// Signed vertical stretch beyond the logical boundary.
    public final double overscrollY() { return driver.overscrollY(); }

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
    /// Mutable backing list of keys in document order supporting incremental splice.
    private final ArrayList<Object> keyList = new ArrayList<>();
    /// Read-only view of keys in document order.
    @UnmodifiableView List<Object> keys = Collections.unmodifiableList(keyList);
    /// Positions in the full projection.
    private final Map<Object, Integer> positions = new HashMap<>();
    /// Last applied revision from {@link #deltaSource()}, or -1 before the first sync.
    private long lastAppliedRevision = -1L;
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
        transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
        this.height = height;
        this.overscan = overscan;
        this.budget = budget;
        this.selection = Objects.requireNonNull(selection);
        pitch = (double) height + rowGap;
        focusable(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);
        driver = new ScrollDriver(this, DirtyDomain.LAYOUT, () -> 0, this::isDragSuppressed,
                () -> ScrollSnapPolicy.NONE, () -> snapPolicy == null ? ScrollSnapPolicy.NONE : snapPolicy,
                this::scrollOne, (x, y) -> setOffset(y));
        verticalPosition.bindDriver(driver::overscrollY, this::animateTo);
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
        driver.cancelMotion();
        setOffset(y);
        verticalPosition.notifyMetricsChanged();
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Moves realized cells and keeps document-space gestures aligned.
    private void setOffset(double y) {
        offset = Math.clamp(y, 0, viewport == 0 ? Double.MAX_VALUE : limit());
        scrolled();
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
    public final ContainerWidget children(WidgetSource... sources) {
        throw new UnsupportedOperationException("Use the data source");
    }

    /// Optional incremental delta source backing this viewport.
    @Nullable ListDeltaSource<T> deltaSource() { return null; }

    /// Registers layout dependencies for the backing projection during {@link #onMount()}.
    void watchSource() {
        @Nullable var ds = deltaSource();
        if (ds != null) watchLayout(() -> ds.deltaSignal().get());
        else watchLayout(this::source);
    }

    /// Tracks projection and selection throughout this mount.
    @Override
    protected final void onMount() {
        verticalPosition.mount(runtime(), v -> offset = Math.max(0, v));
        watchSource();
        watchPaint(() -> {
            selection.selectedKeys().get();
            Theme.from(environment());
        });
    }

    /// Refreshes retained bindings before measurement, preferring incremental deltas when available.
    @Override
    protected final void onReconcile() {
        @Nullable var ds = deltaSource();
        @Unmodifiable List<T> next;
        if (ds != null) {
            var delta = ds.deltaSignal().peek();
            var live = source();
            if (live != delta.snapshot()) {
                // External mutation bypassed the delta stream (e.g. direct expandedKeys().set(...)).
                lastAppliedRevision = -1L;
                next = live;
                if (next != values) updateProjection(next);
            } else if (delta.toRevision() == lastAppliedRevision && lastAppliedRevision >= 0) {
                next = values;
            } else if (lastAppliedRevision >= 0 && delta.fromRevision() == lastAppliedRevision
                    && !delta.isReset() && tryApplyDelta(delta)) {
                lastAppliedRevision = delta.toRevision();
                next = values;
            } else {
                lastAppliedRevision = delta.toRevision();
                next = delta.snapshot();
                if (next != values) updateProjection(next);
            }
        } else {
            next = source();
            if (next != values) updateProjection(next);
        }
        if (selection.hasMissingKeys(positions.keySet())) {
            // An earlier post-commit action may already have replaced the source.
            @Unmodifiable List<T> expected = next;
            runtime().scheduleAfterCommit(() -> {
                if (values == expected && source() == expected) selection.retainExisting(positions.keySet());
            });
        }
    }

    /// Applies non-reset incremental changes to {@link #keyList}, {@link #positions}, and affected slots.
    private boolean tryApplyDelta(ListDelta<T> delta) {
        int simSize = keyList.size();
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    if (ins.index() > simSize) return false;
                    simSize += ins.items().size();
                }
                case ListChange.Removed<T> rem -> {
                    if (rem.index() + rem.count() > simSize) return false;
                    simSize -= rem.count();
                }
                case ListChange.Moved<T> mov -> {
                    if (mov.fromIndex() + mov.count() > simSize || mov.toIndex() + mov.count() > simSize) return false;
                }
                case ListChange.Replaced<T> rep -> {
                    if (rep.index() + rep.items().size() > simSize) return false;
                }
                case ListChange.Updated<T> upd -> {
                    if (upd.index() + upd.count() > simSize) return false;
                }
                default -> {
                    return false;
                }
            }
        }
        if (simSize != delta.snapshot().size()) return false;
        // Validate inserts do not collide with existing keys and replacements keep business keys stable.
        var insertedKeys = new HashSet<Object>();
        for (var change : delta.changes()) {
            if (change instanceof ListChange.Inserted<T> ins) {
                for (T item : ins.items()) {
                    Object id = Objects.requireNonNull(keyOf(item));
                    if (positions.containsKey(id) || !insertedKeys.add(id)) return false;
                }
            } else if (change instanceof ListChange.Replaced<T> rep) {
                for (int i = 0; i < rep.items().size(); i++) {
                    if (rep.index() + i >= keyList.size()) return false;
                    Object id = Objects.requireNonNull(keyOf(rep.items().get(i)));
                    if (!id.equals(keyList.get(rep.index() + i))) return false;
                }
            }
        }
        int earliestShift = Integer.MAX_VALUE;
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    var added = new ArrayList<Object>(ins.items().size());
                    for (T item : ins.items()) added.add(Objects.requireNonNull(keyOf(item)));
                    keyList.addAll(ins.index(), added);
                    earliestShift = Math.min(earliestShift, ins.index());
                }
                case ListChange.Removed<T> rem -> {
                    for (int i = 0; i < rem.count(); i++) {
                        positions.remove(keyList.get(rem.index() + i));
                    }
                    keyList.subList(rem.index(), rem.index() + rem.count()).clear();
                    earliestShift = Math.min(earliestShift, rem.index());
                }
                case ListChange.Moved<T> mov -> {
                    var moved = new ArrayList<Object>(keyList.subList(mov.fromIndex(), mov.fromIndex() + mov.count()));
                    keyList.subList(mov.fromIndex(), mov.fromIndex() + mov.count()).clear();
                    keyList.addAll(mov.toIndex(), moved);
                    earliestShift = Math.min(earliestShift, Math.min(mov.fromIndex(), mov.toIndex()));
                }
                case ListChange.Replaced<T> _, ListChange.Updated<T> _ -> {}
                default -> {
                    return false;
                }
            }
        }
        for (int i = earliestShift; i < keyList.size(); i++) {
            positions.put(keyList.get(i), i);
        }
        int shiftFrom = earliestShift;
        values = delta.snapshot();
        Signal.batch(() -> {
            for (var entry : slots.entrySet()) {
                @Nullable Integer idx = positions.get(entry.getKey());
                if (idx == null) continue;
                var slot = entry.getValue();
                if (idx >= shiftFrom || slot.binding().index().peek() != idx || slot.binding().value().peek() != values.get(idx)) {
                    updateRow(slot.binding(), values.get(idx), idx);
                }
            }
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Replaced<T> rep) {
                    for (int i = 0; i < rep.items().size(); i++) {
                        int idx = rep.index() + i;
                        @Nullable Slot<T> slot = slots.get(keyList.get(idx));
                        if (slot != null) updateRow(slot.binding(), values.get(idx), idx);
                    }
                } else if (change instanceof ListChange.Updated<T> upd) {
                    for (int i = 0; i < upd.count(); i++) {
                        int idx = upd.index() + i;
                        @Nullable Slot<T> slot = slots.get(keyList.get(idx));
                        if (slot != null) updateRow(slot.binding(), values.get(idx), idx);
                    }
                }
            }
        });
        return true;
    }

    /// Reindexes the new snapshot and updates retained cells without changing selection.
    private void updateProjection(@Unmodifiable List<T> next) {
        keyList.clear();
        positions.clear();
        for (T item : next) {
            var id = Objects.requireNonNull(keyOf(item));
            if (positions.put(id, keyList.size()) != null) throw new IllegalArgumentException("Duplicate key");
            keyList.add(id);
        }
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
        driver.onUnmount();
        touchPointer = -1;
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
                        var widget = build(binding.value(), binding.index());
                        slot = new Slot<>(binding, binding.realize(widget));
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
                    || (this instanceof VirtualGridWidget<?> && event.physicalKey() == PhysicalKey.RIGHT))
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
        var event = cx.event();
        int id = event.pointerId();
        if (event.action() == PointerAction.CANCEL) {
            if (id == touchPointer) touchPointer = -1;
            sample(event, 0, 0);
            return;
        }
        if (event.action() == PointerAction.SCROLL || isDisabled() || cx.isDefaultPrevented()) return;
        if ((event.action() == PointerAction.DOWN || event.action() == PointerAction.UP) && event.button() > 1) return;
        float x = cx.localX(), y = cx.localY();
        if (event.kind() == PointerKind.TOUCH) {
            if (event.action() == PointerAction.DOWN && touchPointer < 0) {
                // A nested collection may already own the press or an exclusive header drag.
                if (runtime().inputDispatcher().capturedTarget(id) != null) return;
                touchPointer = id;
                touchX = x;
                touchY = y;
                touchModifiers = event.modifiersMask();
                runtime().inputDispatcher().setPointerCapture(id, this, null, PointerCaptureMode.INTERRUPTIBLE);
            } else if (id == touchPointer && event.action() == PointerAction.UP) {
                touchPointer = -1;
                var input = runtime().inputDispatcher();
                @Nullable var captured = input.capturedTarget(id);
                if (captured != null && captured.widget() == this) input.releasePointerCapture(id);
                if (Math.hypot(x - touchX, y - touchY) <= 8) {
                    runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
                    selectAt(touchX, touchY, touchModifiers);
                }
            }
            return;
        }
        if (event.action() == PointerAction.DOWN) {
            runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
            beforePress(event);
            selectAt(x, y, event.modifiersMask());
        }
        sample(event, x, y);
    }

    /// Applies a desktop press or a completed touch tap to the exact hit cell.
    private void selectAt(float x, float y, int modifiers) {
        int row = (int) Math.floor((offset + y) / pitch);
        int col = (int) Math.floor(x / stride);
        int i = row * columns + col;
        boolean additive = (modifiers & environment().get(PlatformEtiquette.KEY).primaryModifierMask()) != 0;
        if (col >= 0 && col < columns && row >= 0 && i >= 0 && i < keys.size() && x - col * stride < cellWidth()
                && offset + y - row * pitch < height) {
            Object id = keys.get(i);
            if ((modifiers & KeyEvent.SHIFT) != 0) selection.selectRange(keys, id);
            else if (additive) selection.toggle(id);
            else selection.selectSingle(id);
            pressed(i, x);
        } else if (!additive) selection.clear();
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
        boolean tree = this instanceof VirtualTreeWidget<?>;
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
            float x = (float) ((i % columns) * stride), y = (float) ((i / columns) * pitch - offset - driver.overscrollY());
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
