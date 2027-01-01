package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link CarouselWidget}.
@NotNullByDefault
public final class Carousel<T> extends AbstractWidgetSpec<Carousel<T>> {
    /// Reactive item list signal.
    private final ReadableSignal<List<T>> items;
    /// Stable identity key extractor.
    private final Function<? super T, ?> keyOf;
    /// Item widget builder receiving live item and keyline reveal info signals.
    private final BiFunction<ReadableSignal<T>, ReadableSignal<CarouselItemInfo>, ? extends WidgetSpec> itemBuilder;
    /// Optional formal single-owner controller.
    private final @Nullable CarouselController controller;
    /// Keyline strategy.
    private final CarouselStrategy strategy;
    /// Main axis orientation.
    private final CarouselOrientation orientation;
    /// Preferred focal item extent in dp.
    private final float preferredItemExtent;
    /// Inter-item spacing in dp.
    private final float itemSpacing;
    /// Explicit corner radius override (`-1f` = MD3 default).
    private final float itemCornerRadius;
    /// Optional snap enablement override.
    private final @Nullable Boolean snapEnabled;
    /// Preferred viewport height in dp for horizontal carousels.
    private final float viewportHeight;

    private Carousel(
            WidgetModifiers modifiers,
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableSignal<CarouselItemInfo>, ? extends WidgetSpec> itemBuilder,
            @Nullable CarouselController controller,
            CarouselStrategy strategy,
            CarouselOrientation orientation,
            float preferredItemExtent,
            float itemSpacing,
            float itemCornerRadius,
            @Nullable Boolean snapEnabled,
            float viewportHeight) {
        super(modifiers);
        this.items = Objects.requireNonNull(items, "items");
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.itemBuilder = Objects.requireNonNull(itemBuilder, "itemBuilder");
        this.controller = controller;
        this.strategy = Objects.requireNonNull(strategy, "strategy");
        this.orientation = Objects.requireNonNull(orientation, "orientation");
        this.preferredItemExtent = preferredItemExtent;
        this.itemSpacing = itemSpacing;
        this.itemCornerRadius = itemCornerRadius;
        this.snapEnabled = snapEnabled;
        this.viewportHeight = viewportHeight;
    }

    /// Creates a virtualized MD3 carousel spec driven by reactive {@code items}.
    public static <T> Carousel<T> of(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableSignal<CarouselItemInfo>, ? extends WidgetSpec> itemBuilder) {
        return new Carousel<>(WidgetModifiers.EMPTY, items, keyOf, itemBuilder,
                null, CarouselStrategy.MULTI_BROWSE, CarouselOrientation.HORIZONTAL,
                220f, 8f, -1f, null, 220f);
    }

    /// Convenience factory for small static showcases.
    public static Carousel<WidgetSpec> of(List<WidgetSpec> staticItems) {
        var indexed = new java.util.IdentityHashMap<WidgetSpec, Integer>();
        for (int i = 0; i < staticItems.size(); i++) indexed.put(staticItems.get(i), i);
        return of(Signal.of(List.copyOf(staticItems)),
                spec -> indexed.getOrDefault(spec, System.identityHashCode(spec)),
                (specSig, _) -> specSig.peek());
    }

    /// Returns a copy binding a formal {@link CarouselController}.
    public Carousel<T> controller(@Nullable CarouselController value) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, value, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy selecting the MD3 keyline strategy.
    public Carousel<T> strategy(CarouselStrategy value) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller,
                Objects.requireNonNull(value, "value"), orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy selecting horizontal or vertical orientation.
    public Carousel<T> orientation(CarouselOrientation value) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy,
                Objects.requireNonNull(value, "value"),
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy setting the preferred focal item extent in dp.
    public Carousel<T> preferredItemExtent(float dp) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                dp, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy setting inter-item spacing in dp.
    public Carousel<T> itemSpacing(float dp) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, dp, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy overriding the rounded clip corner radius (`< 0f` uses MD3 default).
    public Carousel<T> itemCornerRadius(float dp) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, dp, snapEnabled, viewportHeight);
    }

    /// Returns a copy enabling or disabling keyline snapping after drag or wheel scrolling.
    public Carousel<T> snapEnabled(boolean value) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, value, viewportHeight);
    }

    /// Returns a copy setting preferred height in dp for horizontal carousels.
    public Carousel<T> viewportHeight(float dp) {
        return new Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, dp);
    }

    @Override
    protected Carousel<T> withModifiers(WidgetModifiers next) {
        return new Carousel<>(next, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    @Override
    protected Widget createWidget() {
        var w = new CarouselWidget<T>(items, keyOf,
                (itemSig, infoSig) -> itemBuilder.apply(itemSig, infoSig).materialize())
                .controller(controller)
                .strategy(strategy)
                .orientation(orientation)
                .preferredItemExtent(preferredItemExtent)
                .itemSpacing(itemSpacing)
                .itemCornerRadius(itemCornerRadius)
                .viewportHeight(viewportHeight);
        if (snapEnabled != null) w.snapEnabled(snapEnabled);
        return w;
    }
}
