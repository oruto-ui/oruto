package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.InertiaModifier;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollGeometry;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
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
        this.snapPolicyX = snapPolicyX;
        this.snapPolicyY = snapPolicyY;
        this.inertiaModifierX = inertiaModifierX;
        this.inertiaModifierY = inertiaModifierY;
        this.geometryObservers = geometryObservers;
    }

    /// Creates a vertical scroll view fitting its child to the viewport width.
    public static ScrollView vertical(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, true, false,
                null, null, null, null, List.of());
    }

    /// Creates a vertical scroll view attached to {@code controller}.
    public static ScrollView vertical(ScrollController controller, WidgetSpec child) {
        return vertical(child).verticalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a horizontal scroll view fitting its child to the viewport height.
    public static ScrollView horizontal(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, false, true,
                null, null, null, null, List.of());
    }

    /// Creates a horizontal scroll view attached to {@code controller}.
    public static ScrollView horizontal(ScrollController controller, WidgetSpec child) {
        return horizontal(child).horizontalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a two-axis scroll view without axis fitting.
    public static ScrollView both(WidgetSpec child) {
        return new ScrollView(WidgetModifiers.EMPTY, child, null, null, false, false,
                null, null, null, null, List.of());
    }

    @Override
    protected ScrollView withModifiers(WidgetModifiers next) {
        return new ScrollView(next, child, horizontalController, verticalController, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy binding a horizontal {@link ScrollController}.
    public ScrollView horizontalController(@Nullable ScrollController controller) {
        return new ScrollView(modifiers, child, controller, verticalController, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public ScrollView verticalController(@Nullable ScrollController controller) {
        return new ScrollView(modifiers, child, horizontalController, controller, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy controlling fit-width behavior.
    public ScrollView fitWidth(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, enabled, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy controlling fit-height behavior.
    public ScrollView fitHeight(boolean enabled) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, enabled,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the horizontal snap policy.
    public ScrollView snapPolicyX(@Nullable ScrollSnapPolicy policy) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                policy, snapPolicyY, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the vertical snap policy.
    public ScrollView snapPolicyY(@Nullable ScrollSnapPolicy policy) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                snapPolicyX, policy, inertiaModifierX, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the horizontal inertia modifier.
    public ScrollView inertiaModifierX(@Nullable InertiaModifier modifier) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, modifier, inertiaModifierY, geometryObservers);
    }

    /// Returns a copy setting the vertical inertia modifier.
    public ScrollView inertiaModifierY(@Nullable InertiaModifier modifier) {
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, modifier, geometryObservers);
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <T> ScrollView onScrollGeometryChange(Function<ScrollGeometry, T> transform,
                                                     BiConsumer<T, T> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        return new ScrollView(modifiers, child, horizontalController, verticalController, fitWidth, fitHeight,
                snapPolicyX, snapPolicyY, inertiaModifierX, inertiaModifierY, List.copyOf(next));
    }

    @Override
    protected Widget createWidget() {
        var view = ScrollViewWidget.of(child.materialize());
        if (horizontalController != null) view.horizontalController(horizontalController);
        if (verticalController != null) view.verticalController(verticalController);
        if (fitWidth != null) view.fitWidth(fitWidth);
        if (fitHeight != null) view.fitHeight(fitHeight);
        if (snapPolicyX != null) view.snapPolicyX(snapPolicyX);
        if (snapPolicyY != null) view.snapPolicyY(snapPolicyY);
        if (inertiaModifierX != null) view.inertiaModifierX(inertiaModifierX);
        if (inertiaModifierY != null) view.inertiaModifierY(inertiaModifierY);
        for (var observer : geometryObservers) observer.attach(view);
        return view;
    }
}
