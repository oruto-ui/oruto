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
import org.glavo.oruto.core.scroll.VirtualPrefetchPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link VirtualListWidget}.
@NotNullByDefault
public final class VirtualList<T> extends AbstractWidgetSpec<VirtualList<T>> {
    /// Geometry observer entry attached on materialization.
    @NotNullByDefault
    private record GeometryObserver<U>(Function<ScrollMetrics, U> transform, BiConsumer<U, U> onChange) {
        /// Registers the observer on the materialized widget.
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
    /// Optional directional idle prefetch policy.
    private final @Nullable VirtualPrefetchPolicy prefetchPolicy;
    /// Optional key persisting {@link ScrollAnchor} in the enclosing saveable state registry.
    private final @Nullable String saveableKey;
    /// Registered geometry observers.
    private final @Unmodifiable List<GeometryObserver<?>> geometryObservers;

    /// Collects the settings for a single specification.
    @NotNullByDefault
    private static final class Builder<T> {
        /// Common widget modifiers.
        WidgetModifiers modifiers = WidgetModifiers.EMPTY;
        /// Reactive item source.
        final ReadableSignal<List<T>> items;
        /// Optional incremental delta source enabling targeted extent and row updates.
        final @Nullable ListDeltaSource<T> deltaSource;
        /// Stable business key extractor.
        final Function<? super T, ?> keyOf;
        /// Row builder returning a reusable {@link WidgetSpec}.
        final BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder;
        /// Estimated item extent along the vertical axis.
        float estimatedItemExtent = DEFAULT_ITEM_EXTENT;
        /// Minimum item extent for variable-height rows.
        float minItemExtent = DEFAULT_ITEM_EXTENT;
        /// Maximum item extent for variable-height rows.
        float maxItemExtent = DEFAULT_ITEM_EXTENT;
        /// Overscan pixel buffer beyond viewport bounds.
        int overscan;
        /// Anchor gravity controlling whether content pins to start or end.
        AnchorGravity anchorGravity = AnchorGravity.START;
        /// Optional vertical scroll controller.
        @Nullable ScrollController controller;
        /// Optional scrollbar visibility policy.
        @Nullable ScrollBarPolicy scrollBarPolicy;
        /// Optional item snap alignment.
        @Nullable ScrollSnapAlign snapAlign;
        /// Optional single-stop snap restriction.
        @Nullable Boolean scrollOne;
        /// Optional custom snap policy.
        @Nullable ScrollSnapPolicy snapPolicy;
        /// Optional scroll behavior override.
        @Nullable ScrollBehavior behavior;
        /// Optional directional idle prefetch policy.
        @Nullable VirtualPrefetchPolicy prefetchPolicy;
        /// Optional key persisting {@link ScrollAnchor} in the enclosing saveable state registry.
        @Nullable String saveableKey;
        /// Registered geometry observers.
        @Unmodifiable List<GeometryObserver<?>> geometryObservers = List.of();

        /// Sets the content shared by all copies.
        Builder(ReadableSignal<List<T>> items, @Nullable ListDeltaSource<T> deltaSource,
                Function<? super T, ?> keyOf,
                BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> builder) {
            this.items = Objects.requireNonNull(items, "items");
            this.deltaSource = deltaSource;
            this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
            this.builder = Objects.requireNonNull(builder, "builder");
        }

        /// Returns an immutable snapshot.
        VirtualList<T> build() {
            return new VirtualList<>(this);
        }
    }

    /// Captures the settings for this specification.
    private VirtualList(Builder<T> b) {
        super(b.modifiers);
        this.items = b.items;
        this.deltaSource = b.deltaSource;
        this.keyOf = b.keyOf;
        this.builder = b.builder;
        this.estimatedItemExtent = b.estimatedItemExtent;
        this.minItemExtent = b.minItemExtent;
        this.maxItemExtent = b.maxItemExtent;
        this.overscan = b.overscan;
        this.anchorGravity = b.anchorGravity;
        this.controller = b.controller;
        this.scrollBarPolicy = b.scrollBarPolicy;
        this.snapAlign = b.snapAlign;
        this.scrollOne = b.scrollOne;
        this.snapPolicy = b.snapPolicy;
        this.behavior = b.behavior;
        this.prefetchPolicy = b.prefetchPolicy;
        this.saveableKey = b.saveableKey;
        this.geometryObservers = b.geometryObservers;
    }

    /// Returns a mutable copy of this specification.
    private Builder<T> toBuilder() {
        var b = new Builder<>(items, deltaSource, keyOf, builder);
        b.modifiers = modifiers;
        b.estimatedItemExtent = estimatedItemExtent;
        b.minItemExtent = minItemExtent;
        b.maxItemExtent = maxItemExtent;
        b.overscan = overscan;
        b.anchorGravity = anchorGravity;
        b.controller = controller;
        b.scrollBarPolicy = scrollBarPolicy;
        b.snapAlign = snapAlign;
        b.scrollOne = scrollOne;
        b.snapPolicy = snapPolicy;
        b.behavior = behavior;
        b.prefetchPolicy = prefetchPolicy;
        b.saveableKey = saveableKey;
        b.geometryObservers = geometryObservers;
        return b;
    }

    /// Creates a virtual list spec from an item snapshot builder.
    public static <T> VirtualList<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            Function<? super T, ? extends WidgetSpec> itemBuilder) {
        Objects.requireNonNull(itemBuilder, "itemBuilder");
        return of(items, keyOf, (sig, _) -> itemBuilder.apply(sig.peek()));
    }

    /// Creates a virtual list spec receiving live item and index signals per row slot.
    public static <T> VirtualList<T> of(ReadableSignal<List<T>> items,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        return new Builder<>(items, null, keyOf, itemBuilder).build();
    }

    /// Creates a virtual list spec backed by a {@link ListDeltaSource}.
    public static <T> VirtualList<T> of(ListDeltaSource<T> source,
                                            Function<? super T, ?> keyOf,
                                            BiFunction<ReadableSignal<T>, ReadableIntSignal, ? extends WidgetSpec> itemBuilder) {
        Objects.requireNonNull(source, "source");
        return new Builder<>(source.itemsSignal(), source, keyOf, itemBuilder).build();
    }

    /// Returns a copy with updated widget modifiers.
    @Override
    protected VirtualList<T> withModifiers(WidgetModifiers next) {
        var b = toBuilder();
        b.modifiers = next;
        return b.build();
    }

    /// Returns a copy with updated estimated row height.
    public VirtualList<T> estimatedItemExtent(float extent) {
        var b = toBuilder();
        b.estimatedItemExtent = extent;
        b.minItemExtent = extent;
        b.maxItemExtent = extent;
        return b.build();
    }

    /// Returns a copy configuring variable row extent bounds and overscan buffer.
    public VirtualList<T> extentRange(float minExtent, float maxExtent) {
        var b = toBuilder();
        b.minItemExtent = minExtent;
        b.maxItemExtent = maxExtent;
        return b.build();
    }

    /// Returns a copy setting the overscan buffer in logical units.
    public VirtualList<T> overscan(int overscan) {
        var b = toBuilder();
        b.overscan = overscan;
        return b.build();
    }

    /// Returns a copy setting the scroll anchor gravity.
    public VirtualList<T> anchorGravity(AnchorGravity gravity) {
        var b = toBuilder();
        b.anchorGravity = Objects.requireNonNull(gravity, "anchorGravity");
        return b.build();
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public VirtualList<T> controller(@Nullable ScrollController controller) {
        var b = toBuilder();
        b.controller = controller;
        return b.build();
    }

    /// Returns a copy setting scrollbar visibility policy.
    public VirtualList<T> scrollBarPolicy(ScrollBarPolicy policy) {
        var b = toBuilder();
        b.scrollBarPolicy = Objects.requireNonNull(policy, "policy");
        return b.build();
    }

    /// Returns a copy configuring item snap alignment.
    public VirtualList<T> snapAlign(ScrollSnapAlign align) {
        var b = toBuilder();
        b.snapAlign = Objects.requireNonNull(align, "align");
        return b.build();
    }

    /// Returns a copy limiting each gesture to at most one snap stop.
    public VirtualList<T> scrollOne(boolean enabled) {
        var b = toBuilder();
        b.scrollOne = enabled;
        return b.build();
    }

    /// Returns a copy overriding automatic stop selection.
    public VirtualList<T> snapPolicy(@Nullable ScrollSnapPolicy policy) {
        var b = toBuilder();
        b.snapPolicy = policy;
        return b.build();
    }

    /// Returns a copy replacing scroll input and physics behavior.
    public VirtualList<T> behavior(ScrollBehavior behavior) {
        var b = toBuilder();
        b.behavior = Objects.requireNonNull(behavior, "behavior");
        return b.build();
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

    /// Returns a copy configuring direction-aware idle prefetching.
    public VirtualList<T> prefetchPolicy(VirtualPrefetchPolicy policy) {
        var b = toBuilder();
        b.prefetchPolicy = Objects.requireNonNull(policy, "policy");
        return b.build();
    }

    /// Returns a copy saving and restoring {@link ScrollAnchor} under {@code key}.
    public VirtualList<T> saveableKey(@Nullable String key) {
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        var b = toBuilder();
        b.saveableKey = key;
        return b.build();
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <U> VirtualList<T> onScrollGeometryChange(Function<ScrollMetrics, U> transform,
                                                         BiConsumer<U, U> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        var b = toBuilder();
        b.geometryObservers = List.copyOf(next);
        return b.build();
    }

    /// Creates a new widget with the configured settings.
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
        if (prefetchPolicy != null) list.prefetchPolicy(prefetchPolicy);
        if (saveableKey != null) list.saveableKey(saveableKey);
        for (var observer : geometryObservers) observer.attach(list);
        return list;
    }
}
