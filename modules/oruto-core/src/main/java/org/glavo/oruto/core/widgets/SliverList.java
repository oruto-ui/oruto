package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget.RowBinding;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.scroll.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/// Keyed variable-length rows. The source publishes immutable snapshots and the builder
/// receives live inputs for each business key while its slot remains in the cache window.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SliverList<T> extends Sliver {
    /// Inputs and widget retained together across document edits.
    @NotNullByDefault
    private record Row<T>(RowBinding<T> binding, Widget widget) {}

    /// Source of immutable documents.
    private final ReadableSignal<List<T>> items;
    /// Stable business identity within this section.
    private final Function<? super T, ?> keyExtractor;
    /// Creates a widget for each new slot.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder;
    /// Logical length before first measurement.
    private final float estimate;
    /// Last indexed source identity.
    private @Nullable @Unmodifiable List<T> indexed;
    /// Stable random access for the current layout.
    private @Unmodifiable List<T> values = List.of();
    /// Cumulative measured and estimated lengths.
    private VariableExtentIndex extents = VariableExtentIndex.EMPTY;
    /// Mounted rows in document order.
    private Map<Object, Row<T>> active = new LinkedHashMap<>();
    /// Optional item stop alignment.
    private ScrollSnapAlign align = ScrollSnapAlign.NONE;

    /// Requires unique keys and a finite positive length estimate.
    public static <T> SliverList<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> itemBuilder,
                                       float estimatedItemExtent) {
        return new SliverList<>(items, keyExtractor, itemBuilder, estimatedItemExtent);
    }

    /// Binds source and builder independently of a viewport lifetime.
    private SliverList(ReadableSignal<List<T>> items, Function<? super T, ?> keyExtractor,
                       BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder, float estimate) {
        if (!Float.isFinite(estimate) || estimate <= 0) throw new IllegalArgumentException("Invalid estimated extent");
        this.items = Objects.requireNonNull(items);
        this.keyExtractor = Objects.requireNonNull(keyExtractor);
        this.builder = Objects.requireNonNull(builder);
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
        @Nullable var row = active.get(extents.keyAt(index));
        return row == null ? null : row.widget();
    }

    /// Subscribes the viewport to source replacement.
    @Override protected void watchSources() { items.get(); }

    /// Preserves measured lengths by key and updates both retained inputs atomically.
    @Override protected void reconcile(SliverHost host) {
        @Unmodifiable List<T> source = items.peek();
        if (source == indexed) return;
        @Unmodifiable List<T> next = List.copyOf(source);
        extents = VariableExtentIndex.rebuild(next, keyExtractor, estimate, extents);
        indexed = source;
        values = next;
        Signal.batch(() -> {
            for (var entry : active.entrySet()) {
                @Nullable Integer index = extents.indexOf(entry.getKey());
                if (index != null) host.updateRow(entry.getValue().binding(), values.get(index), index);
            }
        });
    }

    /// Row bindings and axis-specific measurements belong to one mount.
    @Override protected void onUnmount() {
        active.clear();
        values = List.of();
        indexed = null;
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
        int pivot = Math.clamp(extents.indexAt(constraints.scrollOffset()), start, end);
        var next = new LinkedHashMap<Object, Row<T>>();
        for (int n = 0; n < end - start; n++) {
            boolean leading = n >= end - pivot;
            int index = leading ? end - 1 - n : pivot + n;
            Object key = extents.keyAt(index);
            @Nullable var row = active.get(key);
            if (row == null) {
                if (budget == 0) continue;
                var binding = host.bindRow(values.get(index), index);
                row = new Row<>(binding, Objects.requireNonNull(builder.apply(binding.value(), binding.index())));
                budget--;
            }
            if (leading) next.putFirst(key, row);
            else next.putLast(key, row);
        }
        active = next;
        for (var row : active.values()) sink.add(row.widget());
        return budget;
    }

    /// Updates the common index with each final main-axis length.
    @Override protected void measureRealized(LayoutContext cx, BoxConstraints constraints, ScrollAxis axis) {
        for (var row : active.values()) {
            var size = cx.layout(row.widget(), constraints, false);
            extents.setMeasuredExtent(row.binding().index().peek(),
                    axis == ScrollAxis.VERTICAL ? size.height() : size.width());
        }
    }

    /// Subtracts the origin in double precision before narrowing any slot coordinate.
    @Override protected void placeRealized(LayoutContext cx, SliverConstraints constraints, SliverGeometry geometry,
                                           double start, double origin, ScrollAxis axis) {
        for (var row : active.values()) {
            float relative = (float) (start + extents.top(row.binding().index().peek()) - origin);
            if (axis == ScrollAxis.VERTICAL) cx.place(row.widget(), 0, relative);
            else cx.place(row.widget(), relative, 0);
        }
    }

    /// Detects holes, shifted windows and rows that left the cache after measurement.
    @Override protected boolean needsContinuation(SliverConstraints constraints) {
        int start = extents.indexAt(constraints.cacheStart());
        int end = end(constraints, start);
        if (active.size() != end - start) return true;
        for (int i = start; i < end; i++) if (!active.containsKey(extents.keyAt(i))) return true;
        return false;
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
