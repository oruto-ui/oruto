package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Stable business keys with independent navigation and range endpoints.
@NotNullByDefault
@SuppressWarnings("exports")
public final class SelectionModel<K> {
    /// Selection policy.
    private final SelectionMode mode;
    /// Immutable snapshots delivered after endpoint changes.
    private final Signal<@Unmodifiable Set<K>> selected = Signal.of(Set.of());
    /// Fixed endpoint of a range.
    private @Nullable K anchor;
    /// Most recent keyboard or pointer destination.
    private @Nullable K active;

    /// Creates an empty model.
    public SelectionModel(SelectionMode mode) {
        this.mode = Objects.requireNonNull(mode);
    }

    /// Selection cardinality policy.
    public SelectionMode mode() { return mode; }

    /// Observable immutable membership.
    public ReadableSignal<@Unmodifiable Set<K>> selectedKeys() { return selected; }

    /// Current range origin.
    public @Nullable K anchorKey() { return anchor; }

    /// Current navigation key.
    public @Nullable K activeKey() { return active; }

    /// Moves focus without changing membership.
    public void activate(K key) {
        active = Objects.requireNonNull(key);
        if (anchor == null) anchor = key;
    }

    /// Tests membership and tracks reactive reads.
    public boolean isSelected(K key) { return selected.get().contains(key); }

    /// Selects one key and starts a new range.
    public void selectSingle(K key) {
        anchor = active = Objects.requireNonNull(key);
        selected.set(mode == SelectionMode.NONE ? Set.of() : Set.of(key));
    }

    /// Changes one membership and starts a new range.
    public void toggle(K key) {
        anchor = active = Objects.requireNonNull(key);
        if (mode == SelectionMode.NONE) return;
        var next = new LinkedHashSet<>(selected.peek());
        if (!next.remove(key)) {
            if (mode == SelectionMode.SINGLE) next.clear();
            next.add(key);
        }
        selected.set(Set.copyOf(next));
    }

    /// Includes both endpoints. A hidden anchor starts a new range at the target.
    public void selectRange(List<K> orderedVisibleKeys, K targetKey) {
        int to = orderedVisibleKeys.indexOf(targetKey);
        if (to < 0) throw new IllegalArgumentException("Target is not visible");
        int from = anchor == null ? -1 : orderedVisibleKeys.indexOf(anchor);
        if (from < 0 || mode != SelectionMode.MULTIPLE) {
            selectSingle(targetKey);
            return;
        }
        active = targetKey;
        selected.set(Set.copyOf(orderedVisibleKeys.subList(Math.min(from, to), Math.max(from, to) + 1)));
    }

    /// Replaces membership, taking only the first item for single selection.
    public void selectAll(Collection<K> keys) {
        if (keys.isEmpty()) {
            clear();
            return;
        }
        K first = keys.iterator().next();
        if (mode != SelectionMode.MULTIPLE) {
            selectSingle(first);
            return;
        }
        anchor = first;
        for (K key : keys) active = key;
        selected.set(Set.copyOf(keys));
    }

    /// Clears membership and both endpoints.
    public void clear() {
        active = anchor = null;
        selected.set(Set.of());
    }

    /// Whether the projection has lost a selected key or a navigation endpoint.
    boolean hasMissingKeys(Set<K> validKeys) {
        return (active != null && !validKeys.contains(active))
                || (anchor != null && !validKeys.contains(anchor))
                || !validKeys.containsAll(selected.peek());
    }

    /// Discards deleted keys without interpreting their former positions.
    public void retainExisting(Set<K> validKeys) {
        if (active != null && !validKeys.contains(active)) active = null;
        if (anchor != null && !validKeys.contains(anchor)) anchor = null;
        var next = new LinkedHashSet<>(selected.peek());
        if (next.retainAll(validKeys)) selected.set(Set.copyOf(next));
    }
}
