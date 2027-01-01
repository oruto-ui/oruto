package org.glavo.oruto.widgets.collection;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.input.PhysicalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reusable preorder tree projection implementing {@link ListDeltaSource}.
///
/// Supports iterative deep traversal (zero recursion risk), sibling-level sorting that preserves
/// hierarchy, ancestor-preserving filtering, and targeted incremental {@link ListChange.Inserted} /
/// {@link ListChange.Removed} deltas on single-node expand/collapse.
@NotNullByDefault
public final class TreeProjection<T> implements ListDeltaSource<TreeRow<T>> {
    /// Underlying hierarchical data provider.
    private final TreeDataSource<T> model;
    /// Expanded business keys (including keys under currently collapsed ancestors).
    private final Signal<Set<Object>> expanded = Signal.of(Set.of());
    /// Optional sibling-level comparator preserving parent-child hierarchy.
    private final Signal<@Nullable Comparator<T>> siblingComparator = Signal.of(null);
    /// Optional node filter (retains ancestors of any matching descendant).
    private final Signal<@Nullable Predicate<T>> filter = Signal.of(null);
    /// Current revisioned preorder delta stream.
    private final Signal<ListDelta<TreeRow<T>>> delta;
    /// Compatibility snapshot signal derived from {@link #delta}.
    private final ReadableSignal<@Unmodifiable List<TreeRow<T>>> items;
    /// Mutable materialized preorder matching the latest emitted delta.
    private final ArrayList<TreeRow<T>> rows = new ArrayList<>();
    /// Monotonic revision counter.
    private long revision;
    /// Last applied comparator/filter references so external signal updates trigger reset cleanly.
    private @Nullable Comparator<T> lastComparator;
    private @Nullable Predicate<T> lastFilter;
    private @Nullable Set<Object> lastExpanded;
    /// Cached immutable preorder snapshot (may be ahead of {@link #delta} when read inside a commit).
    private @Unmodifiable List<TreeRow<T>> cachedSnapshot = List.of();
    /// True when {@link #cachedSnapshot} was refreshed during a read without mutating {@link #delta}.
    private boolean deltaStale;

    /// Creates a collapsed projection over {@code model}.
    public TreeProjection(TreeDataSource<T> model) {
        this.model = Objects.requireNonNull(model, "model");
        this.lastExpanded = Set.of();
        rebuildList(Set.of(), null, null);
        this.cachedSnapshot = List.copyOf(rows);
        this.delta = Signal.of(ListDelta.reset(0, 0, this.cachedSnapshot));
        this.items = this.delta.map(ListDelta::snapshot);
    }

    /// Underlying tree data source.
    public TreeDataSource<T> model() { return model; }

    /// Expanded business keys signal.
    public Signal<Set<Object>> expandedKeys() { return expanded; }

    /// Optional sibling-level comparator signal.
    public Signal<@Nullable Comparator<T>> siblingComparator() { return siblingComparator; }

    /// Optional ancestor-preserving filter predicate signal.
    public Signal<@Nullable Predicate<T>> filter() { return filter; }

    /// Sets the sibling comparator and emits a reset projection delta.
    public void setSiblingComparator(@Nullable Comparator<T> comparator) {
        if (Objects.equals(siblingComparator.peek(), comparator)) return;
        siblingComparator.set(comparator);
        emitReset();
    }

    /// Sets the filter predicate and emits a reset projection delta.
    public void setFilter(@Nullable Predicate<T> predicate) {
        if (Objects.equals(filter.peek(), predicate)) return;
        filter.set(predicate);
        emitReset();
    }

    /// Replaces expanded keys in bulk and emits a reset delta.
    public void setExpandedKeys(Set<Object> nextKeys) {
        Set<Object> frozen = Set.copyOf(Objects.requireNonNull(nextKeys, "nextKeys"));
        if (frozen.equals(expanded.peek())) return;
        expanded.set(frozen);
        emitReset();
    }

    /// Applies a disclosure change and drops selections hidden by a collapse.
    void setExpanded(Object key, boolean open, SelectionModel<Object> selection) {
        setExpanded(key, open);
        if (!open) {
            var visible = new HashSet<Object>();
            for (var row : snapshot()) visible.add(row.key());
            selection.retainExisting(visible);
        }
    }

    /// Returns the parent or first child index, the current index for a disclosure change,
    /// or -1 if the horizontal key has no tree action.
    int navigate(PhysicalKey key, int index, @Unmodifiable List<TreeRow<T>> visible,
                 SelectionModel<Object> selection) {
        var row = visible.get(index);
        if (key == PhysicalKey.RIGHT) {
            if (row.expandable() && !row.expanded()) {
                setExpanded(row.key(), true, selection);
                return index;
            }
            if (row.expanded() && index + 1 < visible.size()
                    && visible.get(index + 1).depth() > row.depth()) return index + 1;
        } else if (key == PhysicalKey.LEFT) {
            if (row.expanded()) {
                setExpanded(row.key(), false, selection);
                return index;
            }
            if (row.parentKey() != null) {
                for (int i = index - 1; i >= 0; i--) {
                    if (row.parentKey().equals(visible.get(i).key())) return i;
                }
            }
        }
        return -1;
    }

    /// Expands or collapses a single key, emitting an incremental {@link ListChange.Inserted} or
    /// {@link ListChange.Removed} delta when the node is currently visible.
    public boolean setExpanded(Object key, boolean open) {
        Objects.requireNonNull(key, "key");
        syncIfExternalSignalChanged();
        var current = expanded.peek();
        if (current.contains(key) == open) return false;
        var next = new HashSet<>(current);
        if (open) next.add(key);
        else next.remove(key);
        Set<Object> frozen = Set.copyOf(next);
        expanded.set(frozen);
        lastExpanded = frozen;

        int parentIndex = indexOfKey(key);
        if (parentIndex < 0) {
            return false; // Collapsed ancestor: state recorded without disturbing visible rows.
        }
        var parentRow = rows.get(parentIndex);
        if (!parentRow.expandable()) {
            return false;
        }
        var updatedParent = new TreeRow<>(parentRow.item(), parentRow.key(), parentRow.depth(),
                true, open, parentRow.parentKey());
        if (open) {
            var revealed = flattenSubtree(parentRow.item(), parentRow.key(), parentRow.depth() + 1,
                    frozen, siblingComparator.peek(), filter.peek());
            rows.set(parentIndex, updatedParent);
            long fromRev = revision;
            long toRev = ++revision;
            var outChanges = new ArrayList<ListChange<TreeRow<T>>>(2);
            outChanges.add(new ListChange.Replaced<>(parentIndex, List.of(updatedParent)));
            if (!revealed.isEmpty()) {
                rows.addAll(parentIndex + 1, revealed);
                outChanges.add(new ListChange.Inserted<>(parentIndex + 1, revealed));
            }
            cachedSnapshot = List.copyOf(rows);
            deltaStale = false;
            delta.set(new ListDelta<>(fromRev, toRev, outChanges, cachedSnapshot));
            return true;
        } else {
            int removeStart = parentIndex + 1;
            int removeEnd = removeStart;
            while (removeEnd < rows.size() && rows.get(removeEnd).depth() > parentRow.depth()) {
                removeEnd++;
            }
            int removeCount = removeEnd - removeStart;
            rows.set(parentIndex, updatedParent);
            long fromRev = revision;
            long toRev = ++revision;
            var outChanges = new ArrayList<ListChange<TreeRow<T>>>(2);
            outChanges.add(new ListChange.Replaced<>(parentIndex, List.of(updatedParent)));
            if (removeCount > 0) {
                rows.subList(removeStart, removeEnd).clear();
                outChanges.add(new ListChange.Removed<>(removeStart, removeCount));
            }
            cachedSnapshot = List.copyOf(rows);
            deltaStale = false;
            delta.set(new ListDelta<>(fromRev, toRev, outChanges, cachedSnapshot));
            return true;
        }
    }

    /// Recomputes and emits a full reset delta from current model, expanded keys, comparator, and filter.
    public void emitReset() {
        var open = expanded.peek();
        var cmp = siblingComparator.peek();
        var pred = filter.peek();
        rebuildList(open, cmp, pred);
        cachedSnapshot = List.copyOf(rows);
        deltaStale = false;
        long fromRev = revision;
        long toRev = ++revision;
        delta.set(ListDelta.reset(fromRev, toRev, cachedSnapshot));
    }

    /// Checks whether callers mutated {@link #expandedKeys()}, {@link #siblingComparator()}, or
    /// {@link #filter()} directly via their {@link Signal} handles.
    private void syncIfExternalSignalChanged() {
        var open = expanded.peek();
        var cmp = siblingComparator.peek();
        var pred = filter.peek();
        if (deltaStale
                || !Objects.equals(open, lastExpanded)
                || !Objects.equals(cmp, lastComparator)
                || !Objects.equals(pred, lastFilter)) {
            emitReset();
        }
    }

    @Override
    public ReadableSignal<ListDelta<TreeRow<T>>> deltaSignal() {
        return delta;
    }

    @Override
    public ReadableSignal<@Unmodifiable List<TreeRow<T>>> itemsSignal() {
        return items;
    }

    @Override
    public long revision() {
        return revision;
    }

    @Override
    public @Unmodifiable List<TreeRow<T>> snapshot() {
        var open = expanded.peek();
        var cmp = siblingComparator.peek();
        var pred = filter.peek();
        if (!Objects.equals(open, lastExpanded)
                || !Objects.equals(cmp, lastComparator)
                || !Objects.equals(pred, lastFilter)) {
            // Avoid mutating reactive signals here: snapshot() may be called from watchLayout()
            // during STRUCTURAL_RECONCILIATION.
            rebuildList(open, cmp, pred);
            cachedSnapshot = List.copyOf(rows);
            deltaStale = true;
        }
        return cachedSnapshot;
    }

    /// Returns the current visible row index for {@code key}, or {@code -1} if hidden.
    public int indexOfKey(Object key) {
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(rows.get(i).key(), key)) return i;
        }
        return -1;
    }

    /// Orders a sibling slice when a comparator is installed.
    private List<T> ordered(List<T> raw, @Nullable Comparator<T> cmp) {
        if (cmp == null || raw.size() <= 1) return raw;
        var sorted = new ArrayList<>(raw);
        sorted.sort(cmp);
        return sorted;
    }

    /// Tests whether {@code node} or any descendant matches {@code pred}.
    private boolean matchesSubtree(T node, Predicate<T> pred, Set<Object> visited) {
        Object id = model.keyOf(node);
        if (!visited.add(id)) return false;
        if (pred.test(node)) return true;
        if (!model.hasChildren(node)) return false;
        for (T child : model.childrenOf(node)) {
            if (matchesSubtree(child, pred, visited)) return true;
        }
        return false;
    }

    /// Filters a sibling list retaining nodes whose subtrees match {@code pred}.
    private List<T> filterSiblings(List<T> raw, @Nullable Predicate<T> pred) {
        if (pred == null) return raw;
        var kept = new ArrayList<T>(raw.size());
        for (T item : raw) {
            if (matchesSubtree(item, pred, new HashSet<>())) kept.add(item);
        }
        return kept;
    }

    /// Rebuilds the full flattened preorder list iteratively (safe for arbitrary depth).
    private void rebuildList(Set<Object> open, @Nullable Comparator<T> cmp, @Nullable Predicate<T> pred) {
        lastExpanded = open;
        lastComparator = cmp;
        lastFilter = pred;
        rows.clear();
        var seen = new HashSet<Object>();
        var stack = new ArrayDeque<Iterator<T>>();
        var parents = new ArrayDeque<Object>();
        stack.push(ordered(filterSiblings(model.roots(), pred), cmp).iterator());
        while (!stack.isEmpty()) {
            var cursor = stack.peek();
            if (!cursor.hasNext()) {
                stack.pop();
                if (!parents.isEmpty()) parents.pop();
                continue;
            }
            T item = cursor.next();
            Object id = model.keyOf(item);
            if (!seen.add(id)) throw new IllegalArgumentException("Duplicate tree key or cycle: " + id);
            boolean branch = model.hasChildren(item);
            boolean show = branch && (open.contains(id) || pred != null);
            rows.add(new TreeRow<>(item, id, parents.size(), branch, show, parents.peek()));
            if (show) {
                parents.push(id);
                stack.push(ordered(filterSiblings(model.childrenOf(item), pred), cmp).iterator());
            }
        }
    }

    /// Iteratively flattens strictly the descendants revealed when expanding {@code parent}.
    private List<TreeRow<T>> flattenSubtree(
            T parent,
            Object parentKey,
            int startDepth,
            Set<Object> open,
            @Nullable Comparator<T> cmp,
            @Nullable Predicate<T> pred
    ) {
        var result = new ArrayList<TreeRow<T>>();
        var seen = new HashSet<Object>();
        seen.add(parentKey);
        var stack = new ArrayDeque<Iterator<T>>();
        var parents = new ArrayDeque<Object>();
        parents.push(parentKey);
        stack.push(ordered(filterSiblings(model.childrenOf(parent), pred), cmp).iterator());
        while (!stack.isEmpty()) {
            var cursor = stack.peek();
            if (!cursor.hasNext()) {
                stack.pop();
                if (!parents.isEmpty()) parents.pop();
                continue;
            }
            T item = cursor.next();
            Object id = model.keyOf(item);
            if (!seen.add(id)) throw new IllegalArgumentException("Duplicate tree key or cycle: " + id);
            int depth = startDepth + parents.size() - 1;
            boolean branch = model.hasChildren(item);
            boolean show = branch && (open.contains(id) || pred != null);
            result.add(new TreeRow<>(item, id, depth, branch, show, parents.peek()));
            if (show) {
                parents.push(id);
                stack.push(ordered(filterSiblings(model.childrenOf(item), pred), cmp).iterator());
            }
        }
        return result;
    }
}
