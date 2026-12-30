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
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reactive grouping proxy emitting flat headers and rows with collapsible group state.
@NotNullByDefault
public final class GroupedListProxy<T, G> {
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
    /// Extracts group key for each element.
    private final Function<T, G> keyExtractor;
    /// Optional group ordering comparator.
    private final @Nullable Comparator<G> groupOrder;
    /// Reactive set of collapsed group keys.
    private final Signal<@Unmodifiable Set<G>> collapsedGroups = Signal.of(Set.of());
    /// Memoized flattened output list.
    private final ReadableSignal<@Unmodifiable List<GroupedItem<T, G>>> items;

    /// Creates a reactive grouping proxy preserving source group encounter order.
    public GroupedListProxy(ReadableSignal<@Unmodifiable List<T>> source, Function<T, G> keyExtractor) {
        this(source, keyExtractor, null);
    }

    /// Creates a reactive grouping proxy with optional group key sorting.
    public GroupedListProxy(
            ReadableSignal<@Unmodifiable List<T>> source,
            Function<T, G> keyExtractor,
            @Nullable Comparator<G> groupOrder) {
        this.source = Objects.requireNonNull(source, "source");
        this.keyExtractor = Objects.requireNonNull(keyExtractor, "keyExtractor");
        this.groupOrder = groupOrder;
        this.items = Signal.computed(this::recompute);
    }

    /// Returns the reactive flattened list signal containing headers and visible rows.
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

    /// Recomputes flattened headers and expanded rows from upstream state.
    private @Unmodifiable List<GroupedItem<T, G>> recompute() {
        var input = source.get();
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
        return List.copyOf(out);
    }
}
