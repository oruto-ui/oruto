package org.glavo.oruto.canvas;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Retained free-coordinate 2D scene backed by a dynamic R-Tree {@link SpatialIndex}.
@NotNullByDefault
public final class CanvasScene {
    /// Draw and hit sorting comparator: ascending z-order, then insertion order.
    static final Comparator<CanvasItem> PAINT_ORDER = Comparator
            .comparingInt(CanvasItem::zOrder)
            .thenComparingLong(item -> item.insertionOrder);

    /// All registered items keyed by unique business ID.
    private final Map<String, CanvasItem> items = new LinkedHashMap<>();
    /// Spatial index covering world-space items.
    private final SpatialIndex<CanvasItem> spatialIndex = new SpatialIndex<>();
    /// Separate list of constant-pixel (`ignoreTransform`) items indexed by viewport-padded queries.
    private final List<CanvasItem> screenSpaceItems = new ArrayList<>();
    /// Reactive selection set storing stable item IDs.
    private final Signal<@Unmodifiable Set<String>> selectedIds = Signal.of(Set.of());
    /// Registered view invalidation listeners (one per observing CanvasView / CanvasMinimap).
    private final List<Runnable> viewportListeners = new ArrayList<>();
    /// Monotonic insertion sequence.
    private long nextOrder;
    /// Active batch nesting depth.
    private int batchDepth;
    /// Deferred dirty flag flushed when outermost batch closes.
    private boolean dirtyWhileBatched;

    /// Creates an empty 2D canvas scene.
    public CanvasScene() {}

    /// Adds {@code item} to this scene and indexes its bounds.
    public void addItem(CanvasItem item) {
        Objects.requireNonNull(item, "item");
        if (items.containsKey(item.id())) {
            throw new IllegalArgumentException("Duplicate CanvasItem id: " + item.id());
        }
        item.owner = this;
        item.insertionOrder = nextOrder++;
        items.put(item.id(), item);
        if (item.ignoreTransform()) {
            screenSpaceItems.add(item);
            item.indexedBounds = item.worldBounds();
        } else {
            var wb = item.worldBounds();
            item.indexedBounds = wb;
            spatialIndex.insert(item, wb);
        }
        invalidateViews();
    }

    /// Removes the item matching {@code id}, returning {@code true} if present.
    public boolean removeItem(String id) {
        var removed = items.remove(id);
        if (removed == null) return false;
        removed.owner = null;
        if (removed.ignoreTransform()) {
            screenSpaceItems.remove(removed);
        } else {
            spatialIndex.remove(removed, removed.indexedBounds);
        }
        var currentSel = selectedIds.peek();
        if (currentSel.contains(id)) {
            var next = new LinkedHashSet<>(currentSel);
            next.remove(id);
            selectedIds.set(Set.copyOf(next));
        }
        invalidateViews();
        return true;
    }

    /// Removes all items and clears selection.
    public void clear() {
        for (var item : items.values()) item.owner = null;
        items.clear();
        screenSpaceItems.clear();
        spatialIndex.clear();
        selectedIds.set(Set.of());
        invalidateViews();
    }

    /// Returns the item matching {@code id}, or {@code null}.
    public @Nullable CanvasItem item(String id) {
        return items.get(id);
    }

    /// Returns total item count across world-space and screen-space items.
    public int itemCount() {
        return items.size();
    }

    /// Returns cached world-space union bounds in O(1).
    public Rect totalBounds() {
        return spatialIndex.totalBounds();
    }

    /// Begins a coalesced batch suppressing intermediate viewport invalidations.
    public void beginBatch() {
        batchDepth++;
    }

    /// Ends a coalesced batch, flushing a single invalidation if anything changed.
    public void endBatch() {
        if (batchDepth <= 0) throw new IllegalStateException("Unmatched endBatch()");
        batchDepth--;
        if (batchDepth == 0 && dirtyWhileBatched) {
            dirtyWhileBatched = false;
            notifyListeners();
        }
    }

    /// Updates spatial indexing after an item's bounds or position changes.
    void onItemBoundsChanged(CanvasItem item, Rect oldIndexed) {
        var next = item.worldBounds();
        item.indexedBounds = next;
        if (!item.ignoreTransform()) {
            spatialIndex.update(item, oldIndexed, next);
        }
        invalidateViews();
    }

    /// Fills {@code out} with visible world-space and zoom-padded screen-space items intersecting {@code visibleRect}.
    public void queryVisible(Rect visibleRect, float zoom, List<CanvasItem> out) {
        out.clear();
        spatialIndex.queryRect(visibleRect, out);
        if (!screenSpaceItems.isEmpty()) {
            float invZoom = 1f / Math.max(CanvasCamera.MIN_ZOOM, zoom);
            for (int i = 0; i < screenSpaceItems.size(); i++) {
                var item = screenSpaceItems.get(i);
                var pos = item.position();
                var lb = item.localBounds();
                var padded = new Rect(
                        pos.x() + lb.x() * invZoom,
                        pos.y() + lb.y() * invZoom,
                        lb.width() * invZoom,
                        lb.height() * invZoom);
                if (padded.x() <= visibleRect.maxX() && padded.maxX() >= visibleRect.x()
                        && padded.y() <= visibleRect.maxY() && padded.maxY() >= visibleRect.y()) {
                    out.add(item);
                }
            }
        }
    }

    /// Returns the top-most visible item hit at {@code scenePoint}, respecting {@code ignoreTransform} zoom invariance.
    public @Nullable CanvasItem hitTest(Point scenePoint, float zoom, float scaleFactor) {
        float lod = zoom * scaleFactor;
        var candidates = new ArrayList<CanvasItem>(16);
        var query = new Rect(scenePoint.x() - 1f, scenePoint.y() - 1f, 2f, 2f);
        queryVisible(query, zoom, candidates);
        if (candidates.isEmpty()) return null;
        candidates.sort(PAINT_ORDER);
        for (int i = candidates.size() - 1; i >= 0; i--) {
            var item = candidates.get(i);
            if (!item.isVisible()) continue;
            float lx;
            float ly;
            if (item.ignoreTransform()) {
                lx = (scenePoint.x() - item.position().x()) * zoom;
                ly = (scenePoint.y() - item.position().y()) * zoom;
            } else {
                lx = (scenePoint.x() - item.position().x()) / item.scaleX();
                ly = (scenePoint.y() - item.position().y()) / item.scaleY();
            }
            if (item.hitTest(new Point(lx, ly), lod)) {
                return item;
            }
        }
        return null;
    }

    /// Reactive set of selected business item IDs.
    public ReadableSignal<@Unmodifiable Set<String>> selectedIdsSignal() {
        return selectedIds;
    }

    /// Selects a single item ID, replacing previous selection.
    public void select(String id) {
        if (!items.containsKey(id)) return;
        selectedIds.set(Set.of(id));
        invalidateViews();
    }

    /// Toggles selection membership for {@code id}.
    public void toggleSelection(String id) {
        if (!items.containsKey(id)) return;
        var next = new LinkedHashSet<>(selectedIds.peek());
        if (!next.remove(id)) next.add(id);
        selectedIds.set(Set.copyOf(next));
        invalidateViews();
    }

    /// Replaces selection with all valid selectable IDs in {@code ids}.
    public void selectAll(Collection<String> ids) {
        var next = new LinkedHashSet<String>();
        for (String id : ids) {
            var item = items.get(id);
            if (item != null && item.isSelectable()) next.add(id);
        }
        selectedIds.set(Set.copyOf(next));
        invalidateViews();
    }

    /// Clears all selected item IDs.
    public void clearSelection() {
        if (selectedIds.peek().isEmpty()) return;
        selectedIds.set(Set.of());
        invalidateViews();
    }

    /// Registers a viewport listener invoked whenever items or selection change.
    public void addViewportListener(Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        if (!viewportListeners.contains(listener)) viewportListeners.add(listener);
    }

    /// Removes a previously registered viewport listener.
    public void removeViewportListener(Runnable listener) {
        viewportListeners.remove(listener);
    }

    /// Marks observing views dirty or defers until the active batch completes.
    void invalidateViews() {
        if (batchDepth > 0) {
            dirtyWhileBatched = true;
            return;
        }
        notifyListeners();
    }

    /// Invokes all registered viewport listeners.
    private void notifyListeners() {
        for (int i = 0; i < viewportListeners.size(); i++) {
            viewportListeners.get(i).run();
        }
    }
}
