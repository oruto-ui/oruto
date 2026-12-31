package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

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
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollMetrics;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualListWidget}.
@NotNullByDefault
public final class VirtualList<T> extends AbstractWidgetSpec<VirtualList<T>> {
    /// Geometry observer entry attached on materialization.
    @NotNullByDefault
    private record GeometryObserver<U>(Function<ScrollMetrics, U> transform, BiConsumer<U, U> onChange) {
        void attach(VirtualListWidget<?> list) {
            list.onScrollGeometryChange(transform, onChange);
        }
    }

    /// Default estimated row extent.
    public static final float DEFAULT_ITEM_EXTENT = 40f;

    /// Default realization budget per commit.
    private static final int DEFAULT_MAX_REALIZATIONS = 32;

    /// Reactive item source.
    private final ReadableSignal<List<T>> items;
    /// Optional incremental delta source enabling targeted extent and row updates.
    private final @Nullable ListDeltaSource<T> deltaSource;
    /// Stable business key extractor.
    private final Function<? super T, ?> keyOf;
    /// Row builder returning a reusable {@link WidgetSpec}.
    private final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder;
    /// Estimated item extent along the vertical axis.
    private final float estimatedItemExtent;
    /// Minimum item extent for variable-height rows.
    private final float minItemExtent;
    /// Maximum item extent for variable-height rows.
    private final float maxItemExtent;
    /// Overscan pixel buffer beyond viewport bounds.
    private final int overscan;
    /// Anchor gravity controlling whether content pins to start or end.
    private final AnchorGravity anchorGravity;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController controller;
    /// Optional scrollbar visibility policy.
    private final @Nullable ScrollBarPolicy scrollBarPolicy;
    /// Optional item snap alignment.
    private final @Nullable ScrollSnapAlign snapAlign;
    /// Optional single-stop snap restriction.
    private final @Nullable Boolean scrollOne;
    /// Optional custom snap policy.
    private final @Nullable ScrollSnapPolicy snapPolicy;
    /// Optional scroll behavior override.
    private final @Nullable ScrollBehavior behavior;
    /// Registered geometry observers.
    private final @Unmodifiable List<GeometryObserver<?>> geometryObservers;

    /// Full immutable constructor.
    private VirtualList(
            WidgetModifiers modifiers,
            ReadableSignal<List<T>> items,
            @Nullable ListDeltaSource<T> deltaSource,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder,
            float estimatedItemExtent,
            float minItemExtent,
            float maxItemExtent,
            int overscan,
            AnchorGravity anchorGravity,
            @Nullable ScrollController controller,
            @Nullable ScrollBarPolicy scrollBarPolicy,
            @Nullable ScrollSnapAlign snapAlign,
            @Nullable Boolean scrollOne,
            @Nullable ScrollSnapPolicy snapPolicy,
            @Nullable ScrollBehavior behavior,
            @Unmodifiable List<GeometryObserver<?>> geometryObservers
    ) {
        super(modifiers);
        this.items = Objects.requireNonNull(items, "items");
        this.deltaSource = deltaSource;
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.estimatedItemExtent = estimatedItemExtent;
        this.minItemExtent = minItemExtent;
        this.maxItemExtent = maxItemExtent;
        this.overscan = overscan;
        this.anchorGravity = Objects.requireNonNull(anchorGravity, "anchorGravity");
        this.controller = controller;
        this.scrollBarPolicy = scrollBarPolicy;
        this.snapAlign = snapAlign;
        this.scrollOne = scrollOne;
        this.snapPolicy = snapPolicy;
        this.behavior = behavior;
        this.geometryObservers = geometryObservers;
    }

    /// Creates a virtual list spec from an item snapshot builder.
    public static <T> VirtualList<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            Function<? super T, ? extends WidgetSpec> itemBuilder) {
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return new VirtualList<>(WidgetModifiers.EMPTY, items, null, keyOf,
                (sig, _) -> itemBuilder.apply(sig.peek()), DEFAULT_ITEM_EXTENT,
                DEFAULT_ITEM_EXTENT, DEFAULT_ITEM_EXTENT, 0, AnchorGravity.START, null,
                null, null, null, null, null, List.of());
    }

    /// Creates a virtual list spec receiving live item and index signals per row slot.
    public static <T> VirtualList<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        return new VirtualList<>(WidgetModifiers.EMPTY, items, null, keyOf, itemBuilder,
                DEFAULT_ITEM_EXTENT, DEFAULT_ITEM_EXTENT, DEFAULT_ITEM_EXTENT, 0, AnchorGravity.START, null,
                null, null, null, null, null, List.of());
    }

    /// Creates a virtual list spec backed by a {@link ListDeltaSource}.
    public static <T> VirtualList<T> of(ListDeltaSource<T> source,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        Objects.requireNonNull(source, "source");
        return new VirtualList<>(WidgetModifiers.EMPTY, source.itemsSignal(), source,
                keyOf, itemBuilder, DEFAULT_ITEM_EXTENT,
                DEFAULT_ITEM_EXTENT, DEFAULT_ITEM_EXTENT, 0, AnchorGravity.START, null,
                null, null, null, null, null, List.of());
    }

    @Override
    protected VirtualList<T> withModifiers(WidgetModifiers next) {
        return new VirtualList<>(next, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy with updated estimated row height.
    public VirtualList<T> estimatedItemExtent(float extent) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, extent,
                extent, extent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy configuring variable row extent bounds and overscan buffer.
    public VirtualList<T> extentRange(float minExtent, float maxExtent) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minExtent, maxExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy setting the overscan buffer in logical units.
    public VirtualList<T> overscan(int overscan) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy setting the scroll anchor gravity.
    public VirtualList<T> anchorGravity(AnchorGravity gravity) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, gravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public VirtualList<T> controller(@Nullable ScrollController controller) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy setting scrollbar visibility policy.
    public VirtualList<T> scrollBarPolicy(ScrollBarPolicy policy) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                Objects.requireNonNull(policy, "policy"), snapAlign, scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy configuring item snap alignment.
    public VirtualList<T> snapAlign(ScrollSnapAlign align) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, Objects.requireNonNull(align, "align"), scrollOne, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy limiting each gesture to at most one snap stop.
    public VirtualList<T> scrollOne(boolean enabled) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, enabled, snapPolicy, behavior, geometryObservers);
    }

    /// Returns a copy overriding automatic stop selection.
    public VirtualList<T> snapPolicy(@Nullable ScrollSnapPolicy policy) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, policy, behavior, geometryObservers);
    }

    /// Returns a copy replacing scroll input and physics behavior.
    public VirtualList<T> behavior(ScrollBehavior behavior) {
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, Objects.requireNonNull(behavior, "behavior"),
                geometryObservers);
    }

    /// Returns a copy updating scroll boundary and coasting physics.
    public VirtualList<T> physics(ScrollPhysics physics) {
        var nextBehavior = (behavior == null ? ScrollBehavior.DEFAULT : behavior)
                .withPhysics(Objects.requireNonNull(physics, "physics"));
        return behavior(nextBehavior);
    }

    /// Returns a copy toggling scroll chaining to enclosing viewports.
    public VirtualList<T> scrollChaining(boolean enabled) {
        var nextBehavior = (behavior == null ? ScrollBehavior.DEFAULT : behavior).withScrollChaining(enabled);
        return behavior(nextBehavior);
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <U> VirtualList<T> onScrollGeometryChange(Function<ScrollMetrics, U> transform,
                                                         BiConsumer<U, U> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        return new VirtualList<>(modifiers, items, deltaSource, keyOf, builder, estimatedItemExtent,
                minItemExtent, maxItemExtent, overscan, anchorGravity, controller,
                scrollBarPolicy, snapAlign, scrollOne, snapPolicy, behavior, List.copyOf(next));
    }

    @Override
    protected Widget createWidget() {
        float overscanExtent = overscan > 0 ? overscan : estimatedItemExtent;
        BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends Widget> rowBuilder =
                (sig, idx) -> builder.apply(sig, idx).materialize();
        var list = deltaSource != null
                ? VirtualListWidget.of(deltaSource, keyOf, rowBuilder,
                        estimatedItemExtent, overscanExtent, DEFAULT_MAX_REALIZATIONS, anchorGravity)
                : new VirtualListWidget<>(items, keyOf, rowBuilder,
                        estimatedItemExtent, overscanExtent, DEFAULT_MAX_REALIZATIONS, anchorGravity);
        if (controller != null) list.controller(controller);
        if (scrollBarPolicy != null) list.scrollBarPolicy(scrollBarPolicy);
        if (snapAlign != null) list.snapAlign(snapAlign);
        if (scrollOne != null) list.scrollOne(scrollOne);
        if (snapPolicy != null) list.snapPolicy(snapPolicy);
        if (behavior != null) list.behavior(behavior);
        for (var observer : geometryObservers) observer.attach(list);
        return list;
    }
}
