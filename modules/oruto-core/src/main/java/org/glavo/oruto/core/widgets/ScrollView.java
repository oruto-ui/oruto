package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.InertiaModifier;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollGeometry;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ScrollViewWidget}.
@NotNullByDefault
public final class ScrollView extends AbstractWidgetSpec<ScrollView> {
    /// Scroll geometry listener entry applied on materialization.
    @NotNullByDefault
    private record GeometryObserver<T>(Function<ScrollGeometry, T> transform, BiConsumer<T, T> onChange) {
        void attach(ScrollViewWidget view) {
            view.onScrollGeometryChange(transform, onChange);
        }
    }

    /// Child content specification.
    private final WidgetSpec child;
    /// Optional horizontal scroll controller.
    private final @Nullable ScrollController horizontalController;
    /// Optional vertical scroll controller.
    private final @Nullable ScrollController verticalController;
    /// Optional fit-width constraint flag.
    private final @Nullable Boolean fitWidth;
    /// Optional fit-height constraint flag.
    private final @Nullable Boolean fitHeight;
    /// Optional scroll behavior override.
    private final @Nullable ScrollBehavior behavior;
    /// Optional scroll physics override (applied after {@link #behavior} when set).
    private final @Nullable ScrollPhysics physics;
    /// Optional scrollbar visibility policy.
    private final @Nullable ScrollBarPolicy scrollBarPolicy;
    /// Optional scroll chaining toggle.
    private final @Nullable Boolean scrollChaining;
    /// Optional touch drag toggle.
    private final @Nullable Boolean touchDragEnabled;
    /// Optional pointer drag toggle.
    private final @Nullable Boolean pointerDragEnabled;
    /// Optional single-item scroll snap flag.
    private final @Nullable Boolean scrollOne;
    /// Optional horizontal snap alignment.
    private final @Nullable ScrollSnapAlign snapAlignX;
    /// Optional vertical snap alignment.
    private final @Nullable ScrollSnapAlign snapAlignY;
    /// Optional horizontal snap interval.
    private final @Nullable Float snapIntervalX;
    /// Optional vertical snap interval.
    private final @Nullable Float snapIntervalY;
    /// Optional horizontal snap policy.
    private final @Nullable ScrollSnapPolicy snapPolicyX;
    /// Optional vertical snap policy.
    private final @Nullable ScrollSnapPolicy snapPolicyY;
    /// Optional horizontal inertia modifier.
    private final @Nullable InertiaModifier inertiaModifierX;
    /// Optional vertical inertia modifier.
    private final @Nullable InertiaModifier inertiaModifierY;
    /// Registered deduplicated geometry observers.
    private final @Unmodifiable List<GeometryObserver<?>> geometryObservers;

    /// Full immutable constructor.
    private ScrollView(
            WidgetModifiers modifiers,
            WidgetSpec child,
            @Nullable ScrollController horizontalController,
            @Nullable ScrollController verticalController,
            @Nullable Boolean fitWidth,
            @Nullable Boolean fitHeight,
            @Nullable ScrollBehavior behavior,
            @Nullable ScrollPhysics physics,
            @Nullable ScrollBarPolicy scrollBarPolicy,
            @Nullable Boolean scrollChaining,
            @Nullable Boolean touchDragEnabled,
            @Nullable Boolean pointerDragEnabled,
            @Nullable Boolean scrollOne,
            @Nullable ScrollSnapAlign snapAlignX,
            @Nullable ScrollSnapAlign snapAlignY,
            @Nullable Float snapIntervalX,
            @Nullable Float snapIntervalY,
            @Nullable ScrollSnapPolicy snapPolicyX,
            @Nullable ScrollSnapPolicy snapPolicyY,
            @Nullable InertiaModifier inertiaModifierX,
            @Nullable InertiaModifier inertiaModifierY,
            @Unmodifiable List<GeometryObserver<?>> geometryObservers
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.horizontalController = horizontalController;
        this.verticalController = verticalController;
        this.fitWidth = fitWidth;
        this.fitHeight = fitHeight;
        this.behavior = behavior;
        this.physics = physics;
        this.scrollBarPolicy = scrollBarPolicy;
        this.scrollChaining = scrollChaining;
        this.touchDragEnabled = touchDragEnabled;
        this.pointerDragEnabled = pointerDragEnabled;
        this.scrollOne = scrollOne;
        this.snapAlignX = snapAlignX;
        this.snapAlignY = snapAlignY;
        this.snapIntervalX = snapIntervalX;
        this.snapIntervalY = snapIntervalY;
        this.snapPolicyX = snapPolicyX;
        this.snapPolicyY = snapPolicyY;
        this.inertiaModifierX = inertiaModifierX;
        this.inertiaModifierY = inertiaModifierY;
        this.geometryObservers = geometryObservers;
    }

    /// Creates a vertical scroll view fitting its child to the viewport width.
    public static ScrollView vertical(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, true, false,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, List.of());
    }

    /// Creates a vertical scroll view attached to {@code controller}.
    public static ScrollView vertical(ScrollController controller, WidgetSpec child) {
        return vertical(child).verticalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a horizontal scroll view fitting its child to the viewport height.
    public static ScrollView horizontal(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, false, true,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, List.of());
    }

    /// Creates a horizontal scroll view attached to {@code controller}.
    public static ScrollView horizontal(ScrollController controller, WidgetSpec child) {
        return horizontal(child).horizontalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a two-axis scroll view without axis fitting.
    public static ScrollView both(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, false, false,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, List.of());
    }

    /// Creates a two-axis scroll view attached to horizontal and vertical controllers.
    public static ScrollView both(ScrollController horizontal, ScrollController vertical, WidgetSpec child) {
        return both(child)
                .horizontalController(Objects.requireNonNull(horizontal, "horizontal"))
                .verticalController(Objects.requireNonNull(vertical, "vertical"));
    }

    @Override
    protected ScrollView withModifiers(WidgetModifiers next) {
        return new ScrollView(next, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy binding a horizontal {@link ScrollController}.
    public ScrollView horizontalController(@Nullable ScrollController controller) {
        return new ScrollView(modifiers, child, controller, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public ScrollView verticalController(@Nullable ScrollController controller) {
        return new ScrollView(modifiers, child, horizontalController, controller, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy controlling fit-width behavior.
    public ScrollView fitWidth(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, enabled, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy controlling fit-height behavior.
    public ScrollView fitHeight(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, enabled,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting {@link ScrollBehavior}.
    public ScrollView behavior(ScrollBehavior value) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                Objects.requireNonNull(value, "behavior"), physics, scrollBarPolicy, scrollChaining,
                touchDragEnabled, pointerDragEnabled, scrollOne, snapAlignX, snapAlignY, snapIntervalX,
                snapIntervalY, snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting {@link ScrollPhysics}.
    public ScrollView physics(ScrollPhysics value) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, Objects.requireNonNull(value, "physics"), scrollBarPolicy, scrollChaining,
                touchDragEnabled, pointerDragEnabled, scrollOne, snapAlignX, snapAlignY, snapIntervalX,
                snapIntervalY, snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting {@link ScrollBarPolicy}.
    public ScrollView scrollBarPolicy(ScrollBarPolicy policy) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, Objects.requireNonNull(policy, "policy"), scrollChaining,
                touchDragEnabled, pointerDragEnabled, scrollOne, snapAlignX, snapAlignY, snapIntervalX,
                snapIntervalY, snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy toggling scroll chaining to parent viewports.
    public ScrollView scrollChaining(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, enabled, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy toggling touch drag scrolling.
    public ScrollView touchDragEnabled(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, enabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy toggling mouse/pointer drag scrolling.
    public ScrollView pointerDragEnabled(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, enabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy controlling single-step snapping.
    public ScrollView scrollOne(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                enabled, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting horizontal snap alignment.
    public ScrollView snapAlignX(ScrollSnapAlign align) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, Objects.requireNonNull(align, "align"), snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting vertical snap alignment.
    public ScrollView snapAlignY(ScrollSnapAlign align) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, Objects.requireNonNull(align, "align"), snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting horizontal snap interval.
    public ScrollView snapIntervalX(float interval) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, interval, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting vertical snap interval.
    public ScrollView snapIntervalY(float interval) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, interval,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the horizontal snap policy.
    public ScrollView snapPolicyX(@Nullable ScrollSnapPolicy policy) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                policy, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the vertical snap policy.
    public ScrollView snapPolicyY(@Nullable ScrollSnapPolicy policy) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, policy, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the horizontal inertia modifier.
    public ScrollView inertiaModifierX(@Nullable InertiaModifier modifier) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, modifier, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the vertical inertia modifier.
    public ScrollView inertiaModifierY(@Nullable InertiaModifier modifier) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, modifier, geometryObservers);
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <T> ScrollView onScrollGeometryChange(Function<ScrollGeometry, T> transform,
                                                 BiConsumer<T, T> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                behavior, physics, scrollBarPolicy, scrollChaining, touchDragEnabled, pointerDragEnabled,
                scrollOne, snapAlignX, snapAlignY, snapIntervalX, snapIntervalY,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, List.copyOf(next));
    }

    @Override
    protected Widget createWidget() {
        var view = ScrollViewWidget.of(child.materialize());
        if (horizontalController != null) view.horizontalController(horizontalController);
        if (verticalController != null) view.verticalController(verticalController);
        if (fitWidth != null) view.fitWidth(fitWidth);
        if (fitHeight != null) view.fitHeight(fitHeight);
        if (behavior != null) view.behavior(behavior);
        if (physics != null) view.physics(physics);
        if (scrollBarPolicy != null) view.scrollBarPolicy(scrollBarPolicy);
        if (scrollChaining != null) view.scrollChaining(scrollChaining);
        if (touchDragEnabled != null) view.touchDragEnabled(touchDragEnabled);
        if (pointerDragEnabled != null) view.pointerDragEnabled(pointerDragEnabled);
        if (scrollOne != null) view.scrollOne(scrollOne);
        if (snapAlignX != null) view.snapAlignX(snapAlignX);
        if (snapAlignY != null) view.snapAlignY(snapAlignY);
        if (snapIntervalX != null) view.snapIntervalX(snapIntervalX);
        if (snapIntervalY != null) view.snapIntervalY(snapIntervalY);
        if (snapPolicyX != null) view.snapPolicyX(snapPolicyX);
        if (snapPolicyY != null) view.snapPolicyY(snapPolicyY);
        if (inertiaModifierX != null) view.inertiaModifierX(inertiaModifierX);
        if (inertiaModifierY != null) view.inertiaModifierY(inertiaModifierY);
        for (var observer : geometryObservers) observer.attach(view);
        return view;
    }
}
