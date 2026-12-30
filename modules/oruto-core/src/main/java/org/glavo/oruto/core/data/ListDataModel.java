package org.glavo.oruto.core.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-writer mutable list model emitting immutable revision-stamped {@link ListDelta} snapshots.
@NotNullByDefault
public final class ListDataModel<T> implements ListDeltaSource<T> {
    /// Maximum number of granular ops accumulated inside a batch before collapsing to {@link ListChange.Reset}.
    private static final int MAX_BATCH_OPS = 64;
    /// Default soft guardrail for opt-in {@link #trackSignals}.
    public static final int DEFAULT_MAX_TRACKED_ITEMS = 4096;

    /// Internal mutable backing storage (never exposed directly to readers).
    private final ArrayList<T> items;
    /// Optional stable identity extractor enabling {@link #notifyUpdatedByKey(Object)}.
    private final @Nullable Function<? super T, ?> keyExtractor;
    /// Owning writer thread enforcing single-writer safety.
    private final Thread writerThread = Thread.currentThread();
    /// Monotonic revision counter incremented on each emitted delta.
    private long revision;
    /// Latest immutable snapshot reference matching {@link #revision}.
    private @Unmodifiable List<T> latestSnapshot;
    /// Reactive delta stream compared in O(1) by revision and snapshot identity.
    private final Signal<ListDelta<T>> delta;
    /// Compatibility snapshot signal derived from {@link #delta}.
    private final ReadableSignal<@Unmodifiable List<T>> snapshotSignal;

    /// Nesting depth of active {@link #batch(Runnable)} calls.
    private int batchDepth;
    /// Pending edits accumulated during the outermost batch.
    private final ArrayList<ListChange<T>> pendingChanges = new ArrayList<>();
    /// Revision captured when the outermost batch began.
    private long batchStartRevision;
    /// True once batch edits overflowed the incremental threshold.
    private boolean batchCollapsedToReset;

    /// Creates an empty model without a key extractor.
    public ListDataModel() {
        this(List.of(), null);
    }

    /// Creates a model initialized from {@code initial} without a key extractor.
    public ListDataModel(List<? extends T> initial) {
        this(initial, null);
    }

    /// Creates a model initialized from {@code initial} with an optional stable key extractor.
    public ListDataModel(List<? extends T> initial, @Nullable Function<? super T, ?> keyExtractor) {
        this.items = new ArrayList<>(Objects.requireNonNull(initial, "initial"));
        this.keyExtractor = keyExtractor;
        this.latestSnapshot = List.copyOf(this.items);
        this.delta = Signal.of(ListDelta.reset(0, 0, this.latestSnapshot));
        this.snapshotSignal = this.delta.map(ListDelta::snapshot);
    }

    private void checkThread() {
        if (Thread.currentThread() != writerThread) {
            throw new IllegalStateException("ListDataModel must be mutated from its owning writer thread");
        }
    }

    @Override
    public ReadableSignal<ListDelta<T>> deltaSignal() {
        return delta;
    }

    @Override
    public ReadableSignal<@Unmodifiable List<T>> itemsSignal() {
        return snapshotSignal;
    }

    @Override
    public long revision() {
        return revision;
    }

    @Override
    public @Unmodifiable List<T> snapshot() {
        return latestSnapshot;
    }

    /// Current element count.
    public int size() {
        return items.size();
    }

    /// Returns the element at {@code index}.
    public T get(int index) {
        return items.get(index);
    }

    /// Appends a single item at the tail.
    public void append(T item) {
        Objects.requireNonNull(item, "item");
        insert(items.size(), item);
    }

    /// Appends all {@code newItems} at the tail as a single {@link ListChange.Inserted} op.
    public void appendAll(List<? extends T> newItems) {
        insertAll(items.size(), newItems);
    }

    /// Inserts {@code item} at {@code index}.
    public void insert(int index, T item) {
        checkThread();
        Objects.requireNonNull(item, "item");
        items.add(index, item);
        record(new ListChange.Inserted<>(index, List.of(item)));
    }

    /// Inserts all {@code newItems} starting at {@code index}.
    public void insertAll(int index, List<? extends T> newItems) {
        checkThread();
        Objects.requireNonNull(newItems, "newItems");
        if (newItems.isEmpty()) return;
        List<T> copy = List.copyOf(newItems);
        items.addAll(index, copy);
        record(new ListChange.Inserted<>(index, copy));
    }

    /// Removes the element at {@code index} and returns it.
    public T remove(int index) {
        checkThread();
        T removed = items.remove(index);
        record(new ListChange.Removed<>(index, 1));
        return removed;
    }

    /// Removes the half-open range {@code [fromIndex, toIndex)}.
    public void removeRange(int fromIndex, int toIndex) {
        checkThread();
        if (fromIndex < 0 || toIndex > items.size() || fromIndex > toIndex) {
            throw new IndexOutOfBoundsException("Invalid range [" + fromIndex + ", " + toIndex + ")");
        }
        int count = toIndex - fromIndex;
        if (count == 0) return;
        items.subList(fromIndex, toIndex).clear();
        record(new ListChange.Removed<>(fromIndex, count));
    }

    /// Replaces the element at {@code index} and returns the previous value.
    public T set(int index, T item) {
        checkThread();
        Objects.requireNonNull(item, "item");
        T prev = items.set(index, item);
        record(new ListChange.Replaced<>(index, List.of(item)));
        return prev;
    }

    /// Moves the element at {@code fromIndex} to {@code toIndex}.
    public void move(int fromIndex, int toIndex) {
        checkThread();
        if (fromIndex < 0 || fromIndex >= items.size() || toIndex < 0 || toIndex >= items.size()) {
            throw new IndexOutOfBoundsException("Invalid move indices: " + fromIndex + " -> " + toIndex);
        }
        if (fromIndex == toIndex) return;
        T moved = items.remove(fromIndex);
        items.add(toIndex, moved);
        record(new ListChange.Moved<>(fromIndex, toIndex, 1));
    }

    /// Signals a sort/filter-relevant metadata update for the item at {@code index}.
    public void notifyUpdated(int index) {
        notifyUpdatedRange(index, 1);
    }

    /// Signals a sort/filter-relevant metadata update for {@code count} items starting at {@code index}.
    public void notifyUpdatedRange(int index, int count) {
        checkThread();
        if (index < 0 || count < 0 || index + count > items.size()) {
            throw new IndexOutOfBoundsException("Invalid update range [" + index + ", +" + count + ")");
        }
        if (count == 0) return;
        record(new ListChange.Updated<>(index, count));
    }

    /// Finds the item whose extracted key equals {@code key} and emits {@link ListChange.Updated}.
    public boolean notifyUpdatedByKey(Object key) {
        checkThread();
        Objects.requireNonNull(key, "key");
        if (keyExtractor == null) {
            throw new IllegalStateException("notifyUpdatedByKey requires a keyExtractor");
        }
        for (int i = 0; i < items.size(); i++) {
            if (Objects.equals(keyExtractor.apply(items.get(i)), key)) {
                record(new ListChange.Updated<>(i, 1));
                return true;
            }
        }
        return false;
    }

    /// Replaces the entire contents and emits a {@link ListChange.Reset} delta.
    public void replaceAll(List<? extends T> nextItems) {
        checkThread();
        Objects.requireNonNull(nextItems, "nextItems");
        items.clear();
        items.addAll(nextItems);
        record(new ListChange.Reset<>());
    }

    /// Coalesces multiple mutations executed by {@code mutations} into a single emitted {@link ListDelta}.
    ///
    /// Automatically collapses to {@link ListChange.Reset} when accumulated edits exceed {@value #MAX_BATCH_OPS}
    /// or one quarter of the model size.
    public void batch(Runnable mutations) {
        checkThread();
        Objects.requireNonNull(mutations, "mutations");
        if (batchDepth == 0) {
            batchStartRevision = revision;
            pendingChanges.clear();
            batchCollapsedToReset = false;
        }
        batchDepth++;
        try {
            mutations.run();
        } finally {
            batchDepth--;
            if (batchDepth == 0 && (!pendingChanges.isEmpty() || batchCollapsedToReset)) {
                long fromRev = batchStartRevision;
                long toRev = ++revision;
                latestSnapshot = Collections.unmodifiableList(new ArrayList<>(items));
                List<ListChange<T>> changes;
                if (batchCollapsedToReset) {
                    changes = List.of(new ListChange.Reset<>());
                } else {
                    changes = List.copyOf(pendingChanges);
                }
                pendingChanges.clear();
                batchCollapsedToReset = false;
                delta.set(new ListDelta<>(fromRev, toRev, changes, latestSnapshot));
            }
        }
    }

    /// Explicitly opts into tracking sort/filter-relevant signals across items up to
    /// {@link #DEFAULT_MAX_TRACKED_ITEMS}. Prefer cell-local bindings for display-only fields.
    public Subscription trackSignals(EffectScope scope, Function<T, List<ReadableSignal<?>>> extractor) {
        return trackSignals(scope, extractor, DEFAULT_MAX_TRACKED_ITEMS);
    }

    /// Explicitly opts into tracking sort/filter-relevant signals across at most {@code maxTrackedItems} items.
    public Subscription trackSignals(
            EffectScope scope,
            Function<T, List<ReadableSignal<?>>> extractor,
            int maxTrackedItems
    ) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(extractor, "extractor");
        if (maxTrackedItems <= 0) throw new IllegalArgumentException("maxTrackedItems must be > 0");

        var perItemSubs = new ArrayList<Subscription>();
        var active = new boolean[]{true};
        Runnable rebind = () -> {
            for (var s : perItemSubs) s.unsubscribe();
            perItemSubs.clear();
            if (!active[0]) return;
            int limit = Math.min(items.size(), maxTrackedItems);
            for (int i = 0; i < limit; i++) {
                final int index = i;
                var signals = extractor.apply(items.get(i));
                if (signals.isEmpty()) continue;
                var initialized = new boolean[]{false};
                Subscription sub = scope.effect(() -> {
                    for (var sig : signals) sig.get();
                    if (!initialized[0]) {
                        initialized[0] = true;
                        return;
                    }
                    if (active[0] && index < items.size()) {
                        notifyUpdated(index);
                    }
                });
                perItemSubs.add(sub);
            }
        };
        var deltaInit = new boolean[]{false};
        Subscription modelSub = scope.effect(() -> {
            delta.get();
            if (!deltaInit[0]) {
                deltaInit[0] = true;
                rebind.run();
                return;
            }
            rebind.run();
        });
        return scope.onDispose(() -> {
            active[0] = false;
            modelSub.unsubscribe();
            for (var s : perItemSubs) s.unsubscribe();
            perItemSubs.clear();
        });
    }

    /// Records a single edit, either appending to the active batch or emitting immediately.
    private void record(ListChange<T> change) {
        if (batchDepth > 0) {
            if (change instanceof ListChange.Reset<T> || batchCollapsedToReset) {
                batchCollapsedToReset = true;
                pendingChanges.clear();
                return;
            }
            pendingChanges.add(change);
            int collapseLimit = Math.max(MAX_BATCH_OPS, items.size() / 4);
            if (pendingChanges.size() > collapseLimit) {
                batchCollapsedToReset = true;
                pendingChanges.clear();
            }
            return;
        }
        long fromRev = revision;
        long toRev = ++revision;
        latestSnapshot = List.copyOf(items);
        delta.set(new ListDelta<>(fromRev, toRev, List.of(change), latestSnapshot));
    }
}
