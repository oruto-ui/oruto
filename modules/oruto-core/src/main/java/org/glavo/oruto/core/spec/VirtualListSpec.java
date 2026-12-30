package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.data.ListDeltaSource;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.glavo.oruto.core.widgets.VirtualList;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualList}.
@NotNullByDefault
public final class VirtualListSpec<T> extends AbstractWidgetSpec<VirtualListSpec<T>> {
    /// Geometry observer entry attached on materialization.
    @NotNullByDefault
    private record GeometryObserver<U>(Function<ScrollMetrics, U> transform, BiConsumer<U, U> onChange) {
        void attach(VirtualList<?> list) {
            list.onScrollGeometryChange(transform, onChange);
        }
    }

    /// Default estimated row extent.
    public static final float DEFAULT_ITEM_EXTENT = 40f;

    /// Reactive item source.
    private final ReadableSignal<List<T>> items;
    /// Stable business key extractor.
    private final Function<? super T, ?> keyOf;
    /// Row builder returning a reusable {@link WidgetSpec}.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder;
    /// Estimated item extent along the vertical axis.
    private final float estimatedItemExtent;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController controller;
    /// Registered geometry observers.
    private final @Unmodifiable List<GeometryObserver<?>> geometryObservers;

    /// Full immutable constructor.
    private VirtualListSpec(
            WidgetModifiers modifiers,
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder,
            float estimatedItemExtent,
            @Nullable ScrollController controller,
            @Unmodifiable List<GeometryObserver<?>> geometryObservers
    ) {
        super(modifiers);
        this.items = Objects.requireNonNull(items, "items");
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.estimatedItemExtent = estimatedItemExtent;
        this.controller = controller;
        this.geometryObservers = geometryObservers;
    }

    /// Creates a virtual list spec from an item snapshot builder.
    public static <T> VirtualListSpec<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            Function<? super T, ? extends WidgetSpec> itemBuilder) {
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return new VirtualListSpec<>(WidgetModifiers.EMPTY, items, keyOf,
                (sig, _) -> itemBuilder.apply(sig.peek()), DEFAULT_ITEM_EXTENT, null, List.of());
    }

    /// Creates a virtual list spec receiving live item and index signals per row slot.
    public static <T> VirtualListSpec<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        return new VirtualListSpec<>(WidgetModifiers.EMPTY, items, keyOf, itemBuilder,
                DEFAULT_ITEM_EXTENT, null, List.of());
    }

    /// Creates a virtual list spec backed by a {@link ListDeltaSource}.
    public static <T> VirtualListSpec<T> of(ListDeltaSource<T> source,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        return new VirtualListSpec<>(WidgetModifiers.EMPTY,
                Objects.requireNonNull(source, "source").itemsSignal().map(s -> s),
                keyOf, itemBuilder, DEFAULT_ITEM_EXTENT, null, List.of());
    }

    @Override
    protected VirtualListSpec<T> withModifiers(WidgetModifiers next) {
        return new VirtualListSpec<>(next, items, keyOf, builder, estimatedItemExtent, controller, geometryObservers);
    }

    /// Returns a copy with updated estimated row height.
    public VirtualListSpec<T> estimatedItemExtent(float extent) {
        return new VirtualListSpec<>(modifiers, items, keyOf, builder, extent, controller, geometryObservers);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public VirtualListSpec<T> controller(@Nullable ScrollController controller) {
        return new VirtualListSpec<>(modifiers, items, keyOf, builder, estimatedItemExtent, controller, geometryObservers);
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <U> VirtualListSpec<T> onScrollGeometryChange(Function<ScrollMetrics, U> transform,
                                                         BiConsumer<U, U> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        return new VirtualListSpec<>(modifiers, items, keyOf, builder, estimatedItemExtent, controller, List.copyOf(next));
    }

    @Override
    protected Widget createWidget() {
        var list = VirtualList.of(items, keyOf,
                (sig, idx) -> builder.apply(sig, idx).materialize(), estimatedItemExtent);
        if (controller != null) list.controller(controller);
        for (var observer : geometryObservers) observer.attach(list);
        return list;
    }
}
