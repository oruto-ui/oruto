package org.glavo.oruto.widgets.collection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Composable reactive filtering and sorting proxy operating on immutable business-object snapshots.
@NotNullByDefault
public final class SortFilterProxy<T> {
    /// Upstream source list signal.
    private final ReadableSignal<@Unmodifiable List<T>> source;
    /// Optional predicate filter.
    private final Signal<@Nullable Predicate<T>> filter = Signal.of(null);
    /// Optional sort comparator.
    private final Signal<@Nullable Comparator<T>> comparator = Signal.of(null);
    /// Case-insensitive substring query.
    private final Signal<String> searchQuery = Signal.of("");
    /// Optional text extractor paired with {@link #searchQuery}.
    private final Signal<@Nullable Function<T, String>> textExtractor = Signal.of(null);
    /// Memoized transformed snapshot.
    private final ReadableSignal<@Unmodifiable List<T>> items;

    /// Creates a proxy wrapping {@code source}.
    private SortFilterProxy(ReadableSignal<@Unmodifiable List<T>> source) {
        this.source = Objects.requireNonNull(source, "source");
        this.items = Signal.computed(this::recompute);
    }

    /// Creates a new reactive proxy wrapping {@code source}.
    public static <T> SortFilterProxy<T> of(ReadableSignal<@Unmodifiable List<T>> source) {
        return new SortFilterProxy<>(source);
    }

    /// Builds a composite comparator applying {@code comparators} in priority order.
    public static <T> @Nullable Comparator<T> multiSort(List<Comparator<T>> comparators) {
        Objects.requireNonNull(comparators, "comparators");
        if (comparators.isEmpty()) return null;
        Comparator<T> combined = comparators.getFirst();
        for (int i = 1; i < comparators.size(); i++) {
            combined = combined.thenComparing(comparators.get(i));
        }
        return combined;
    }

    /// Returns the reactive filter predicate signal.
    public Signal<@Nullable Predicate<T>> filter() { return filter; }

    /// Returns the reactive comparator signal.
    public Signal<@Nullable Comparator<T>> comparator() { return comparator; }

    /// Returns the reactive case-insensitive search query signal.
    public Signal<String> searchQuery() { return searchQuery; }

    /// Sets the filter predicate and returns {@code this}.
    public SortFilterProxy<T> filter(@Nullable Predicate<T> predicate) {
        filter.set(predicate);
        return this;
    }

    /// Sets the sort comparator and returns {@code this}.
    public SortFilterProxy<T> sortBy(@Nullable Comparator<T> order) {
        comparator.set(order);
        return this;
    }

    /// Configures case-insensitive substring filtering using {@code extractor}.
    public SortFilterProxy<T> searchable(Function<T, String> extractor) {
        textExtractor.set(Objects.requireNonNull(extractor, "extractor"));
        return this;
    }

    /// Updates the case-insensitive search query string.
    public SortFilterProxy<T> search(String query) {
        searchQuery.set(Objects.requireNonNull(query, "query"));
        return this;
    }

    /// Returns the memoized filtered and sorted output list signal.
    public ReadableSignal<@Unmodifiable List<T>> itemsSignal() {
        return items;
    }

    /// Returns the current filtered and sorted snapshot without subscribing.
    public @Unmodifiable List<T> items() {
        return items.peek();
    }

    /// Computes the filtered and sorted snapshot when any upstream signal changes.
    private @Unmodifiable List<T> recompute() {
        var input = source.get();
        var pred = filter.get();
        var order = comparator.get();
        var query = searchQuery.get().strip().toLowerCase(Locale.ROOT);
        var extractor = textExtractor.get();
        boolean useQuery = !query.isEmpty() && extractor != null;

        List<T> result;
        if (pred == null && !useQuery) {
            if (order == null) return input;
            result = new ArrayList<>(input);
        } else {
            result = new ArrayList<>(input.size());
            for (var item : input) {
                if (pred != null && !pred.test(item)) continue;
                if (useQuery) {
                    String text = extractor.apply(item);
                    if (text == null || !text.toLowerCase(Locale.ROOT).contains(query)) continue;
                }
                result.add(item);
            }
        }
        if (order != null) {
            result.sort(order);
        }
        return List.copyOf(result);
    }
}
