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

    /// Checks the exact window after a measurement or offset correction.
    boolean needsContinuation(int start, int end, IntFunction<Object> keyAt) {
        if (active.size() != end - start) return true;
        for (int i = start; i < end; i++) if (!active.containsKey(keyAt.apply(i))) return true;
        return false;
    }
}
