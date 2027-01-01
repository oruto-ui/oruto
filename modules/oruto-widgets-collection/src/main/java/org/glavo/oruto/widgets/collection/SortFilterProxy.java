package org.glavo.oruto.widgets.collection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Composable reactive filtering and sorting proxy implementing {@link ListDeltaSource}.
///
/// Preserves a zero-copy fast path when unfiltered and unsorted, and processes incremental
/// {@link ListDelta} edits (tail appends, $O(k \log N)$ sorted inserts, and order-preserving
/// in-place updates) without rescanning or re-sorting the entire collection.
@NotNullByDefault
public final class SortFilterProxy<T> implements ListDeltaSource<T> {
    /// Optional structured delta upstream source.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Legacy snapshot-only upstream source (null when {@link #deltaSource} is provided).
    private final @Nullable ReadableSignal<@Unmodifiable List<T>> snapshotSource;
    /// Optional predicate filter.
    private final Signal<@Nullable Predicate<T>> filter = Signal.of(null);
    /// Optional sort comparator.
    private final Signal<@Nullable Comparator<T>> comparator = Signal.of(null);
    /// Case-insensitive substring query.
    private final Signal<String> searchQuery = Signal.of("");
    /// Optional text extractor paired with {@link #searchQuery}.
    private final Signal<@Nullable Function<T, String>> textExtractor = Signal.of(null);
    /// Memoized downstream delta stream compared in O(1).
    private final ReadableSignal<ListDelta<T>> delta;
    /// Memoized transformed snapshot derived from {@link #delta}.
    private final ReadableSignal<@Unmodifiable List<T>> items;

    /// Nestable deferred-refresh batching state.
    private int deferDepth;
    private boolean pendingRefresh;
    private boolean hasPendingFilter;
    private boolean hasPendingComparator;
    private boolean hasPendingExtractor;
    private boolean hasPendingQuery;
    private @Nullable Predicate<T> pendingFilter;
    private @Nullable Comparator<T> pendingComparator;
    private @Nullable Function<T, String> pendingExtractor;
    private String pendingQuery = "";

    /// Unchecked {@link AutoCloseable} handle returned by {@link #deferRefresh()}.
    @NotNullByDefault
    public interface RefreshScope extends AutoCloseable {
        /// Flushes staged proxy mutations when the outermost deferred scope closes.
        @Override
        void close();
    }

    /// Incremental view state.
    private boolean initialized;
    private long lastSourceRevision = -1;
    private long viewRevision;
    private @Nullable List<T> lastSnapshotRef;
    private @Nullable Predicate<T> lastPred;
    private @Nullable Comparator<T> lastOrder;
    private String lastNormalizedQuery = "";
    private @Nullable Function<T, String> lastExtractor;
    private final ArrayList<T> viewItems = new ArrayList<>();
    private int[] viewToSource = new int[0];
    private int[] sourceToView = new int[0];
    private @Nullable ListDelta<T> lastDelta;

    /// Creates a snapshot-backed proxy.
    private SortFilterProxy(ReadableSignal<@Unmodifiable List<T>> source) {
        this.deltaSource = null;
        this.snapshotSource = Objects.requireNonNull(source, "source");
        this.delta = Signal.computed(this::recomputeDelta);
        this.items = this.delta.map(ListDelta::snapshot);
    }

    /// Creates an incremental delta-backed proxy.
    private SortFilterProxy(ListDeltaSource<T> source) {
        this.deltaSource = Objects.requireNonNull(source, "source");
        this.snapshotSource = null;
        this.delta = Signal.computed(this::recomputeDelta);
        this.items = this.delta.map(ListDelta::snapshot);
    }

    /// Creates a new reactive proxy wrapping a snapshot signal (emits {@link ListChange.Reset} deltas).
    public static <T> SortFilterProxy<T> of(ReadableSignal<@Unmodifiable List<T>> source) {
        return new SortFilterProxy<>(source);
    }

    /// Creates a new incremental reactive proxy wrapping a {@link ListDeltaSource}.
    public static <T> SortFilterProxy<T> of(ListDeltaSource<T> source) {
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

    /// Defers filter, comparator, extractor, and query updates until the outermost returned scope closes,
    /// guaranteeing a single batched recomputation and {@link ListDelta} emission.
    public RefreshScope deferRefresh() {
        deferDepth++;
        boolean[] closed = {false};
        return () -> {
            if (closed[0]) return;
            closed[0] = true;
            deferDepth--;
            if (deferDepth == 0 && pendingRefresh) {
                boolean applyFilter = hasPendingFilter;
                boolean applyComparator = hasPendingComparator;
                boolean applyExtractor = hasPendingExtractor;
                boolean applyQuery = hasPendingQuery;
                @Nullable Predicate<T> nextFilter = pendingFilter;
                @Nullable Comparator<T> nextComparator = pendingComparator;
                @Nullable Function<T, String> nextExtractor = pendingExtractor;
                String nextQuery = pendingQuery;
                pendingRefresh = false;
                hasPendingFilter = false;
                hasPendingComparator = false;
                hasPendingExtractor = false;
                hasPendingQuery = false;
                pendingFilter = null;
                pendingComparator = null;
                pendingExtractor = null;
                pendingQuery = "";
                Signal.batch(() -> {
                    if (applyFilter) filter.set(nextFilter);
                    if (applyComparator) comparator.set(nextComparator);
                    if (applyExtractor) textExtractor.set(nextExtractor);
                    if (applyQuery) searchQuery.set(nextQuery);
                });
            }
        };
    }

    /// Sets the filter predicate and returns {@code this}.
    public SortFilterProxy<T> filter(@Nullable Predicate<T> predicate) {
        if (deferDepth > 0) {
            pendingFilter = predicate;
            hasPendingFilter = true;
            pendingRefresh = true;
            return this;
        }
        filter.set(predicate);
        return this;
    }

    /// Sets the sort comparator and returns {@code this}.
    public SortFilterProxy<T> sortBy(@Nullable Comparator<T> order) {
        if (deferDepth > 0) {
            pendingComparator = order;
            hasPendingComparator = true;
            pendingRefresh = true;
            return this;
        }
        comparator.set(order);
        return this;
    }

    /// Configures case-insensitive substring filtering using {@code extractor}.
    public SortFilterProxy<T> searchable(Function<T, String> extractor) {
        Objects.requireNonNull(extractor, "extractor");
        if (deferDepth > 0) {
            pendingExtractor = extractor;
            hasPendingExtractor = true;
            pendingRefresh = true;
            return this;
        }
        textExtractor.set(extractor);
        return this;
    }

    /// Updates the case-insensitive search query string.
    public SortFilterProxy<T> search(String query) {
        Objects.requireNonNull(query, "query");
        if (deferDepth > 0) {
            pendingQuery = query;
            hasPendingQuery = true;
            pendingRefresh = true;
            return this;
        }
        searchQuery.set(query);
        return this;
    }

    @Override
    public ReadableSignal<ListDelta<T>> deltaSignal() {
        return delta;
    }

    @Override
    public ReadableSignal<@Unmodifiable List<T>> itemsSignal() {
        return items;
    }

    @Override
    public long revision() {
        return delta.peek().toRevision();
    }

    @Override
    public @Unmodifiable List<T> snapshot() {
        return delta.peek().snapshot();
    }

    /// Returns the current filtered and sorted snapshot without subscribing.
    public @Unmodifiable List<T> items() {
        return delta.peek().snapshot();
    }

    /// Maps an upstream source index to its view index, or {@code -1} if filtered out.
    public int toViewIndex(int sourceIndex) {
        delta.peek();
        if (sourceIndex < 0 || sourceIndex >= sourceToView.length) return -1;
        return sourceToView[sourceIndex];
    }

    /// Maps a view index back to its upstream source index.
    public int toSourceIndex(int viewIndex) {
        delta.peek();
        if (viewIndex < 0 || viewIndex >= viewToSource.length) {
            throw new IndexOutOfBoundsException("viewIndex: " + viewIndex);
        }
        return viewToSource[viewIndex];
    }

    /// Current visible row count after filtering.
    public int viewSize() {
        delta.peek();
        return viewToSource.length;
    }

    /// Current upstream source row count.
    public int sourceSize() {
        delta.peek();
        return sourceToView.length;
    }

    /// Tests whether {@code item} passes the active predicate and search query.
    private boolean matches(T item, @Nullable Predicate<T> pred, String query,
                            @Nullable Function<T, String> extractor) {
        if (pred != null && !pred.test(item)) return false;
        if (!query.isEmpty() && extractor != null) {
            @Nullable String text = extractor.apply(item);
            if (text == null || !text.toLowerCase(Locale.ROOT).contains(query)) return false;
        }
        return true;
    }

    /// Recomputes the downstream delta lazily using incremental fast paths whenever safe.
    private ListDelta<T> recomputeDelta() {
        @Nullable ListDelta<T> upstreamDelta = deltaSource == null ? null : deltaSource.deltaSignal().get();
        @Unmodifiable List<T> input = upstreamDelta != null ? upstreamDelta.snapshot()
                : Objects.requireNonNull(snapshotSource).get();
        @Nullable Predicate<T> pred = filter.get();
        @Nullable Comparator<T> order = comparator.get();
        String query = searchQuery.get().strip().toLowerCase(Locale.ROOT);
        @Nullable Function<T, String> extractor = textExtractor.get();
        boolean useQuery = !query.isEmpty() && extractor != null;
        String activeQuery = useQuery ? query : "";

        boolean configUnchanged = initialized
                && Objects.equals(pred, lastPred)
                && Objects.equals(order, lastOrder)
                && activeQuery.equals(lastNormalizedQuery)
                && Objects.equals(extractor, lastExtractor);

        // Attempt incremental delta application when upstream is revision-contiguous.
        if (configUnchanged && upstreamDelta != null && !upstreamDelta.isReset()
                && upstreamDelta.fromRevision() == lastSourceRevision) {
            @Nullable ListDelta<T> inc = tryApplyIncremental(upstreamDelta, pred, order, activeQuery, extractor);
            if (inc != null) {
                lastSourceRevision = upstreamDelta.toRevision();
                lastSnapshotRef = input;
                lastDelta = inc;
                return inc;
            }
        }

        // Full recompute path (initial load, config change, reset, or broad batch).
        lastPred = pred;
        lastOrder = order;
        lastNormalizedQuery = activeQuery;
        lastExtractor = extractor;
        lastSnapshotRef = input;
        if (upstreamDelta != null) lastSourceRevision = upstreamDelta.toRevision();

        long fromRev = viewRevision;
        if (initialized) viewRevision++;
        initialized = true;

        int n = input.size();
        sourceToView = new int[n];
        Arrays.fill(sourceToView, -1);
        viewItems.clear();

        if (pred == null && !useQuery && order == null) {
            // Preserve zero-copy fast path when unfiltered and unsorted.
            viewToSource = new int[n];
            for (int i = 0; i < n; i++) {
                viewToSource[i] = i;
                sourceToView[i] = i;
            }
            viewItems.addAll(input);
            var out = ListDelta.reset(fromRev, viewRevision, input);
            lastDelta = out;
            return out;
        }

        var matchedSourceIndices = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) {
            T item = input.get(i);
            if (matches(item, pred, activeQuery, extractor)) {
                matchedSourceIndices.add(i);
            }
        }
        if (order != null) {
            matchedSourceIndices.sort((a, b) -> order.compare(input.get(a), input.get(b)));
        }
        int m = matchedSourceIndices.size();
        viewToSource = new int[m];
        for (int v = 0; v < m; v++) {
            int s = matchedSourceIndices.get(v);
            viewToSource[v] = s;
            sourceToView[s] = v;
            viewItems.add(input.get(s));
        }
        var snapshot = List.copyOf(viewItems);
        var out = ListDelta.reset(fromRev, viewRevision, snapshot);
        lastDelta = out;
        return out;
    }

    /// Attempts to apply {@code upstream.changes()} incrementally; returns {@code null} to fall back to reset.
    private @Nullable ListDelta<T> tryApplyIncremental(
            ListDelta<T> upstream,
            @Nullable Predicate<T> pred,
            @Nullable Comparator<T> order,
            String query,
            @Nullable Function<T, String> extractor
    ) {
        var changes = upstream.changes();
        var emitted = new ArrayList<ListChange<T>>(changes.size());
        var input = upstream.snapshot();
        boolean unfilteredUnsorted = pred == null && query.isEmpty() && order == null;

        for (var change : changes) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    int k = ins.items().size();
                    if (k > Math.max(64, Math.max(1, sourceToView.length) / 4)) {
                        return null;
                    }
                    // Shift sourceToView for indices >= ins.index().
                    int oldSourceLen = sourceToView.length;
                    int[] nextSourceToView = new int[oldSourceLen + k];
                    System.arraycopy(sourceToView, 0, nextSourceToView, 0, ins.index());
                    Arrays.fill(nextSourceToView, ins.index(), ins.index() + k, -1);
                    System.arraycopy(sourceToView, ins.index(), nextSourceToView, ins.index() + k, oldSourceLen - ins.index());
                    sourceToView = nextSourceToView;
                    // Shift viewToSource entries pointing >= ins.index().
                    for (int v = 0; v < viewToSource.length; v++) {
                        if (viewToSource[v] >= ins.index()) viewToSource[v] += k;
                    }

                    if (order == null && ins.index() == oldSourceLen) {
                        // Tail append fast path for unsorted views.
                        var matched = new ArrayList<T>(k);
                        int startView = viewItems.size();
                        var matchedSrc = new ArrayList<Integer>(k);
                        for (int i = 0; i < k; i++) {
                            T item = ins.items().get(i);
                            if (matches(item, pred, query, extractor)) {
                                int srcIdx = ins.index() + i;
                                int viewIdx = startView + matched.size();
                                matched.add(item);
                                matchedSrc.add(srcIdx);
                                sourceToView[srcIdx] = viewIdx;
                            }
                        }
                        if (!matched.isEmpty()) {
                            int[] nextV2S = Arrays.copyOf(viewToSource, startView + matched.size());
                            for (int i = 0; i < matched.size(); i++) {
                                nextV2S[startView + i] = matchedSrc.get(i);
                            }
                            viewToSource = nextV2S;
                            viewItems.addAll(matched);
                            emitted.add(new ListChange.Inserted<>(startView, matched));
                        }
                    } else if (order != null) {
                        // Binary-search insertion O(k log N).
                        for (int i = 0; i < k; i++) {
                            T item = ins.items().get(i);
                            if (!matches(item, pred, query, extractor)) continue;
                            int srcIdx = ins.index() + i;
                            int pos = findInsertPosition(item, order);
                            insertIntoView(pos, srcIdx, item);
                            emitted.add(new ListChange.Inserted<>(pos, List.of(item)));
                        }
                    } else {
                        // Mid-list unsorted insert.
                        for (int i = 0; i < k; i++) {
                            T item = ins.items().get(i);
                            if (!matches(item, pred, query, extractor)) continue;
                            int srcIdx = ins.index() + i;
                            int pos = findNaturalInsertPosition(srcIdx);
                            insertIntoView(pos, srcIdx, item);
                            emitted.add(new ListChange.Inserted<>(pos, List.of(item)));
                        }
                    }
                }
                case ListChange.Removed<T> rem -> {
                    int start = rem.index();
                    int count = rem.count();
                    int end = start + count;
                    // Remove visible items in reverse view-index order to keep shifts local.
                    var removedViews = new ArrayList<Integer>();
                    for (int s = start; s < end; s++) {
                        int v = sourceToView[s];
                        if (v >= 0) removedViews.add(v);
                    }
                    removedViews.sort(Comparator.reverseOrder());
                    for (int v : removedViews) {
                        removeFromView(v);
                        emitted.add(new ListChange.Removed<>(v, 1));
                    }
                    int oldLen = sourceToView.length;
                    int[] nextS2V = new int[oldLen - count];
                    System.arraycopy(sourceToView, 0, nextS2V, 0, start);
                    System.arraycopy(sourceToView, end, nextS2V, start, oldLen - end);
                    sourceToView = nextS2V;
                    for (int v = 0; v < viewToSource.length; v++) {
                        if (viewToSource[v] >= end) viewToSource[v] -= count;
                    }
                }
                case ListChange.Replaced<T> rep -> {
                    for (int i = 0; i < rep.items().size(); i++) {
                        int srcIdx = rep.index() + i;
                        T nextItem = rep.items().get(i);
                        handleItemChange(srcIdx, nextItem, pred, order, query, extractor, emitted, true);
                    }
                }
                case ListChange.Updated<T> upd -> {
                    for (int i = 0; i < upd.count(); i++) {
                        int srcIdx = upd.index() + i;
                        T nextItem = input.get(srcIdx);
                        handleItemChange(srcIdx, nextItem, pred, order, query, extractor, emitted, false);
                    }
                }
                case ListChange.Moved<T> _, ListChange.Reset<T> _ -> {
                    return null;
                }
            }
        }

        if (emitted.isEmpty() && lastDelta != null) {
            // Hidden-only edit: keep downstream delta reference unchanged (zero wakeup).
            return lastDelta;
        }
        long fromRev = viewRevision;
        viewRevision++;
        @Unmodifiable List<T> outSnapshot = unfilteredUnsorted ? input : List.copyOf(viewItems);
        return new ListDelta<>(fromRev, viewRevision, emitted, outSnapshot);
    }

    /// Handles all 4 visibility transitions for an updated or replaced source element.
    private void handleItemChange(
            int srcIdx,
            T nextItem,
            @Nullable Predicate<T> pred,
            @Nullable Comparator<T> order,
            String query,
            @Nullable Function<T, String> extractor,
            List<ListChange<T>> emitted,
            boolean isReplace
    ) {
        int oldView = sourceToView[srcIdx];
        boolean nowVisible = matches(nextItem, pred, query, extractor);
        if (oldView < 0 && !nowVisible) {
            return; // Hidden -> Hidden: zero downstream delta.
        }
        if (oldView >= 0 && !nowVisible) {
            removeFromView(oldView);
            sourceToView[srcIdx] = -1;
            emitted.add(new ListChange.Removed<>(oldView, 1));
            return;
        }
        if (oldView < 0) {
            int pos = order != null ? findInsertPosition(nextItem, order) : findNaturalInsertPosition(srcIdx);
            insertIntoView(pos, srcIdx, nextItem);
            emitted.add(new ListChange.Inserted<>(pos, List.of(nextItem)));
            return;
        }
        // Visible -> Visible: check immediate sorted neighbors before moving.
        if (order == null || orderPreserved(oldView, nextItem, order)) {
            viewItems.set(oldView, nextItem);
            emitted.add(isReplace
                    ? new ListChange.Replaced<>(oldView, List.of(nextItem))
                    : new ListChange.Updated<>(oldView, 1));
            return;
        }
        // Order changed: reposition via binary search.
        removeFromView(oldView);
        int nextView = findInsertPosition(nextItem, order);
        insertIntoView(nextView, srcIdx, nextItem);
        emitted.add(new ListChange.Moved<>(oldView, nextView, 1));
        emitted.add(isReplace
                ? new ListChange.Replaced<>(nextView, List.of(nextItem))
                : new ListChange.Updated<>(nextView, 1));
    }

    private boolean orderPreserved(int viewIdx, T item, Comparator<T> order) {
        if (viewIdx > 0 && order.compare(viewItems.get(viewIdx - 1), item) > 0) return false;
        if (viewIdx + 1 < viewItems.size() && order.compare(item, viewItems.get(viewIdx + 1)) > 0) return false;
        return true;
    }

    private int findInsertPosition(T item, Comparator<T> order) {
        int idx = java.util.Collections.binarySearch(viewItems, item, order);
        return idx >= 0 ? idx : -(idx + 1);
    }

    private int findNaturalInsertPosition(int srcIdx) {
        for (int v = 0; v < viewToSource.length; v++) {
            if (viewToSource[v] > srcIdx) return v;
        }
        return viewToSource.length;
    }

    private void insertIntoView(int viewIdx, int srcIdx, T item) {
        viewItems.add(viewIdx, item);
        int[] nextV2S = new int[viewToSource.length + 1];
        System.arraycopy(viewToSource, 0, nextV2S, 0, viewIdx);
        nextV2S[viewIdx] = srcIdx;
        System.arraycopy(viewToSource, viewIdx, nextV2S, viewIdx + 1, viewToSource.length - viewIdx);
        viewToSource = nextV2S;
        for (int v = viewIdx; v < viewToSource.length; v++) {
            sourceToView[viewToSource[v]] = v;
        }
    }

    private void removeFromView(int viewIdx) {
        int removedSrc = viewToSource[viewIdx];
        viewItems.remove(viewIdx);
        int[] nextV2S = new int[viewToSource.length - 1];
        System.arraycopy(viewToSource, 0, nextV2S, 0, viewIdx);
        System.arraycopy(viewToSource, viewIdx + 1, nextV2S, viewIdx, viewToSource.length - viewIdx - 1);
        viewToSource = nextV2S;
        sourceToView[removedSrc] = -1;
        for (int v = viewIdx; v < viewToSource.length; v++) {
            sourceToView[viewToSource[v]] = v;
        }
    }
}
