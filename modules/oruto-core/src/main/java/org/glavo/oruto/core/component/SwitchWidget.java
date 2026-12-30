package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.ReadableSignal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Selects one lazy branch by value equality.
@NotNullByDefault
public final class SwitchWidget<K> extends Widget {
    /// Reactive branch key.
    private final ReadableSignal<K> selector;
    /// Generates only the selected branch.
    private final Function<? super K, ? extends WidgetSource> builder;
    /// Last successfully mounted key.
    private @Nullable K key;

    /// Captures the selection sources.
    private SwitchWidget(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSource> builder) {
        this.selector = Objects.requireNonNull(selector);
        this.builder = Objects.requireNonNull(builder);
    }

    /// Creates an exhaustive selector.
    public static <K> SwitchWidget<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSource> builder) {
        return new SwitchWidget<>(selector, builder);
    }

    /// Creates a keyed selector with an explicit default branch.
    public static <K> SwitchWidget<K> of(ReadableSignal<K> selector, Map<K, Supplier<? extends WidgetSource>> cases,
                                   Supplier<? extends WidgetSource> fallback) {
        var snapshot = Map.copyOf(cases);
        return of(selector, k -> snapshot.getOrDefault(k, fallback).get());
    }

    /// Marks the branch for structural evaluation.
    @Override
    void attach() {
        mountScope().effect(() -> {
            selector.get();
            host().structure(this);
        });
    }

    /// Changes the branch only when its key changes.
    @Override
    void reconcile() {
        K next = selector.peek();
        if (children.isEmpty() || !Objects.equals(key, next)) {
            var branch = host().initialize(() -> builder.apply(next).materialize());
            host().replace(this, List.of(branch));
            key = next;
        }
    }

    /// Releases the selection and its generated description.
    @Override
    void detach() {
        key = null;
        clearGenerated();
    }
}
