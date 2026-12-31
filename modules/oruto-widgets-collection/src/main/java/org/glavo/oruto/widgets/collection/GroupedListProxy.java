package org.glavo.oruto.widgets.collection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reactive grouping proxy emitting flat headers and rows with collapsible group state and
/// incremental {@link ListDelta} transitions.
@NotNullByDefault
public final class GroupedListProxy<T, G> implements ListDeltaSource<GroupedListProxy.GroupedItem<T, G>> {
    /// Flattened item emitted by {@link GroupedListProxy}.
    @NotNullByDefault
    public sealed interface GroupedItem<T, G> permits GroupHeader, GroupRow {}

    /// Header row introducing a group and its member count.
    @NotNullByDefault
    public record GroupHeader<T, G>(G key, int count, boolean collapsed) implements GroupedItem<T, G> {}

    /// Member row belonging to an expanded group.
    @NotNullByDefault
    public record GroupRow<T, G>(G groupKey, T value) implements GroupedItem<T, G> {}

    /// Upstream source list signal.
    private final ReadableSignal<@Unmodifiable List<T>> source;
    /// Optional upstream incremental {@link ListDeltaSource}.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Extracts group key for each element.
    private final Function<T, G> keyExtractor;
    /// Optional group ordering comparator.
    private final @Nullable Comparator<G> groupOrder;
    /// Reactive set of collapsed group keys.
    private final Signal<@Unmodifiable Set<G>> collapsedGroups = Signal.of(Set.of());
    /// Memoized revisioned delta output signal.
    private final ReadableSignal<ListDelta<GroupedItem<T, G>>> delta;

    /// Returns the latest monotonic emitted revision without subscribing.
    @Override
    public long revision() {
        return delta.peek().toRevision();
    }

    /// Returns the latest flattened grouped item snapshot.
    @Override
    public @Unmodifiable List<GroupedItem<T, G>> snapshot() {
        return delta.peek().snapshot();
    }
    /// Memoized flattened output list derived from {@link #delta}.
    private final ReadableSignal<@Unmodifiable List<GroupedItem<T, G>>> items;
    /// Previous group ordering snapshot for incremental diffing.
    private @Nullable List<G> lastKeys;
    /// Previous upstream input snapshot for incremental single-group delta diffing.
    private @Unmodifiable List<T> lastInput = List.of();
    /// Previous upstream delta revision, or -1 before the first delta read.
    private long lastUpstreamRevision = -1L;
    /// Previous flattened output snapshot.
    private @Unmodifiable List<GroupedItem<T, G>> lastItems = List.of();
    /// Previous collapsed set.
    private @Unmodifiable Set<G> lastCollapsed = Set.of();
    /// Monotonic emitted revision counter.
    private long revision;

    /// Creates a reactive grouping proxy preserving source group encounter order.
    public GroupedListProxy(ReadableSignal<@Unmodifiable List<T>> source, Function<T, G> keyExtractor) {
        this(source, null, keyExtractor, null);
    }

    /// Creates a reactive grouping proxy with optional group key sorting.
    public GroupedListProxy(
            ReadableSignal<@Unmodifiable List<T>> source,
            Function<T, G> keyExtractor,
            @Nullable Comparator<G> groupOrder) {
        this(source, null, keyExtractor, groupOrder);
    }

    /// Creates a reactive grouping proxy backed by an upstream {@link ListDeltaSource}.
    public static <T, G> GroupedListProxy<T, G> of(ListDeltaSource<T> source, Function<T, G> keyExtractor) {
        return of(source, keyExtractor, null);
    }

    /// Creates a reactive grouping proxy backed by an upstream {@link ListDeltaSource} with optional group sorting.
    public static <T, G> GroupedListProxy<T, G> of(
            ListDeltaSource<T> source,
            Function<T, G> keyExtractor,
            @Nullable Comparator<G> groupOrder) {
        Objects.requireNonNull(source, "source");
        return new GroupedListProxy<>(source.itemsSignal(), source, keyExtractor, groupOrder);
    }

    /// Full constructor wiring optional incremental upstream delta tracking.
    private GroupedListProxy(
            ReadableSignal<@Unmodifiable List<T>> source,
            @Nullable ListDeltaSource<T> deltaSource,
            Function<T, G> keyExtractor,
            @Nullable Comparator<G> groupOrder) {
        this.source = Objects.requireNonNull(source, "source");
        this.deltaSource = deltaSource;
        this.keyExtractor = Objects.requireNonNull(keyExtractor, "keyExtractor");
        this.groupOrder = groupOrder;
        this.delta = Signal.computed(this::recomputeDelta);
        this.items = this.delta.map(ListDelta::snapshot);
    }

    /// Returns the revisioned {@link ListDelta} stream for incremental consumers.
    @Override
    public ReadableSignal<ListDelta<GroupedItem<T, G>>> deltaSignal() {
        return delta;
    }

    /// Returns the reactive flattened list signal containing headers and visible rows.
    @Override
    public ReadableSignal<@Unmodifiable List<GroupedItem<T, G>>> itemsSignal() {
        return items;
    }

    /// Returns the current flattened snapshot without subscribing.
    public @Unmodifiable List<GroupedItem<T, G>> items() {
        return items.peek();
    }

    /// Returns whether {@code groupKey} is currently collapsed.
    public boolean isCollapsed(G groupKey) {
        return collapsedGroups.peek().contains(groupKey);
    }

    /// Toggles the collapsed state of {@code groupKey}.
    public void toggleGroup(G groupKey) {
        Objects.requireNonNull(groupKey, "groupKey");
        var next = new HashSet<>(collapsedGroups.peek());
        if (!next.remove(groupKey)) next.add(groupKey);
        collapsedGroups.set(Set.copyOf(next));
    }

    /// Collapses every group currently present in the source list.
    public void collapseAll() {
        var next = new HashSet<G>();
        for (var item : source.peek()) {
            next.add(keyExtractor.apply(item));
        }
        collapsedGroups.set(Set.copyOf(next));
    }

    /// Expands all groups.
    public void expandAll() {
        collapsedGroups.set(Set.of());
    }

    /// Recomputes flattened headers and expanded rows, emitting targeted deltas when group order is unchanged.
    private ListDelta<GroupedItem<T, G>> recomputeDelta() {
        @Nullable ListDelta<T> upstreamDelta = deltaSource != null ? deltaSource.deltaSignal().get() : null;
        var input = upstreamDelta != null ? upstreamDelta.snapshot() : source.get();
        var collapsed = collapsedGroups.get();
        var buckets = new LinkedHashMap<G, List<T>>();
        for (var item : input) {
            G key = keyExtractor.apply(item);
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        var keys = new ArrayList<>(buckets.keySet());
        if (groupOrder != null) {
            keys.sort(groupOrder);
        }
        var out = new ArrayList<GroupedItem<T, G>>(keys.size() + input.size());
        for (var key : keys) {
            var rows = buckets.get(key);
            boolean isCollapsed = collapsed.contains(key);
            out.add(new GroupHeader<>(key, rows.size(), isCollapsed));
            if (!isCollapsed) {
                for (var row : rows) {
                    out.add(new GroupRow<>(key, row));
                }
            }
        }
        var snapshot = List.copyOf(out);
        long fromRev = revision;
        long toRev = ++revision;
        ListDelta<GroupedItem<T, G>> result;
        if (lastKeys != null && lastKeys.equals(keys)) {
            if (!lastCollapsed.equals(collapsed)) {
                result = diffSingleGroupToggleOrReset(fromRev, toRev, keys, collapsed, snapshot);
            } else if (upstreamDelta != null && lastUpstreamRevision >= 0
                    && upstreamDelta.fromRevision() == lastUpstreamRevision
                    && !upstreamDelta.isReset()
                    && upstreamDelta.changes().size() == 1) {
                result = diffSingleUpstreamChange(fromRev, toRev, upstreamDelta.changes().getFirst(),
                        input, collapsed, snapshot);
            } else {
                result = ListDelta.reset(fromRev, toRev, snapshot);
            }
        } else {
            result = ListDelta.reset(fromRev, toRev, snapshot);
        }
        lastKeys = keys;
        lastInput = input;
        if (upstreamDelta != null) lastUpstreamRevision = upstreamDelta.toRevision();
        lastCollapsed = collapsed;
        lastItems = snapshot;
        return result;
    }

    /// Emits targeted deltas for a single upstream insert/remove/replace/update affecting one existing group.
    private ListDelta<GroupedItem<T, G>> diffSingleUpstreamChange(
            long fromRev, long toRev, ListChange<T> change,
            @Unmodifiable List<T> input, Set<G> collapsed,
            @Unmodifiable List<GroupedItem<T, G>> snapshot) {
        switch (change) {
            case ListChange.Inserted<T> ins -> {
                G target = keyExtractor.apply(ins.items().getFirst());
                for (T item : ins.items()) {
                    if (!Objects.equals(target, keyExtractor.apply(item))) {
                        return ListDelta.reset(fromRev, toRev, snapshot);
                    }
                }
                int headerIdx = headerIndex(snapshot, target);
                if (headerIdx < 0 || headerIdx != headerIndex(lastItems, target)) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                var changes = new ArrayList<ListChange<GroupedItem<T, G>>>(2);
                changes.add(new ListChange.Replaced<>(headerIdx, List.of(snapshot.get(headerIdx))));
                if (!collapsed.contains(target)) {
                    int withinGroup = countInGroupBefore(input, ins.index(), target);
                    int flatStart = headerIdx + 1 + withinGroup;
                    changes.add(new ListChange.Inserted<>(flatStart,
                            snapshot.subList(flatStart, flatStart + ins.items().size())));
                }
                return new ListDelta<>(fromRev, toRev, changes, snapshot);
            }
            case ListChange.Removed<T> rem -> {
                if (rem.index() + rem.count() > lastInput.size()) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                G target = keyExtractor.apply(lastInput.get(rem.index()));
                for (int i = 1; i < rem.count(); i++) {
                    if (!Objects.equals(target, keyExtractor.apply(lastInput.get(rem.index() + i)))) {
                        return ListDelta.reset(fromRev, toRev, snapshot);
                    }
                }
                int headerIdx = headerIndex(snapshot, target);
                if (headerIdx < 0 || headerIdx != headerIndex(lastItems, target)) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                var changes = new ArrayList<ListChange<GroupedItem<T, G>>>(2);
                changes.add(new ListChange.Replaced<>(headerIdx, List.of(snapshot.get(headerIdx))));
                if (!collapsed.contains(target)) {
                    int withinGroup = countInGroupBefore(lastInput, rem.index(), target);
                    changes.add(new ListChange.Removed<>(headerIdx + 1 + withinGroup, rem.count()));
                }
                return new ListDelta<>(fromRev, toRev, changes, snapshot);
            }
            case ListChange.Replaced<T> rep -> {
                if (rep.index() + rep.items().size() > lastInput.size()) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                G target = keyExtractor.apply(rep.items().getFirst());
                for (int i = 0; i < rep.items().size(); i++) {
                    if (!Objects.equals(target, keyExtractor.apply(rep.items().get(i)))
                            || !Objects.equals(target, keyExtractor.apply(lastInput.get(rep.index() + i)))) {
                        return ListDelta.reset(fromRev, toRev, snapshot);
                    }
                }
                int headerIdx = headerIndex(snapshot, target);
                if (headerIdx < 0 || headerIdx != headerIndex(lastItems, target)) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                if (collapsed.contains(target)) {
                    return new ListDelta<>(fromRev, toRev, List.of(), snapshot);
                }
                int withinGroup = countInGroupBefore(input, rep.index(), target);
                int flatStart = headerIdx + 1 + withinGroup;
                return new ListDelta<>(fromRev, toRev,
                        List.of(new ListChange.Replaced<>(flatStart,
                                snapshot.subList(flatStart, flatStart + rep.items().size()))),
                        snapshot);
            }
            case ListChange.Updated<T> upd -> {
                if (upd.index() + upd.count() > input.size()) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                G target = keyExtractor.apply(input.get(upd.index()));
                for (int i = 1; i < upd.count(); i++) {
                    if (!Objects.equals(target, keyExtractor.apply(input.get(upd.index() + i)))) {
                        return ListDelta.reset(fromRev, toRev, snapshot);
                    }
                }
                int headerIdx = headerIndex(snapshot, target);
                if (headerIdx < 0 || headerIdx != headerIndex(lastItems, target)) {
                    return ListDelta.reset(fromRev, toRev, snapshot);
                }
                if (collapsed.contains(target)) {
                    return new ListDelta<>(fromRev, toRev, List.of(), snapshot);
                }
                int withinGroup = countInGroupBefore(input, upd.index(), target);
                return new ListDelta<>(fromRev, toRev,
                        List.of(new ListChange.Updated<>(headerIdx + 1 + withinGroup, upd.count())),
                        snapshot);
            }
            default -> {
                return ListDelta.reset(fromRev, toRev, snapshot);
            }
        }
    }

    /// Counts how many items strictly before {@code limitIndex} belong to {@code groupKey}.
    private int countInGroupBefore(List<T> list, int limitIndex, G groupKey) {
        int count = 0;
        for (int i = 0; i < limitIndex; i++) {
            if (Objects.equals(groupKey, keyExtractor.apply(list.get(i)))) count++;
        }
        return count;
    }

    /// Emits targeted {@link ListChange.Replaced} / {@link ListChange.Inserted} / {@link ListChange.Removed}
    /// for a single-group collapse toggle, falling back to {@link ListDelta#reset} for multi-group edits.
    private ListDelta<GroupedItem<T, G>> diffSingleGroupToggleOrReset(
            long fromRev, long toRev, List<G> keys, Set<G> collapsed,
            @Unmodifiable List<GroupedItem<T, G>> snapshot) {
        if (!lastCollapsed.equals(collapsed)) {
            int toggled = 0;
            @Nullable G target = null;
            for (var k : keys) {
                if (lastCollapsed.contains(k) != collapsed.contains(k)) {
                    toggled++;
                    target = k;
                }
            }
            if (toggled == 1 && target != null) {
                int oldIdx = headerIndex(lastItems, target);
                int newIdx = headerIndex(snapshot, target);
                if (oldIdx == newIdx && oldIdx >= 0) {
                    var changes = new ArrayList<ListChange<GroupedItem<T, G>>>(2);
                    var header = snapshot.get(newIdx);
                    changes.add(new ListChange.Replaced<>(newIdx, List.of(header)));
                    int diff = snapshot.size() - lastItems.size();
                    if (diff > 0) {
                        changes.add(new ListChange.Inserted<>(newIdx + 1, snapshot.subList(newIdx + 1, newIdx + 1 + diff)));
                    } else if (diff < 0) {
                        changes.add(new ListChange.Removed<>(newIdx + 1, -diff));
                    }
                    return new ListDelta<>(fromRev, toRev, changes, snapshot);
                }
            }
        }
        return ListDelta.reset(fromRev, toRev, snapshot);
    }

    /// Finds the index of the {@link GroupHeader} matching {@code groupKey}, or `-1`.
    private int headerIndex(List<GroupedItem<T, G>> list, G groupKey) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) instanceof GroupHeader<T, G> h && h.key().equals(groupKey)) return i;
        }
        return -1;
    }
}
