package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.data.ListChange;
import org.glavo.oruto.core.data.ListDelta;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/// Keyed variable-length rows. The source publishes immutable snapshots and the builder
/// receives live inputs for each business key while its slot remains in the cache window.
@NotNullByDefault
public final class SliverList<T> extends Sliver {
    /// Source of immutable documents.
    private final ReadableSignal<List<T>> items;
    /// Optional incremental delta source enabling O(k log N) tail appends and targeted updates.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Revision last applied from {@link #deltaSource}, or -1 before the first sync.
    private long lastAppliedRevision = -1L;
    /// Stable business identity within this section.
    private final Function<? super T, ?> keyExtractor;
    /// Keyed row lifetimes.
    private final SliverSlots<T> slots;
    /// Logical length before first measurement.
    private final float estimate;
    /// Last indexed source identity.
    private @Nullable @Unmodifiable List<T> indexed;
    /// Stable random access for the current layout.
    private @Unmodifiable List<T> values = List.of();
    /// Cumulative measured and estimated lengths.
    private VariableExtentIndex extents = VariableExtentIndex.EMPTY;
    /// Optional item stop alignment.
    private ScrollSnapAlign align = ScrollSnapAlign.NONE;

    /// Requires unique keys and a finite positive length estimate.
    public static <T> SliverList<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                       float estimatedItemExtent) {
        return new SliverList<>(items, null, keyExtractor, itemBuilder, estimatedItemExtent);
    }

    /// Creates a keyed list backed by an incremental {@link ListDeltaSource}.
    public static <T> SliverList<T> of(ListDeltaSource<T> source, Function<? super T, ?> keyExtractor,
                                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                       float estimatedItemExtent) {
        Objects.requireNonNull(source, "source");
        @SuppressWarnings("unchecked")
        var listSignal = (ReadableSignal<List<T>>) (ReadableSignal<?>) source.itemsSignal();
        return new SliverList<>(listSignal, source, keyExtractor, itemBuilder, estimatedItemExtent);
    }

    /// Binds source and builder independently of a viewport lifetime.
    private SliverList(ReadableSignal<List<T>> items, @Nullable ListDeltaSource<T> deltaSource,
                       Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder, float estimate) {
        if (!Float.isFinite(estimate) || estimate <= 0) throw new IllegalArgumentException("Invalid estimated extent");
        this.items = Objects.requireNonNull(items);
        this.deltaSource = deltaSource;
        this.keyExtractor = Objects.requireNonNull(keyExtractor);
        slots = new SliverSlots<>(builder);
        this.estimate = estimate;
    }

    /// Assigns a stable section identity before attachment.
    @Override public SliverList<T> key(Object value) {
        super.key(value);
        return this;
    }

    /// Chooses automatic item stops when the viewport has no explicit policy.
    public SliverList<T> snapAlign(ScrollSnapAlign value) {
        Objects.requireNonNull(value);
        markNeedsLayout();
        align = value;
        return this;
    }

    /// Number of items in the reconciled snapshot.
    public int itemCount() { return extents.size(); }

    /// Current extent estimates and measured lengths.
    public VariableExtentIndex extents() { return extents; }

    /// Realized root at this document index, or null outside the mounted window.
    public @Nullable Widget realizedItem(int index) {
        if (index < 0 || index >= itemCount()) return null;
        return slots.widget(extents.keyAt(index));
    }

    /// Subscribes the viewport to source replacement or incremental deltas.
    @Override protected void watchSources() {
        if (deltaSource != null) {
            deltaSource.deltaSignal().get();
        } else {
            items.get();
        }
    }

    /// Preserves measured lengths by key and updates both retained inputs atomically.
    @Override protected void reconcile(SliverHost host) {
        if (deltaSource != null) {
            ListDelta<T> delta = deltaSource.deltaSignal().peek();
            if (delta.toRevision() == lastAppliedRevision && indexed != null) return;
            @Unmodifiable List<T> next = delta.snapshot();
            if (lastAppliedRevision >= 0 && delta.fromRevision() == lastAppliedRevision && !delta.isReset()
                    && tryApplyDelta(host, delta, next)) {
                lastAppliedRevision = delta.toRevision();
                return;
            }
            @Unmodifiable List<T> copied = List.copyOf(next);
            extents = VariableExtentIndex.rebuild(copied, keyExtractor, estimate, extents);
            indexed = copied;
            values = copied;
            lastAppliedRevision = delta.toRevision();
            slots.refresh(host, values, extents::indexOf);
            return;
        }
        @Unmodifiable List<T> source = items.peek();
        if (source == indexed) return;
        @Unmodifiable List<T> next = List.copyOf(source);
        extents = VariableExtentIndex.rebuild(next, keyExtractor, estimate, extents);
        indexed = source;
        values = next;
        slots.refresh(host, values, extents::indexOf);
    }

    /// Applies an incremental {@link ListDelta} in place when keys stay valid and unique.
    private boolean tryApplyDelta(SliverHost host, ListDelta<T> delta, @Unmodifiable List<T> nextValues) {
        if (delta.changes().isEmpty()) return false;
        int simSize = extents.size();
        boolean updatesOnly = true;
        boolean tailOnly = true;
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    updatesOnly = false;
                    if (ins.index() != simSize) tailOnly = false;
                    if (ins.index() > simSize) return false;
                    simSize += ins.items().size();
                }
                case ListChange.Removed<T> rem -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (rem.index() + rem.count() > simSize) return false;
                    simSize -= rem.count();
                }
                case ListChange.Moved<T> mov -> {
                    updatesOnly = false;
                    tailOnly = false;
                    if (mov.fromIndex() + mov.count() > simSize || mov.toIndex() + mov.count() > simSize) return false;
                }
                case ListChange.Replaced<T> rep -> {
                    tailOnly = false;
                    if (rep.index() + rep.items().size() > simSize) return false;
                }
                case ListChange.Updated<T> upd -> {
                    tailOnly = false;
                    if (upd.index() + upd.count() > simSize) return false;
                }
                default -> {
                    return false;
                }
            }
        }
        if (simSize != nextValues.size()) return false;
        if (updatesOnly) {
            values = nextValues;
            indexed = nextValues;
            org.glavo.oruto.base.reactive.Signal.batch(() -> {
                for (var change : delta.changes()) {
                    if (change instanceof ListChange.Replaced<T> rep) {
                        for (int i = 0; i < rep.items().size(); i++) {
                            int idx = rep.index() + i;
                            Object k = keyExtractor.apply(values.get(idx));
                            @Nullable var row = slots.active.get(k);
                            if (row != null) host.updateRow(row.binding(), values.get(idx), idx);
                        }
                    } else if (change instanceof ListChange.Updated<T> upd) {
                        for (int i = 0; i < upd.count(); i++) {
                            int idx = upd.index() + i;
                            Object k = keyExtractor.apply(values.get(idx));
                            @Nullable var row = slots.active.get(k);
                            if (row != null) host.updateRow(row.binding(), values.get(idx), idx);
                        }
                    }
                }
            });
            return true;
        }
        if (tailOnly) {
            VariableExtentIndex updated = extents;
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Inserted<T> ins) {
                    for (T item : ins.items()) {
                        Object id = Objects.requireNonNull(keyExtractor.apply(item));
                        if (updated.indexOf(id) != null) return false;
                    }
                }
            }
            for (var change : delta.changes()) {
                if (change instanceof ListChange.Inserted<T> ins) {
                    for (T item : ins.items()) {
                        updated = updated.append(Objects.requireNonNull(keyExtractor.apply(item)), estimate);
                    }
                }
            }
            extents = updated;
            values = nextValues;
            indexed = nextValues;
            return true;
        }
        var seen = new HashMap<Object, Boolean>();
        for (var change : delta.changes()) {
            if (change instanceof ListChange.Replaced<T>) return false;
            if (change instanceof ListChange.Inserted<T> ins) {
                for (T item : ins.items()) {
                    Object id = Objects.requireNonNull(keyExtractor.apply(item));
                    if (extents.indexOf(id) != null || seen.put(id, Boolean.TRUE) != null) return false;
                }
            }
        }
        VariableExtentIndex updated = extents;
        for (var change : delta.changes()) {
            switch (change) {
                case ListChange.Inserted<T> ins -> {
                    int n = ins.items().size();
                    var newKeys = new ArrayList<Object>(n);
                    var newExtents = new float[n];
                    for (int i = 0; i < n; i++) {
                        newKeys.add(Objects.requireNonNull(keyExtractor.apply(ins.items().get(i))));
                        newExtents[i] = estimate;
                    }
                    updated = updated.insertAt(ins.index(), newKeys, newExtents);
                }
                case ListChange.Removed<T> rem -> updated = updated.removeRange(rem.index(), rem.count());
                case ListChange.Moved<T> mov -> updated = updated.moveRange(mov.fromIndex(), mov.toIndex(), mov.count());
                case ListChange.Updated<T> ignored -> {}
                default -> { return false; }
            }
        }
        extents = updated;
        values = nextValues;
        indexed = nextValues;
        slots.refresh(host, values, extents::indexOf);
        return true;
    }

    /// Row bindings and axis-specific measurements belong to one mount.
    @Override protected void onUnmount() {
        slots.active.clear();
        values = List.of();
        indexed = null;
        lastAppliedRevision = -1L;
        extents = VariableExtentIndex.EMPTY;
    }

    /// Full logical section length.
    @Override protected double estimatedExtent() { return extents.totalExtent(); }

    /// First item beyond the half-open realization window.
    private int end(SliverConstraints constraints, int start) {
        if (constraints.remainingCacheExtent() == 0) return start;
        return Math.min(itemCount(), extents.indexAt(Math.nextDown(constraints.cacheEnd())) + 1);
    }

    /// Visits visible and trailing rows first, then leading overscan in reverse order.
    @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
        int start = extents.indexAt(constraints.cacheStart());
        int end = end(constraints, start);
        int visStart = Math.clamp(extents.indexAt(constraints.scrollOffset()), start, end);
        double visBottom = constraints.scrollOffset() + constraints.remainingPaintExtent();
        int visEnd = constraints.remainingPaintExtent() == 0 ? visStart
                : Math.clamp(Math.min(itemCount(), extents.indexAt(Math.nextDown(visBottom)) + 1), visStart, end);
        return slots.collect(host, values, extents::keyAt, start, end, visStart, visEnd, visStart, budget, sink);
    }

    /// Updates the common index with each final main-axis length.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        for (var row : slots.active.values()) {
            var size = cx.layout(row.widget(), constraints, false);
            extents.setMeasuredExtent(row.binding().index().peek(),
                    axis == ScrollAxis.VERTICAL ? size.height() : size.width());
        }
    }

    /// Subtracts the origin in double precision before narrowing any slot coordinate.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        for (var row : slots.active.values()) {
            float relative = (float) (start + extents.top(row.binding().index().peek()) - origin);
            if (axis == ScrollAxis.VERTICAL) cx.place(row.widget(), 0, relative);
            else cx.place(row.widget(), relative, 0);
        }
    }

    /// Detects holes, shifted windows and rows that left the cache after measurement.
    @Override protected boolean needsContinuation(SliverConstraints constraints) {
        int start = extents.indexAt(constraints.cacheStart());
        int end = end(constraints, start);
        return slots.needsContinuation(start, end, extents::keyAt);
    }

    /// Detects missing rows strictly within {@code constraints}, ignoring retained prefetch slots outside it.
    @Override protected boolean hasMissingIn(SliverConstraints constraints) {
        int start = extents.indexAt(constraints.cacheStart());
        int end = end(constraints, start);
        return slots.hasMissing(start, end, extents::keyAt);
    }

    /// Captures the first intersecting row by business key.
    @Override protected @Nullable SliverAnchor captureAnchor(double localOffset) {
        int index = extents.indexAt(localOffset);
        if (index == itemCount()) return null;
        return new SliverAnchor(key(), extents.keyAt(index), localOffset - extents.top(index));
    }

    /// Restores the same intra-row coordinate across insertions and measurement changes.
    @Override protected double resolveAnchorOffset(Object itemKey, double intraItemOffsetDp) {
        @Nullable Integer index = extents.indexOf(itemKey);
        return index == null ? Double.NaN : extents.top(index) + intraItemOffsetDp;
    }

    /// Supplies stops in absolute document coordinates, including clipped edge items.
    @Override protected double findSnapStop(double reference, int direction, float viewportExtent,
                                            double start, double maxScroll) {
        if (align == ScrollSnapAlign.NONE || extents.isEmpty()) return Double.NaN;
        double fraction = switch (align) {
            case CENTER -> 0.5;
            case END -> 1;
            default -> 0;
        };
        return extents.findSnapStop(start + reference, direction, fraction, viewportExtent, maxScroll, start);
    }
}
