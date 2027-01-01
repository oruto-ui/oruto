package org.glavo.oruto.core.widgets;

import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget.RowBinding;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntFunction;

/// Keyed slot lifetime and shared visible-first realization for lists and grids.
@NotNullByDefault
final class SliverSlots<T> {
    /// Inputs and widget retained together across document edits.
    @NotNullByDefault
    record Row<T>(RowBinding<T> binding, Widget widget) {}

    /// Creates a widget for each new slot.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder;
    /// Mounted rows in document order.
    Map<Object, Row<T>> active = new LinkedHashMap<>();

    /// Binds the slot factory independently of any particular snapshot.
    SliverSlots(BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> builder) {
        this.builder = Objects.requireNonNull(builder);
    }

    /// Realized root for a business key.
    @Nullable Widget widget(Object key) {
        @Nullable var row = active.get(key);
        return row == null ? null : row.widget();
    }

    /// Rebinds retained cells atomically after a reorder or data replacement.
    void refresh(SliverHost host, @Unmodifiable List<T> values, Function<Object, @Nullable Integer> position) {
        Signal.batch(() -> {
            for (var entry : active.entrySet()) {
                @Nullable Integer index = position.apply(entry.getKey());
                if (index != null) host.updateRow(entry.getValue().binding(), values.get(index), index);
            }
        });
    }

    /// Spends the budget from the visible pivot forward, then fills leading overscan.
    int collect(SliverHost host, @Unmodifiable List<T> values, IntFunction<Object> keyAt,
                int start, int end, int pivot, int budget, List<Widget> sink) {
        return collect(host, values, keyAt, start, end, start, end, pivot, budget, sink);
    }

    /// Collects slots separating urgent visible rows ({@code [visStart, visEnd)}) from directional
    /// idle prefetch bands when {@link SliverViewportWidget#activePrefetchPass()} is active.
    int collect(SliverHost host, @Unmodifiable List<T> values, IntFunction<Object> keyAt,
                int start, int end, int visStart, int visEnd, int pivot, int budget, List<Widget> sink) {
        @Nullable var pass = host instanceof SliverViewportWidget vp ? vp.activePrefetchPass() : null;
        if (pass == null) {
            var next = new LinkedHashMap<Object, Row<T>>();
            for (int n = 0; n < end - start; n++) {
                boolean leading = n >= end - pivot;
                int index = leading ? end - 1 - n : pivot + n;
                Object key = keyAt.apply(index);
                @Nullable var row = active.get(key);
                if (row == null) {
                    if (budget == 0) continue;
                    var binding = host.bindRow(values.get(index), index);
                    var widget = builder.apply(binding.value(), binding.index());
                    row = new Row<>(binding, binding.realize(widget));
                    budget--;
                }
                if (leading) next.putFirst(key, row);
                else next.putLast(key, row);
            }
            active = next;
            for (var row : active.values()) sink.add(row.widget());
            return budget;
        }
        int clampedVisStart = Math.clamp(visStart, start, end);
        int clampedVisEnd = Math.clamp(visEnd, clampedVisStart, end);
        for (int i = clampedVisStart; i < clampedVisEnd; i++) {
            Object key = keyAt.apply(i);
            if (active.containsKey(key)) pass.prefetch.recordVisibleHit(key);
        }
        var additions = new LinkedHashMap<Object, Row<T>>();
        for (int i = clampedVisStart; i < clampedVisEnd; i++) {
            Object key = keyAt.apply(i);
            if (active.containsKey(key)) continue;
            if (budget == 0) {
                pass.visibleMissing = true;
                continue;
            }
            var binding = host.bindRow(values.get(i), i);
            var widget = builder.apply(binding.value(), binding.index());
            additions.put(key, new Row<>(binding, binding.realize(widget)));
            budget--;
        }
        if (pass.deferred && pass.remainingIdleBudget > 0) {
            if (pass.direction >= 0) {
                for (int i = clampedVisEnd; i < end && pass.remainingIdleBudget > 0; i++) {
                    tryPrefetch(host, pass, values, keyAt, i, additions);
                }
                for (int i = clampedVisStart - 1; i >= start && pass.remainingIdleBudget > 0; i--) {
                    tryPrefetch(host, pass, values, keyAt, i, additions);
                }
            } else {
                for (int i = clampedVisStart - 1; i >= start && pass.remainingIdleBudget > 0; i--) {
                    tryPrefetch(host, pass, values, keyAt, i, additions);
                }
                for (int i = clampedVisEnd; i < end && pass.remainingIdleBudget > 0; i++) {
                    tryPrefetch(host, pass, values, keyAt, i, additions);
                }
            }
        }
        var next = new LinkedHashMap<Object, Row<T>>();
        for (int i = start; i < end; i++) {
            Object key = keyAt.apply(i);
            @Nullable var row = active.get(key);
            if (row == null) row = additions.get(key);
            if (row != null) {
                next.putLast(key, row);
                pass.liveKeys.add(key);
            } else if (i < clampedVisStart || i >= clampedVisEnd) {
                pass.prefetchMissing = true;
            }
        }
        active = next;
        for (var row : active.values()) sink.add(row.widget());
        return budget;
    }

    /// Realizes a single off-screen prefetch slot when missing and decrements remaining idle budget.
    private void tryPrefetch(SliverHost host, SliverViewportWidget.PrefetchPass pass,
                             @Unmodifiable List<T> values, IntFunction<Object> keyAt,
                             int index, Map<Object, Row<T>> additions) {
        Object key = keyAt.apply(index);
        if (active.containsKey(key) || additions.containsKey(key)) return;
        var binding = host.bindRow(values.get(index), index);
        var widget = builder.apply(binding.value(), binding.index());
        additions.put(key, new Row<>(binding, binding.realize(widget)));
        pass.prefetch.markPrefetched(key);
        pass.remainingIdleBudget--;
        pass.prefetchedNow++;
    }

    /// Checks the exact window after a measurement or offset correction.
    boolean needsContinuation(int start, int end, IntFunction<Object> keyAt) {
        if (active.size() != end - start) return true;
        return hasMissing(start, end, keyAt);
    }

    /// Reports whether any index in {@code [start, end)} is missing from {@link #active},
    /// allowing additional prefetched slots outside the range.
    boolean hasMissing(int start, int end, IntFunction<Object> keyAt) {
        for (int i = start; i < end; i++) if (!active.containsKey(keyAt.apply(i))) return true;
        return false;
    }
}
