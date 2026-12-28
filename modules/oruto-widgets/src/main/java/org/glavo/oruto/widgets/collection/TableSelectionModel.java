package org.glavo.oruto.widgets.collection;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusKey;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.widgets.theme.PlatformEtiquette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Manages row data reconciliation, visual order locks, selection modifiers,
/// keyboard row traversal, virtual focus, and touch-body tap tracking for {@link VirtualTable}.
@NotNullByDefault
final class TableSelectionModel<T> {
    /// Immutable row snapshot source.
    private final ReadableSignal<List<T>> items;
    /// Unique stable row identity extractor.
    private final Function<? super T, ?> key;
    /// Active row selection model.
    private final SelectionModel<Object> selection;
    /// Explicit release invalidates the structural selector.
    private final IntSignal refresh = Signal.ofInt(0);
    /// Pressed pointers holding a visual order lock.
    private final Set<Integer> presses = new HashSet<>();

    /// Last reconciled items snapshot reference.
    private @Nullable List<T> lastItems;
    /// Last reconciled sort specification list.
    private @Unmodifiable List<SortSpec> lastSorts = List.of();
    /// Last reconciled refresh counter value.
    private int lastRefresh = -1;
    /// Retained business keys in visual order.
    private @Unmodifiable List<Object> order = List.of();
    /// Latest values by stable identity.
    private Map<Object, T> data = new HashMap<>();
    /// Current visual row index by stable business key, matching {@link #order}.
    private Map<Object, Integer> rowPositions = Map.of();
    /// Outstanding explicit order locks.
    private int locks;
    /// Sorting or membership changes deferred until the last lock and press release.
    private boolean pending;

    /// Touch candidate retaining a visual order lock until release or cancellation.
    private int touchBodyPointer = -1;
    /// Business identity of the touched row.
    private @Nullable Object touchBodyRowKey;
    /// Original column index of the touched candidate.
    private int touchBodyCol = -1;
    /// Press sample used when a touch release confirms a tap.
    private @Nullable PointerEvent touchBodyDown;

    /// Creates a row-selection and reconciliation model for {@link VirtualTable}.
    TableSelectionModel(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                        SelectionModel<Object> selection) {
        this.items = items;
        this.key = key;
        this.selection = selection;
    }

    /// Returns the items signal.
    ReadableSignal<List<T>> items() { return items; }
    /// Returns the refresh invalidation signal.
    IntSignal refresh() { return refresh; }
    /// Returns the caller-owned selection model.
    SelectionModel<Object> selection() { return selection; }
    /// Returns the committed visual key order.
    @Unmodifiable List<Object> order() { return order; }
    /// Returns the latest value map indexed by row key.
    Map<Object, T> data() { return data; }
    /// Returns the visual row index map indexed by row key.
    Map<Object, Integer> rowPositions() { return rowPositions; }
    /// Returns the latest row value for {@code id}.
    T value(Object id) { return data.get(id); }
    /// Returns the visual row index for {@code id}, or {@code -1} if absent.
    int rowIndex(Object id) { return rowPositions.getOrDefault(id, -1); }
    /// Returns whether newer data requires moving rows on release.
    boolean hasPendingReorder() { return pending; }
    /// Increments the explicit lock count.
    void incrementLocks() { locks++; }
    /// Decrements the explicit lock count and triggers deferred reconciliation when unblocked.
    void decrementLocks(Widget table) {
        locks--;
        release(table);
    }
    /// Adds a pressed pointer holding a visual lock.
    void addPress(int pointerId) { presses.add(pointerId); }
    /// Returns whether {@code pointerId} holds an active body press.
    boolean containsPress(int pointerId) { return presses.contains(pointerId); }
    /// Ends a body press and triggers deferred reconciliation when unblocked.
    void releaseBody(int pointerId, Widget table) {
        if (pointerId == touchBodyPointer) clearTouchBody();
        if (presses.remove(pointerId)) release(table);
    }
    /// Returns the active touch candidate pointer ID, or {@code -1}.
    int touchBodyPointer() { return touchBodyPointer; }
    /// Returns the active touch candidate row key.
    @Nullable Object touchBodyRowKey() { return touchBodyRowKey; }
    /// Returns the active touch candidate column index.
    int touchBodyCol() { return touchBodyCol; }
    /// Returns the initial touch press event.
    @Nullable PointerEvent touchBodyDown() { return touchBodyDown; }
    /// Starts tracking a touch tap candidate on a body cell.
    void beginTouchBody(int pointerId, Object rowKey, int colIdx, PointerEvent down) {
        touchBodyPointer = pointerId;
        touchBodyRowKey = rowKey;
        touchBodyCol = colIdx;
        touchBodyDown = down;
    }
    /// Clears any pending touch tap candidate.
    void clearTouchBody() {
        touchBodyPointer = -1;
        touchBodyRowKey = null;
        touchBodyDown = null;
        touchBodyCol = -1;
    }

    /// Reconciles items and sort order, deferring visual moves while locks or presses remain held.
    boolean reconcile(Widget table, TableColumnLayout<T> layout, @Unmodifiable List<SortSpec> activeSorts) {
        var currentItems = items.peek();
        int currentRefresh = refresh.peek();
        if (currentItems == lastItems && activeSorts.equals(lastSorts) && currentRefresh == lastRefresh) {
            return false;
        }
        var snapshot = new ArrayList<>(currentItems);
        if (!activeSorts.isEmpty()) {
            @Nullable Comparator<T> combined = null;
            for (var spec : activeSorts) {
                var base = Objects.requireNonNull(layout.column(layout.index(spec.columnId())).comparator());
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
                table.runtime().scheduleAfterCommit(() -> {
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
        return true;
    }

    /// Coalesces all deferred sorts into one selector invalidation.
    void release(Widget table) {
        if (!pending || locks != 0 || !presses.isEmpty() || !table.isMounted()) return;
        var phase = table.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            refresh.inc();
        } else table.runtime().scheduleAfterCommit(refresh::inc);
    }

    /// Applies desktop selection modifiers for {@code id}.
    void choose(Widget table, Object id, int modifiers) {
        if ((modifiers & KeyEvent.SHIFT) != 0) selection.selectRange(order, id);
        else if ((modifiers & table.environment().get(PlatformEtiquette.KEY).primaryModifierMask()) != 0) {
            selection.toggle(id);
        } else selection.selectSingle(id);
    }

    /// Moves selection in response to navigation keys and scrolls the target row into view.
    boolean handleNavigationKey(Widget table, KeyEvent e, float body, float height, Consumer<Integer> scrollRow) {
        if (order.isEmpty()) return false;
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
        if (next < 0) return false;
        choose(table, order.get(next), e.modifiersMask());
        scrollRow.accept(next);
        return true;
    }

    /// Continues vertical virtual focus traversal in visual row order.
    boolean moveVirtualFocus(Widget table, FocusKey focusKey, Map<Object, ? extends Widget> rows,
                             FocusDirection direction, FocusOrigin origin, Consumer<Integer> scrollRow) {
        if (direction == FocusDirection.LEFT || direction == FocusDirection.RIGHT) return false;
        var currentKey = focusKey.value() == null ? selection.activeKey() : focusKey.value();
        int current = currentKey == null ? -1 : rowPositions.getOrDefault(currentKey, -1);
        int next = current + (direction == FocusDirection.DOWN ? 1 : -1);
        if (next < 0 || next >= order.size()) return false;
        var id = order.get(next);
        if (focusKey.value() == null) choose(table, id, 0);
        else if (!focusKey.move(id, rows.get(id), origin)) return false;
        scrollRow.accept(next);
        return true;
    }

    /// Clears transient press and cache state on unmount.
    void onUnmount() {
        clearTouchBody();
        presses.clear();
        lastItems = null;
        lastRefresh = -1;
    }
}
