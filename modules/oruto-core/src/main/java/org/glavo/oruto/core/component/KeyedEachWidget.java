package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reconciles a non-virtual collection by unique, non-null business keys.
@NotNullByDefault
public final class KeyedEachWidget<T> extends Widget {
    /// Item and index handles are stable for the entire life of a key.
    @NotNullByDefault
    private record Row<T>(Signal<T> item, IntSignal index, Widget widget) {}

    /// Immutable list snapshots supplied by the application.
    private final ReadableSignal<List<T>> items;
    /// Stable business identity.
    private final Function<? super T, ?> key;
    /// Invoked only for newly introduced keys.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSource> builder;
    /// Retained rows in document order.
    private Map<Object, Row<T>> rows = new LinkedHashMap<>();

    /// Captures the list binding and factories.
    private KeyedEachWidget(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                      BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSource> builder) {
        this.items = Objects.requireNonNull(items);
        this.key = Objects.requireNonNull(key);
        this.builder = Objects.requireNonNull(builder);
    }

    /// Supplies live item and index handles to each builder.
    public static <T> KeyedEachWidget<T> of(ReadableSignal<List<T>> items, Function<? super T, ?> key,
                                      BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSource> builder) {
        return new KeyedEachWidget<>(items, key, builder);
    }

    /// Detects source replacement without running builders during propagation.
    @Override
    void attach() {
        mountScope().effect(() -> {
            items.get();
            host().structure(this);
        });
    }

    /// Stages additions first, then updates retained bindings as one coherent batch.
    @Override
    void reconcile() {
        var list = items.peek();
        var next = new LinkedHashMap<Object, Row<T>>();
        var nodes = new ArrayList<Widget>(list.size());
        int index = 0;
        for (T item : list) {
            Object id = Objects.requireNonNull(key.apply(item));
            if (next.containsKey(id)) throw new IllegalArgumentException("Duplicate business key");
            @Nullable Row<T> row = rows.get(id);
            if (row == null) {
                var value = Signal.of(item);
                var position = Signal.ofInt(index);
                row = new Row<>(value, position, host().initialize(() -> builder.apply(value, position).materialize()));
            }
            next.put(id, row);
            nodes.add(row.widget());
            index++;
        }
        host().replace(this, List.copyOf(nodes));
        Signal.batch(() -> {
            int i = 0;
            var values = list.iterator();
            for (var entry : next.entrySet()) {
                T value = values.next();
                var row = entry.getValue();
                if (rows.containsKey(entry.getKey())) host().update(row.item(), value, row.index(), i);
                i++;
            }
        });
        rows = next;
    }

    /// Drops all key ownership on unmount.
    @Override
    void detach() {
        rows.clear();
        clearGenerated();
    }
}
