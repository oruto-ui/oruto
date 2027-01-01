package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Keyed reorderable list supporting pointer drag-handle or whole-row dragging, live midpoint
/// sibling displacement via {@link StyleKey#TRANSLATE_Y}/{@link StyleKey#TRANSLATE_X},
/// bounded viewport-edge auto-scrolling, {@code Escape} cancellation, {@code Alt+Arrow} keyboard
/// reordering with focus preservation, and accessible custom semantic actions.
///
/// @param <T> item value type
@NotNullByDefault
public final class ReorderableListWidget<T> extends ContainerWidget {
    /// Semantic custom action ID moving an item earlier in the list.
    public static final String ACTION_MOVE_UP = "reorder.moveUp";
    /// Semantic custom action ID moving an item later in the list.
    public static final String ACTION_MOVE_DOWN = "reorder.moveDown";
    /// Maximum edge auto-scroll velocity in logical pixels per second.
    private static final double MAX_AUTO_SCROLL_SPEED = 420d;
    /// Elevated drop shadow applied while an item is actively dragged.
    private static final Shadow DRAG_SHADOW = Shadow.outer(0f, 6f, 16f, Color.argb8(0x38000000));
    /// Transparent shadow cleared when dragging ends.
    private static final Shadow NO_SHADOW = Shadow.outer(0f, 0f, 0f, Color.TRANSPARENT);

    /// Optional reactive list source.
    private final @Nullable ReadableSignal<@Unmodifiable List<T>> itemsSignal;
    /// Latest item snapshot rendered into {@link #slots}.
    private @Unmodifiable List<T> items;
    /// Stable identity extractor per item.
    private final Function<T, Object> keyOf;
    /// Per-item content builder.
    private final BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder;
    /// Callback fired when a drag or keyboard reorder commits a new position.
    private BiConsumer<Integer, Integer> onReorder;
    /// Vertical or horizontal list orientation.
    private ScrollAxis axis = ScrollAxis.VERTICAL;
    /// Spacing between consecutive rows in logical pixels.
    private float gap = 4f;
    /// Whether dragging anywhere on a row initiates reordering.
    private boolean dragAnywhere;
    /// Edge hot-zone extent triggering auto-scrolling inside an enclosing {@link ScrollableViewport}.
    private float autoScrollEdgeExtent = 48f;
    /// Ordered keyed row slots backing layout and semantics.
    private final List<RowSlot<T>> slots = new ArrayList<>();
    /// Lookup from stable item key to existing row slot to preserve mount and focus across reorders.
    private final Map<Object, RowSlot<T>> slotsByKey = new HashMap<>();
    /// Reactive version counter bumped whenever drag state or offset changes.
    private final IntSignal dragVersion = Signal.ofInt(0);
    /// Active drag item index, or {@code -1} when idle.
    private int dragFromIndex = -1;
    /// Live target drop slot index during drag, or {@code -1} when idle.
    private int targetIndex = -1;
    /// Active pointer ID capturing move/up samples, or {@code -1} when idle.
    private int dragPointerId = -1;
    /// Active drag trigger widget holding pointer capture.
    private @Nullable Widget captureOwner;
    /// Initial pointer coordinate along the main axis at drag start.
    private float dragStartPointerMain;
    /// Last pointer coordinate along the main axis during drag.
    private float lastPointerMain;
    /// Initial enclosing viewport scroll offset at drag start.
    private double dragStartScrollMain;
    /// Current pointer translation along the main axis including scroll delta.
    private float dragDeltaMain;
    /// Current edge auto-scroll speed (signed dp/s), zero when outside hot zones.
    private double autoScrollVelocity;
    /// Pending key to refocus after a keyboard reorder updates items.
    private @Nullable Object pendingFocusKey;
    /// Lazily attached frame ticker active strictly during edge auto-scrolling.
    private final AutoScrollTicker autoScrollTicker = new AutoScrollTicker();
    /// Whether the list has been mounted into a runtime.
    private boolean syncedAfterMount;

    /// Constructs a reorderable list widget.
    private ReorderableListWidget(@Nullable ReadableSignal<@Unmodifiable List<T>> itemsSignal,
                                  @Unmodifiable List<T> initialItems,
                                  Function<T, Object> keyOf,
                                  BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                                  BiConsumer<Integer, Integer> onReorder) {
        this.itemsSignal = itemsSignal;
        this.items = initialItems;
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.itemBuilder = Objects.requireNonNull(itemBuilder, "itemBuilder");
        this.onReorder = Objects.requireNonNull(onReorder, "onReorder");
        semanticRole(SemanticRole.LIST);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.CAPTURING, this::handleKey);
        rebuildSlots(initialItems);
    }

    /// Creates a reorderable list from a static item snapshot.
    public static <T> ReorderableListWidget<T> of(List<T> items,
                                                  Function<T, Object> keyOf,
                                                  BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                                                  BiConsumer<Integer, Integer> onReorder) {
        return new ReorderableListWidget<>(null, List.copyOf(Objects.requireNonNull(items, "items")),
                keyOf, itemBuilder, onReorder);
    }

    /// Creates a reorderable list observing a reactive list signal.
    public static <T> ReorderableListWidget<T> of(ReadableSignal<@Unmodifiable List<T>> items,
                                                  Function<T, Object> keyOf,
                                                  BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                                                  BiConsumer<Integer, Integer> onReorder) {
        Objects.requireNonNull(items, "items");
        return new ReorderableListWidget<>(items, List.copyOf(items.peek()), keyOf, itemBuilder, onReorder);
    }

    /// Updates the displayed items (for static uncontrolled lists) while preserving keyed rows.
    public ReorderableListWidget<T> items(List<T> next) {
        checkMutation();
        var copy = List.copyOf(Objects.requireNonNull(next, "next"));
        if (dragFromIndex >= 0) cancelDrag();
        items = copy;
        rebuildSlots(copy);
        restorePendingFocus();
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets vertical or horizontal layout orientation.
    public ReorderableListWidget<T> axis(ScrollAxis value) {
        checkMutation();
        if (axis != Objects.requireNonNull(value, "value")) {
            if (dragFromIndex >= 0) cancelDrag();
            axis = value;
            rebuildSlots(items);
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets spacing between consecutive items in logical pixels.
    public ReorderableListWidget<T> gap(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0: " + value);
        }
        gap = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls whether dragging anywhere on a row initiates reordering.
    public ReorderableListWidget<T> dragAnywhere(boolean value) {
        checkMutation();
        if (dragAnywhere != value) {
            dragAnywhere = value;
            rebuildSlots(items);
        }
        return this;
    }

    /// Sets the edge auto-scroll hot zone extent inside an enclosing {@link ScrollableViewport}.
    public ReorderableListWidget<T> autoScrollEdgeExtent(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("autoScrollEdgeExtent must be finite and >= 0: " + value);
        }
        autoScrollEdgeExtent = value;
        return this;
    }

    /// Replaces the reorder commit callback.
    public ReorderableListWidget<T> onReorder(BiConsumer<Integer, Integer> listener) {
        checkMutation();
        onReorder = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Returns the active layout orientation.
    public ScrollAxis axis() {
        return axis;
    }

    /// Returns the active drop target index during a drag, or {@code -1} when idle.
    public int activeTargetIndex() {
        return targetIndex;
    }

    /// Returns whether an item drag is currently active.
    public boolean isDragging() {
        return dragFromIndex >= 0;
    }

    /// Registers the auto-scroll ticker and observes reactive item list updates cleanly after commit.
    @Override
    protected void onMount() {
        super.onMount();
        runtime().addTicker(mountScope(), autoScrollTicker);
        if (itemsSignal != null) {
            mountScope().effect(() -> {
                var next = itemsSignal.get();
                if (!syncedAfterMount) {
                    syncedAfterMount = true;
                    if (next.equals(items)) return;
                }
                var copy = List.copyOf(next);
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    if (dragFromIndex >= 0) cancelDrag();
                    items = copy;
                    rebuildSlots(copy);
                    restorePendingFocus();
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.SEMANTICS);
                });
            });
        }
    }

    /// Clears active drag state and auto-scroll motion on unmount.
    @Override
    protected void onUnmount() {
        autoScrollVelocity = 0d;
        clearDragState();
        syncedAfterMount = false;
    }

    /// Rebuilds or updates keyed row slots while preserving existing row instances when possible.
    private void rebuildSlots(@Unmodifiable List<T> nextItems) {
        var nextSlots = new ArrayList<RowSlot<T>>(nextItems.size());
        var nextMap = new HashMap<Object, RowSlot<T>>(nextItems.size());
        for (int i = 0; i < nextItems.size(); i++) {
            T value = nextItems.get(i);
            Object key = Objects.requireNonNull(keyOf.apply(value), "keyOf returned null");
            @Nullable RowSlot<T> existing = slotsByKey.get(key);
            RowSlot<T> slot;
            if (existing != null && existing.itemValue.equals(value)) {
                slot = existing;
                slot.index = i;
                slot.updateBoundaryActions(nextItems.size());
            } else {
                var dragging = existing != null ? existing.dragging : Signal.ofBoolean(false);
                slot = createRowSlot(key, value, i, nextItems.size(), dragging);
            }
            nextSlots.add(slot);
            nextMap.put(key, slot);
        }
        slots.clear();
        slots.addAll(nextSlots);
        slotsByKey.clear();
        slotsByKey.putAll(nextMap);
        applyChildOrder();
    }

    /// Builds a keyed row wrapper wired with drag trigger, spring translation, and semantic reorder actions.
    private RowSlot<T> createRowSlot(Object key, T value, int index, int count, BooleanSignal dragging) {
        var slot = new RowSlot<>(this, key, value, index, dragging);
        WidgetDirective trigger = widget -> widget.onPointer(EventPhase.AT_TARGET, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && dragFromIndex < 0) {
                beginDrag(slot, widget, e);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.action() == PointerAction.MOVE && e.pointerId() == dragPointerId) {
                updateDrag(e);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.action() == PointerAction.UP && e.pointerId() == dragPointerId) {
                finishDrag();
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.action() == PointerAction.CANCEL && e.pointerId() == dragPointerId) {
                if (isMounted() && runtime().currentPhase() == CommitPhase.STRUCTURAL_RECONCILIATION) {
                    clearDragState();
                } else {
                    cancelDrag();
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        var scope = new ReorderableItemScope(
                index,
                dragging,
                () -> () -> {
                    var grip = new GripHandle(dragging);
                    trigger.attach(grip);
                    return grip;
                },
                trigger);
        Widget content = itemBuilder.apply(value, scope).materialize();
        slot.children(content);
        if (dragAnywhere) {
            trigger.attach(slot);
        }
        slot.updateBoundaryActions(count);
        return slot;
    }

    /// Applies child list order, keeping the dragged row painted last (on top of siblings).
    private void applyChildOrder() {
        var ordered = new Widget[slots.size()];
        int write = 0;
        @Nullable RowSlot<T> dragged = dragFromIndex >= 0 && dragFromIndex < slots.size()
                ? slots.get(dragFromIndex) : null;
        for (var slot : slots) {
            if (slot != dragged) ordered[write++] = slot;
        }
        if (dragged != null) ordered[write] = dragged;
        children(ordered);
    }

    /// Starts dragging {@code slot} from the supplied trigger widget.
    private void beginDrag(RowSlot<T> slot, Widget triggerWidget, PointerEvent e) {
        dragFromIndex = slot.index;
        targetIndex = slot.index;
        dragPointerId = e.pointerId();
        captureOwner = triggerWidget;
        boolean vertical = axis == ScrollAxis.VERTICAL;
        dragStartPointerMain = vertical ? e.y() : e.x();
        lastPointerMain = dragStartPointerMain;
        dragStartScrollMain = currentViewportScroll(vertical);
        dragDeltaMain = 0f;
        autoScrollVelocity = 0d;
        slot.dragging.set(true);
        focusManager().requestFocus(new FocusTarget(slot), FocusOrigin.POINTER);
        runtime().inputDispatcher().setPointerCapture(
                dragPointerId, triggerWidget, null, PointerCaptureMode.EXCLUSIVE);
        applyChildOrder();
        dragVersion.inc();
        markDirty(DirtyDomain.PAINT);
    }

    /// Tracks pointer motion, recomputes target midpoint index, and updates auto-scroll velocity.
    private void updateDrag(PointerEvent e) {
        boolean vertical = axis == ScrollAxis.VERTICAL;
        lastPointerMain = vertical ? e.y() : e.x();
        recomputeDragPosition();
        updateAutoScrollVelocity(e);
    }

    /// Recomputes dragged displacement and sibling midpoint target index from latest pointer/scroll state.
    private void recomputeDragPosition() {
        if (dragFromIndex < 0 || dragFromIndex >= slots.size()) return;
        boolean vertical = axis == ScrollAxis.VERTICAL;
        double scrollDelta = currentViewportScroll(vertical) - dragStartScrollMain;
        dragDeltaMain = (float) ((lastPointerMain - dragStartPointerMain) + scrollDelta);

        var dragged = slots.get(dragFromIndex);
        float draggedCenter = dragged.originMain + dragged.extentMain * 0.5f + dragDeltaMain;
        int nextTarget = 0;
        for (int i = 0; i < slots.size(); i++) {
            if (i == dragFromIndex) continue;
            var sibling = slots.get(i);
            float mid = sibling.originMain + sibling.extentMain * 0.5f;
            if (draggedCenter > mid) {
                nextTarget = i < dragFromIndex ? i + 1 : i;
            }
        }
        nextTarget = Math.clamp(nextTarget, 0, slots.size() - 1);
        targetIndex = nextTarget;
        dragVersion.inc();
        markDirty(DirtyDomain.PAINT);
    }

    /// Evaluates edge hot zones inside the nearest enclosing {@link ScrollableViewport}.
    private void updateAutoScrollVelocity(PointerEvent e) {
        autoScrollVelocity = 0d;
        if (autoScrollEdgeExtent <= 0f) return;
        @Nullable Widget vpNode = findScrollableAncestor();
        if (vpNode == null) return;
        var hits = runtime().lastHitTestSnapshot();
        @Nullable var vpEntry = hits == null ? null : hits.entry(vpNode, null);
        if (vpEntry == null) return;
        Rect vpBounds = vpEntry.worldBounds();
        boolean vertical = axis == ScrollAxis.VERTICAL;
        float pos = vertical ? e.y() : e.x();
        float start = vertical ? vpBounds.y() : vpBounds.x();
        float end = vertical ? vpBounds.maxY() : vpBounds.maxX();
        float zone = Math.min(autoScrollEdgeExtent, (end - start) * 0.4f);
        if (zone <= 0f) return;
        if (pos < start + zone) {
            float factor = Math.clamp((start + zone - pos) / zone, 0f, 1f);
            autoScrollVelocity = -MAX_AUTO_SCROLL_SPEED * factor;
        } else if (pos > end - zone) {
            float factor = Math.clamp((pos - (end - zone)) / zone, 0f, 1f);
            autoScrollVelocity = MAX_AUTO_SCROLL_SPEED * factor;
        }
        if (autoScrollVelocity != 0d) {
            runtime().notifyTickerActive();
        }
    }

    /// Commits a drag reorder when the target index differs from the origin index.
    private void finishDrag() {
        int from = dragFromIndex;
        int to = targetIndex;
        releaseCapture();
        clearDragState();
        applyChildOrder();
        dragVersion.inc();
        markDirty(DirtyDomain.PAINT);
        if (from >= 0 && to >= 0 && from != to && from < items.size() && to < items.size()) {
            onReorder.accept(from, to);
        }
    }

    /// Cancels an active drag cleanly without firing {@link #onReorder}.
    private void cancelDrag() {
        if (dragFromIndex < 0) return;
        releaseCapture();
        clearDragState();
        applyChildOrder();
        dragVersion.inc();
        markDirty(DirtyDomain.PAINT);
    }

    /// Releases exclusive pointer capture when active.
    private void releaseCapture() {
        if (dragPointerId >= 0) {
            int pid = dragPointerId;
            dragPointerId = -1;
            captureOwner = null;
            if (isMounted()) {
                runtime().inputDispatcher().releasePointerCapture(pid);
            }
        }
    }

    /// Resets transient drag fields and stops auto-scrolling immediately.
    private void clearDragState() {
        if (dragFromIndex >= 0 && dragFromIndex < slots.size()) {
            slots.get(dragFromIndex).dragging.set(false);
        }
        dragFromIndex = -1;
        targetIndex = -1;
        dragDeltaMain = 0f;
        autoScrollVelocity = 0d;
        dragPointerId = -1;
        captureOwner = null;
    }

    /// Computes visual displacement offset for a row slot during active drag.
    private float displacementFor(int index) {
        if (dragFromIndex < 0 || index < 0 || index >= slots.size()) return 0f;
        if (index == dragFromIndex) return dragDeltaMain;
        float stride = slots.get(dragFromIndex).extentMain + gap;
        if (dragFromIndex < targetIndex && index > dragFromIndex && index <= targetIndex) {
            return -stride;
        }
        if (dragFromIndex > targetIndex && index >= targetIndex && index < dragFromIndex) {
            return stride;
        }
        return 0f;
    }

    /// Handles {@code Escape} drag cancellation and {@code Alt+Arrow} keyboard reordering.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (e.action() != KeyAction.DOWN) return;
        if (e.physicalKey() == PhysicalKey.ESCAPE && dragFromIndex >= 0) {
            cancelDrag();
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        if ((e.modifiersMask() & KeyEvent.ALT) == 0 || SkinDrawing.isEffectivelyDisabled(this)) return;
        boolean vertical = axis == ScrollAxis.VERTICAL;
        int delta = switch (e.physicalKey()) {
            case UP -> vertical ? -1 : 0;
            case DOWN -> vertical ? 1 : 0;
            case LEFT -> !vertical ? -1 : 0;
            case RIGHT -> !vertical ? 1 : 0;
            default -> 0;
        };
        if (delta == 0) return;
        @Nullable RowSlot<T> focusedSlot = findFocusedSlot();
        if (focusedSlot == null) return;
        int target = focusedSlot.index + delta;
        if (target < 0 || target >= slots.size()) return;
        pendingFocusKey = focusedSlot.key;
        onReorder.accept(focusedSlot.index, target);
        restorePendingFocus();
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Requests a keyboard reorder from semantic custom actions.
    private void requestMove(RowSlot<T> slot, int delta) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        int target = slot.index + delta;
        if (target < 0 || target >= slots.size()) return;
        pendingFocusKey = slot.key;
        onReorder.accept(slot.index, target);
        restorePendingFocus();
    }

    /// Restores keyboard focus onto the moved keyed row after a reorder rebuild.
    private void restorePendingFocus() {
        @Nullable Object key = pendingFocusKey;
        if (key == null || !isMounted()) return;
        @Nullable RowSlot<T> slot = slotsByKey.get(key);
        if (slot != null) {
            pendingFocusKey = null;
            focusManager().requestFocus(new FocusTarget(slot), FocusOrigin.KEYBOARD);
        }
    }

    /// Finds the row slot currently owning or enclosing keyboard focus.
    private @Nullable RowSlot<T> findFocusedSlot() {
        @Nullable var focused = focusManager().currentFocus();
        if (focused == null) return null;
        for (@Nullable Widget w = focused.widget(); w != null && w != this; w = w.parent()) {
            if (w instanceof RowSlot<?> slot && slot.owner == this) {
                @SuppressWarnings("unchecked")
                var typed = (RowSlot<T>) slot;
                return typed;
            }
        }
        return null;
    }

    /// Locates the nearest enclosing {@link ScrollableViewport} ancestor widget.
    private @Nullable Widget findScrollableAncestor() {
        for (@Nullable Widget node = parent(); node != null; node = node.parent()) {
            if (node instanceof ScrollableViewport) return node;
        }
        return null;
    }

    /// Reads the current scroll offset from the nearest enclosing {@link ScrollableViewport}.
    private double currentViewportScroll(boolean vertical) {
        @Nullable Widget vpNode = findScrollableAncestor();
        if (vpNode instanceof ScrollableViewport vp) {
            @Nullable ScrollPosition pos = vertical ? vp.verticalScrollPosition() : vp.horizontalScrollPosition();
            return pos == null ? 0d : pos.offset();
        }
        return 0d;
    }

    /// Lays out all keyed rows linearly along {@link #axis} with {@link #gap} spacing.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean vertical = axis == ScrollAxis.VERTICAL;
        float cursor = 0f;
        float maxCross = 0f;
        for (int i = 0; i < slots.size(); i++) {
            var slot = slots.get(i);
            var childLimits = vertical
                    ? new BoxConstraints(limits.minWidth(), limits.maxWidth(), 0f, Float.POSITIVE_INFINITY)
                    : new BoxConstraints(0f, Float.POSITIVE_INFINITY, limits.minHeight(), limits.maxHeight());
            var m = cx.layout(slot, childLimits, false);
            float main = vertical ? m.height() : m.width();
            float cross = vertical ? m.width() : m.height();
            slot.originMain = cursor;
            slot.extentMain = main;
            cx.place(slot, vertical ? 0f : cursor, vertical ? cursor : 0f);
            cursor += main + (i < slots.size() - 1 ? gap : 0f);
            if (cross > maxCross) maxCross = cross;
        }
        var size = limits.constrain(vertical ? new Size(maxCross, cursor) : new Size(cursor, maxCross));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Zero-idle-cost edge auto-scroll ticker active only when dragging inside viewport edge hot zones.
    @NotNullByDefault
    private final class AutoScrollTicker implements FrameTicker {
        /// Previous tick timestamp in nanoseconds.
        private long lastNanos = Long.MIN_VALUE;

        @Override
        public boolean isActive() {
            return dragFromIndex >= 0 && autoScrollVelocity != 0d && isMounted();
        }

        @Override
        public void tick(long now) {
            if (!isActive()) {
                lastNanos = Long.MIN_VALUE;
                return;
            }
            double dt = lastNanos == Long.MIN_VALUE ? (1d / 60d)
                    : Math.min(0.05d, Math.max(0L, now - lastNanos) * 1e-9d);
            lastNanos = now;
            double velocity = autoScrollVelocity;
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive() || !isActive()) return;
                @Nullable Widget vpNode = findScrollableAncestor();
                if (vpNode instanceof ScrollableViewport vp) {
                    double delta = velocity * dt;
                    boolean moved = axis == ScrollAxis.VERTICAL
                            ? vp.scrollByClamped(0d, delta)
                            : vp.scrollByClamped(delta, 0d);
                    if (moved) {
                        recomputeDragPosition();
                    } else {
                        autoScrollVelocity = 0d;
                    }
                } else {
                    autoScrollVelocity = 0d;
                }
            });
        }
    }

    /// Keyed row container carrying drag spring translations, shadow elevation, and semantic actions.
    @NotNullByDefault
    private static final class RowSlot<T> extends ContainerWidget {
        /// Owning reorderable list.
        private final ReorderableListWidget<T> owner;
        /// Stable item key.
        private final Object key;
        /// Backing item value snapshot.
        private final T itemValue;
        /// Current logical index inside the list (updated in place when keyed items reorder).
        private int index;
        /// Reactive drag-state indicator exposed through {@link ReorderableItemScope#isDragging()}.
        private final BooleanSignal dragging;
        /// Smooth displacement driver for non-dragged siblings.
        private final SpringDriver displacement = new SpringDriver(DirtyDomain.PAINT);
        /// Cached layout origin along the main axis.
        private float originMain;
        /// Cached layout extent along the main axis.
        private float extentMain;

        /// Creates one keyed row slot.
        RowSlot(ReorderableListWidget<T> owner, Object key, T itemValue, int index, BooleanSignal dragging) {
            this.owner = owner;
            this.key = key;
            this.itemValue = itemValue;
            this.index = index;
            this.dragging = dragging;
            focusable(true);
            semanticRole(SemanticRole.LIST_ITEM);
            style(s -> {
                s.bind(StyleKey.TRANSLATE_Y, () -> {
                    owner.dragVersion.get();
                    if (owner.axis != ScrollAxis.VERTICAL) return 0f;
                    float target = owner.displacementFor(this.index);
                    return this.index == owner.dragFromIndex
                            ? target
                            : displacement.bind(this, target, SpringSpec.SNAPPY);
                });
                s.bind(StyleKey.TRANSLATE_X, () -> {
                    owner.dragVersion.get();
                    if (owner.axis != ScrollAxis.HORIZONTAL) return 0f;
                    float target = owner.displacementFor(this.index);
                    return this.index == owner.dragFromIndex
                            ? target
                            : displacement.bind(this, target, SpringSpec.SNAPPY);
                });
                s.bind(StyleKey.SHADOW, () -> dragging.get() ? DRAG_SHADOW : NO_SHADOW);
            });
        }

        /// Registers valid move-up/move-down semantic actions and omits invalid boundary actions.
        void updateBoundaryActions(int count) {
            boolean vertical = owner.axis == ScrollAxis.VERTICAL;
            if (index > 0) {
                customSemanticAction(ACTION_MOVE_UP, vertical ? "Move up" : "Move left",
                        () -> !SkinDrawing.isEffectivelyDisabled(owner), () -> owner.requestMove(this, -1));
            } else {
                removeCustomSemanticAction(ACTION_MOVE_UP);
            }
            if (index < count - 1) {
                customSemanticAction(ACTION_MOVE_DOWN, vertical ? "Move down" : "Move right",
                        () -> !SkinDrawing.isEffectivelyDisabled(owner), () -> owner.requestMove(this, 1));
            } else {
                removeCustomSemanticAction(ACTION_MOVE_DOWN);
            }
        }
    }

    /// Default 6-dot tactile grip handle widget painted with theme secondary ink.
    @NotNullByDefault
    private static final class GripHandle extends ContainerWidget implements OverlayPainter {
        /// Reactive drag state controlling grab vs grabbing cursor feedback.
        private final BooleanSignal dragging;

        /// Creates a 24x24 grip handle box.
        GripHandle(BooleanSignal dragging) {
            this.dragging = dragging;
            hitTestPolicy(HitTestPolicy.OPAQUE);
            style(s -> s.bind(StyleKey.CURSOR, () -> dragging.get() ? CursorShape.GRABBING : CursorShape.GRAB));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(24f, 24f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.isEmpty()) return;
            var p = Theme.from(environment()).palette();
            var brush = Brush.solid(dragging.get() ? p.accent() : p.textSecondary());
            float cx = area.centerX();
            float cy = area.centerY();
            for (int row = -1; row <= 1; row++) {
                float y = cy + row * 4.5f;
                canvas.fillCircle(cx - 2.5f, y, 1.3f, brush);
                canvas.fillCircle(cx + 2.5f, y, 1.3f, brush);
            }
        }
    }
}
