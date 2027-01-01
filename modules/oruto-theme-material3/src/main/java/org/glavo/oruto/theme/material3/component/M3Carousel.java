package org.glavo.oruto.theme.material3.component;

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
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.CarouselItemInfo;
import org.glavo.oruto.widgets.CarouselOrientation;
import org.glavo.oruto.widgets.CarouselStrategy;
import org.glavo.oruto.widgets.CarouselWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thin Material Design 3 preset factory delegating to {@link CarouselWidget} with MD3
/// `extraLarge` corner radii and spatial spring motion defaults.
@NotNullByDefault
public final class M3Carousel<T> extends AbstractWidgetSpec<M3Carousel<T>> {
    /// Reactive item list signal.
    private final ReadableSignal<List<T>> items;
    /// Stable identity key extractor.
    private final Function<? super T, ?> keyOf;
    /// Item widget builder receiving live item and keyline reveal info signals.
    private final BiFunction<ReadableSignal<T>, ReadableSignal<M3CarouselItemInfo>, ? extends WidgetSpec> itemBuilder;
    /// Optional formal single-owner controller.
    private final @Nullable M3CarouselController controller;
    /// Keyline strategy.
    private final M3CarouselStrategy strategy;
    /// Main axis orientation.
    private final M3CarouselOrientation orientation;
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

    private M3Carousel(
            WidgetModifiers modifiers,
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableSignal<M3CarouselItemInfo>, ? extends WidgetSpec> itemBuilder,
            @Nullable M3CarouselController controller,
            M3CarouselStrategy strategy,
            M3CarouselOrientation orientation,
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
    public static <T> M3Carousel<T> of(
            ReadableSignal<List<T>> items,
            Function<? super T, ?> keyOf,
            BiFunction<ReadableSignal<T>, ReadableSignal<M3CarouselItemInfo>, ? extends WidgetSpec> itemBuilder) {
        return new M3Carousel<>(WidgetModifiers.EMPTY, items, keyOf, itemBuilder,
                null, M3CarouselStrategy.MULTI_BROWSE, M3CarouselOrientation.HORIZONTAL,
                220f, 8f, -1f, null, 220f);
    }

    /// Convenience factory for small static showcases.
    public static M3Carousel<WidgetSpec> of(List<WidgetSpec> staticItems) {
        var indexed = new java.util.IdentityHashMap<WidgetSpec, Integer>();
        for (int i = 0; i < staticItems.size(); i++) indexed.put(staticItems.get(i), i);
        return of(Signal.of(List.copyOf(staticItems)),
                spec -> indexed.getOrDefault(spec, System.identityHashCode(spec)),
                (specSig, _) -> specSig.peek());
    }

    /// Returns a copy binding a formal {@link M3CarouselController}.
    public M3Carousel<T> controller(@Nullable M3CarouselController value) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, value, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy selecting the MD3 keyline strategy.
    public M3Carousel<T> strategy(M3CarouselStrategy value) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller,
                Objects.requireNonNull(value, "value"), orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy selecting horizontal or vertical orientation.
    public M3Carousel<T> orientation(M3CarouselOrientation value) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy,
                Objects.requireNonNull(value, "value"),
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy setting the preferred focal item extent in dp.
    public M3Carousel<T> preferredItemExtent(float dp) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                dp, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy setting inter-item spacing in dp.
    public M3Carousel<T> itemSpacing(float dp) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, dp, itemCornerRadius, snapEnabled, viewportHeight);
    }

    /// Returns a copy overriding the rounded clip corner radius (`< 0f` uses MD3 default).
    public M3Carousel<T> itemCornerRadius(float dp) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, dp, snapEnabled, viewportHeight);
    }

    /// Returns a copy enabling or disabling keyline snapping after drag or wheel scrolling.
    public M3Carousel<T> snapEnabled(boolean value) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, value, viewportHeight);
    }

    /// Returns a copy setting preferred height in dp for horizontal carousels.
    public M3Carousel<T> viewportHeight(float dp) {
        return new M3Carousel<>(modifiers, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, dp);
    }

    @Override
    protected M3Carousel<T> withModifiers(WidgetModifiers next) {
        return new M3Carousel<>(next, items, keyOf, itemBuilder, controller, strategy, orientation,
                preferredItemExtent, itemSpacing, itemCornerRadius, snapEnabled, viewportHeight);
    }

    private static CarouselStrategy mapStrategy(M3CarouselStrategy s) {
        return switch (s) {
            case MULTI_BROWSE -> CarouselStrategy.MULTI_BROWSE;
            case HERO -> CarouselStrategy.HERO;
            case CENTER_ALIGNED_HERO -> CarouselStrategy.CENTER_ALIGNED_HERO;
            case UNCONTAINED -> CarouselStrategy.UNCONTAINED;
            case FULL_SCREEN -> CarouselStrategy.FULL_SCREEN;
        };
    }

    private static CarouselOrientation mapOrientation(M3CarouselOrientation o) {
        return switch (o) {
            case HORIZONTAL -> CarouselOrientation.HORIZONTAL;
            case VERTICAL -> CarouselOrientation.VERTICAL;
        };
    }

    private static M3CarouselItemInfo mapInfo(CarouselItemInfo i) {
        return new M3CarouselItemInfo(i.index(), i.currentExtent(), i.minExtent(), i.maxExtent(),
                i.revealFraction(), i.focal());
    }

    @Override
    protected Widget createWidget() {
        var widget = new CarouselWidget<>(items, keyOf,
                (itemSig, infoSig) -> itemBuilder.apply(itemSig, infoSig.map(M3Carousel::mapInfo)).materialize())
                .controller(controller != null ? controller.asCarouselController() : null)
                .strategy(mapStrategy(strategy))
                .orientation(mapOrientation(orientation))
                .preferredItemExtent(preferredItemExtent)
                .itemSpacing(itemSpacing)
                .itemCornerRadius(itemCornerRadius)
                .viewportHeight(viewportHeight)
                .defaultCornerRadiusResolver(env -> Material3Tokens.from(env).shapes().extraLarge())
                .reducedMotionPredicate(env -> Material3Tokens.from(env).motion() == Material3MotionScheme.REDUCED)
                .snapSpringSpec(Material3MotionScheme.STANDARD.defaultSpatial());
        if (snapEnabled != null) widget.snapEnabled(snapEnabled);
        return widget;
    }
}
