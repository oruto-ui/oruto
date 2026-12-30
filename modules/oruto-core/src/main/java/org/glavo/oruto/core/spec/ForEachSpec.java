package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.KeyedEach;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for keyed non-virtual {@link KeyedEach} lists.
@NotNullByDefault
public final class ForEachSpec<T, K> extends AbstractWidgetSpec<ForEachSpec<T, K>> {
    /// Reactive list source.
    private final ReadableSignal<List<T>> items;
    /// Stable business key extractor.
    private final Function<? super T, ? extends K> keyOf;
    /// Item builder receiving live item and index signals.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder;

    /// Constructs a keyed list specification.
    private ForEachSpec(WidgetModifiers modifiers, ReadableSignal<List<T>> items,
                        Function<? super T, ? extends K> keyOf,
                        BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder) {
        super(modifiers);
        this.items = Objects.requireNonNull(items, "items");
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.builder = Objects.requireNonNull(builder, "builder");
    }

    /// Creates a keyed list spec passing live item and index handles to {@code builder}.
    public static <T, K> ForEachSpec<T, K> of(ReadableSignal<List<T>> items,
                                              Function<? super T, ? extends K> keyOf,
                                              BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder) {
        return new ForEachSpec<>(WidgetModifiers.EMPTY, items, keyOf, builder);
    }

    /// Creates a keyed list spec passing each item's value snapshot to {@code builder}.
    public static <T, K> ForEachSpec<T, K> of(ReadableSignal<List<T>> items,
                                              Function<? super T, ? extends K> keyOf,
                                              Function<? super T, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(builder, "builder");
        return new ForEachSpec<>(WidgetModifiers.EMPTY, items, keyOf, (sig, _) -> builder.apply(sig.peek()));
    }

    @Override
    protected ForEachSpec<T, K> withModifiers(WidgetModifiers next) {
        return new ForEachSpec<>(next, items, keyOf, builder);
    }

    @Override
    protected Widget createWidget() {
        return KeyedEach.of(items, keyOf, builder);
    }
}
