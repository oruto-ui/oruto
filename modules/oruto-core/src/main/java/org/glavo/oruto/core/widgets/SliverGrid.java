package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/// Keyed fixed-pitch cells in row-major order. Sources publish immutable snapshots.
@NotNullByDefault
public final class SliverGrid<T> extends Sliver {
    /// Source of immutable documents.
    private final ReadableSignal<List<T>> items;
    /// Stable business identity within this section.
    private final Function<? super T, ?> keyExtractor;
    /// Cell and track sizing policy.
    private final FixedGridLayout layout;
    /// Last resolved geometry, refreshed before restoring reading anchors.
    private FixedGridLayout.Resolved resolved;
    /// Keyed cell lifetimes.
    private final SliverSlots<T> slots;
    /// Last indexed source identity.
    private @Nullable @Unmodifiable List<T> indexed;
    /// Stable random access for the current layout.
    private @Unmodifiable List<T> values = List.of();
    /// Business identities in document order.
    private @Unmodifiable List<Object> keys = List.of();
    /// Current item indices by business key.
    private @Unmodifiable Map<Object, Integer> positions = Map.of();
    /// Optional alignment of row stops.
    private ScrollSnapAlign align = ScrollSnapAlign.NONE;

    /// Creates a grid with the supplied cell geometry.
    public static <T> SliverGrid<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                      BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                      FixedGridLayout layout) {
        return new SliverGrid<>(items, keyExtractor, itemBuilder, layout);
    }

    /// Creates a grid with a fixed number of tracks and no gaps.
    public static <T> SliverGrid<T> count(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                         BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                         int crossAxisCount, float mainAxisExtent) {
        return of(items, keyExtractor, itemBuilder, FixedGridLayout.fixedCount(crossAxisCount, mainAxisExtent, 0, 0));
    }

    /// Adapts the track count to a maximum cross-axis cell size.
    public static <T> SliverGrid<T> extent(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                          BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                          float maxCrossAxisExtent, float mainAxisExtent) {
        return of(items, keyExtractor, itemBuilder,
                FixedGridLayout.maxCrossAxisExtent(maxCrossAxisExtent, mainAxisExtent, 0, 0));
    }

    /// Binds the source and layout independently of any viewport.
    private SliverGrid(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder,
                       FixedGridLayout layout) {
        this.items = Objects.requireNonNull(items);
        this.keyExtractor = Objects.requireNonNull(keyExtractor);
        slots = new SliverSlots<>(builder);
        this.layout = Objects.requireNonNull(layout);
        resolved = layout.resolve(0);
    }

    /// Assigns a stable section identity before attachment.
    @Override public SliverGrid<T> key(Object value) {
        super.key(value);
        return this;
    }

    /// Chooses automatic item stops when the viewport has no explicit policy.
    public SliverGrid<T> snapAlign(ScrollSnapAlign value) {
        Objects.requireNonNull(value);
        markNeedsLayout();
        align = value;
        return this;
    }

    /// Number of cells in the reconciled snapshot.
    public int itemCount() { return keys.size(); }

    /// Track count at the last resolved viewport size.
    public int columnCount() { return resolved.columns(); }

    /// Realized cell root, or null outside the cache window.
    public @Nullable Widget realizedItem(int index) {
        return index < 0 || index >= itemCount() ? null : slots.widget(keys.get(index));
    }

    /// Subscribes to immutable document snapshots.
    @Override protected void watchSources() { items.get(); }

    /// Validates keys before publishing a new snapshot to retained cells.
    @Override protected void reconcile(SliverHost host) {
        @Unmodifiable List<T> source = items.peek();
        if (source == indexed) return;
        @Unmodifiable List<T> next = List.copyOf(source);
        var order = new ArrayList<Object>(next.size());
        var byKey = HashMap.<Object, Integer>newHashMap(next.size());
        for (var value : next) {
            Object key = Objects.requireNonNull(keyExtractor.apply(value));
            if (byKey.put(key, order.size()) != null) throw new IllegalArgumentException("Duplicate business key");
            order.add(key);
        }
        keys = List.copyOf(order);
        positions = Map.copyOf(byKey);
        indexed = source;
        values = next;
        slots.refresh(host, values, positions::get);
    }

    /// Releases the indexed snapshot and all private bindings.
    @Override protected void onUnmount() {
        slots.active.clear();
        indexed = null;
        values = List.of();
        positions = Map.of();
        keys = List.of();
    }

    /// Resolves reflow before the viewport restores its old leading key.
    @Override protected void prepareLayout(float cross, ScrollAxis axis) { resolved = layout.resolve(cross, axis); }

    /// Total length including partial rows but excluding trailing spacing.
    @Override protected double estimatedExtent() { return resolved.totalMainExtent(itemCount()); }

    /// First item of a row, clipped to the trailing sentinel before narrowing.
    private int index(int row) { return (int) Math.min(itemCount(), (long) row * columnCount()); }

    /// First cell in the half-open realization window.
    private int first(SliverConstraints constraints) { return index(resolved.firstRow(constraints.cacheStart())); }

    /// Exclusive item limit, empty for a zero-length cache or a window inside a gap.
    private int end(SliverConstraints constraints, int start) {
        return constraints.remainingCacheExtent() == 0 ? start
                : Math.max(start, index(resolved.endRow(constraints.cacheEnd(), itemCount())));
    }

    /// Prioritizes visible tracks and publishes cell roots in document order.
    @Override protected int collectSlots(SliverHost host, SliverConstraints constraints, int budget, List<Widget> sink) {
        int start = first(constraints);
        int end = end(constraints, start);
        int visStart = Math.clamp(index(resolved.firstRow(constraints.scrollOffset())), start, end);
        int visEnd = constraints.remainingPaintExtent() == 0 ? visStart
                : Math.clamp(index(resolved.endRow(constraints.scrollOffset() + constraints.remainingPaintExtent(),
                        itemCount())), visStart, end);
        return slots.collect(host, values, keys::get, start, end, visStart, visEnd, visStart, budget, sink);
    }

    /// Measures each cell exactly once with tight physical dimensions.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        float cross = resolved.cellCrossExtent();
        float main = resolved.cellMainExtent();
        var tight = axis == ScrollAxis.VERTICAL ? BoxConstraints.tightFor(cross, main) : BoxConstraints.tightFor(main, cross);
        for (var cell : slots.active.values()) cx.layout(cell.widget(), tight, false);
    }

    /// Preserves subpixel precision at large document coordinates.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        for (var cell : slots.active.values()) {
            int i = cell.binding().index().peek();
            float main = (float) (start + resolved.mainOrigin(i) - origin);
            float cross = (float) resolved.crossOrigin(i);
            if (axis == ScrollAxis.VERTICAL) cx.place(cell.widget(), cross, main);
            else cx.place(cell.widget(), main, cross);
        }
    }

    /// Requests another layout for missing or obsolete cells.
    @Override protected boolean needsContinuation(SliverConstraints constraints) {
        int start = first(constraints);
        return slots.needsContinuation(start, end(constraints, start), keys::get);
    }

    /// Detects missing cells strictly within {@code constraints}, ignoring retained prefetch slots outside it.
    @Override protected boolean hasMissingIn(SliverConstraints constraints) {
        int start = first(constraints);
        return slots.hasMissing(start, end(constraints, start), keys::get);
    }

    /// Includes a preceding gap as negative travel relative to the next row.
    @Override protected @Nullable SliverAnchor captureAnchor(double localOffset) {
        int i = index(resolved.firstRow(localOffset));
        return i == itemCount() ? null : new SliverAnchor(key(), keys.get(i), localOffset - resolved.mainOrigin(i));
    }

    /// Restores the same cell after the track count changes.
    @Override protected double resolveAnchorOffset(Object itemKey, double intra) {
        @Nullable Integer i = positions.get(itemKey);
        return i == null ? Double.NaN : resolved.mainOrigin(i) + intra;
    }

    /// Supplies stops in absolute document coordinates, including clipped edge items.
    @Override protected double findSnapStop(double reference, int direction, float viewportExtent,
                                            double start, double maxScroll) {
        if (align == ScrollSnapAlign.NONE || keys.isEmpty()) return Double.NaN;
        double fraction = switch (align) {
            case CENTER -> 0.5;
            case END -> 1;
            default -> 0;
        };
        return resolved.findSnapStop(reference, direction, fraction, viewportExtent, itemCount(), start, maxScroll);
    }
}
