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
        /// Registers the observer on the materialized widget.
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
    /// Optional key persisting scroll offsets in the enclosing saveable state registry.
    private final @Nullable String saveableKey;
    /// Registered deduplicated geometry observers.
    private final @Unmodifiable List<GeometryObserver<?>> geometryObservers;

    /// Collects the settings for a single specification.
    @NotNullByDefault
    private static final class Builder {
        /// Common widget modifiers.
        WidgetModifiers modifiers = WidgetModifiers.EMPTY;
        /// Child content specification.
        final WidgetSpec child;
        /// Optional horizontal scroll controller.
        @Nullable ScrollController horizontalController;
        /// Optional vertical scroll controller.
        @Nullable ScrollController verticalController;
        /// Optional fit-width constraint flag.
        @Nullable Boolean fitWidth;
        /// Optional fit-height constraint flag.
        @Nullable Boolean fitHeight;
        /// Optional scroll behavior override.
        @Nullable ScrollBehavior behavior;
        /// Optional scroll physics override (applied after {@link #behavior} when set).
        @Nullable ScrollPhysics physics;
        /// Optional scrollbar visibility policy.
        @Nullable ScrollBarPolicy scrollBarPolicy;
        /// Optional scroll chaining toggle.
        @Nullable Boolean scrollChaining;
        /// Optional touch drag toggle.
        @Nullable Boolean touchDragEnabled;
        /// Optional pointer drag toggle.
        @Nullable Boolean pointerDragEnabled;
        /// Optional single-item scroll snap flag.
        @Nullable Boolean scrollOne;
        /// Optional horizontal snap alignment.
        @Nullable ScrollSnapAlign snapAlignX;
        /// Optional vertical snap alignment.
        @Nullable ScrollSnapAlign snapAlignY;
        /// Optional horizontal snap interval.
        @Nullable Float snapIntervalX;
        /// Optional vertical snap interval.
        @Nullable Float snapIntervalY;
        /// Optional horizontal snap policy.
        @Nullable ScrollSnapPolicy snapPolicyX;
        /// Optional vertical snap policy.
        @Nullable ScrollSnapPolicy snapPolicyY;
        /// Optional horizontal inertia modifier.
        @Nullable InertiaModifier inertiaModifierX;
        /// Optional vertical inertia modifier.
        @Nullable InertiaModifier inertiaModifierY;
        /// Optional key persisting scroll offsets in the enclosing saveable state registry.
        @Nullable String saveableKey;
        /// Registered deduplicated geometry observers.
        @Unmodifiable List<GeometryObserver<?>> geometryObservers = List.of();

        /// Sets the content shared by all copies.
        Builder(WidgetSpec child) {
            this.child = Objects.requireNonNull(child, "child");
        }

        /// Returns an immutable snapshot.
        ScrollView build() {
            return new ScrollView(this);
        }
    }

    /// Captures the settings for this specification.
    private ScrollView(Builder b) {
        super(b.modifiers);
        this.child = b.child;
        this.horizontalController = b.horizontalController;
        this.verticalController = b.verticalController;
        this.fitWidth = b.fitWidth;
        this.fitHeight = b.fitHeight;
        this.behavior = b.behavior;
        this.physics = b.physics;
        this.scrollBarPolicy = b.scrollBarPolicy;
        this.scrollChaining = b.scrollChaining;
        this.touchDragEnabled = b.touchDragEnabled;
        this.pointerDragEnabled = b.pointerDragEnabled;
        this.scrollOne = b.scrollOne;
        this.snapAlignX = b.snapAlignX;
        this.snapAlignY = b.snapAlignY;
        this.snapIntervalX = b.snapIntervalX;
        this.snapIntervalY = b.snapIntervalY;
        this.snapPolicyX = b.snapPolicyX;
        this.snapPolicyY = b.snapPolicyY;
        this.inertiaModifierX = b.inertiaModifierX;
        this.inertiaModifierY = b.inertiaModifierY;
        this.saveableKey = b.saveableKey;
        this.geometryObservers = b.geometryObservers;
    }

    /// Returns a mutable copy of this specification.
    private Builder toBuilder() {
        var b = new Builder(child);
        b.modifiers = modifiers;
        b.horizontalController = horizontalController;
        b.verticalController = verticalController;
        b.fitWidth = fitWidth;
        b.fitHeight = fitHeight;
        b.behavior = behavior;
        b.physics = physics;
        b.scrollBarPolicy = scrollBarPolicy;
        b.scrollChaining = scrollChaining;
        b.touchDragEnabled = touchDragEnabled;
        b.pointerDragEnabled = pointerDragEnabled;
        b.scrollOne = scrollOne;
        b.snapAlignX = snapAlignX;
        b.snapAlignY = snapAlignY;
        b.snapIntervalX = snapIntervalX;
        b.snapIntervalY = snapIntervalY;
        b.snapPolicyX = snapPolicyX;
        b.snapPolicyY = snapPolicyY;
        b.inertiaModifierX = inertiaModifierX;
        b.inertiaModifierY = inertiaModifierY;
        b.saveableKey = saveableKey;
        b.geometryObservers = geometryObservers;
        return b;
    }

    /// Creates a vertical scroll view fitting its child to the viewport width.
    public static ScrollView vertical(WidgetSpec child) {
        var b = new Builder(child);
        b.fitWidth = true;
        b.fitHeight = false;
        return b.build();
    }

    /// Creates a vertical scroll view attached to {@code controller}.
    public static ScrollView vertical(ScrollController controller, WidgetSpec child) {
        return vertical(child).verticalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a horizontal scroll view fitting its child to the viewport height.
    public static ScrollView horizontal(WidgetSpec child) {
        var b = new Builder(child);
        b.fitWidth = false;
        b.fitHeight = true;
        return b.build();
    }

    /// Creates a horizontal scroll view attached to {@code controller}.
    public static ScrollView horizontal(ScrollController controller, WidgetSpec child) {
        return horizontal(child).horizontalController(Objects.requireNonNull(controller, "controller"));
    }

    /// Creates a two-axis scroll view without axis fitting.
    public static ScrollView both(WidgetSpec child) {
        var b = new Builder(child);
        b.fitWidth = false;
        b.fitHeight = false;
        return b.build();
    }

    /// Creates a two-axis scroll view attached to horizontal and vertical controllers.
    public static ScrollView both(ScrollController horizontal, ScrollController vertical, WidgetSpec child) {
        return both(child)
                .horizontalController(Objects.requireNonNull(horizontal, "horizontal"))
                .verticalController(Objects.requireNonNull(vertical, "vertical"));
    }

    /// Returns a copy with updated widget modifiers.
    @Override
    protected ScrollView withModifiers(WidgetModifiers next) {
        var b = toBuilder();
        b.modifiers = next;
        return b.build();
    }

    /// Returns a copy binding a horizontal {@link ScrollController}.
    public ScrollView horizontalController(@Nullable ScrollController controller) {
        var b = toBuilder();
        b.horizontalController = controller;
        return b.build();
    }

    /// Returns a copy binding a vertical {@link ScrollController}.
    public ScrollView verticalController(@Nullable ScrollController controller) {
        var b = toBuilder();
        b.verticalController = controller;
        return b.build();
    }

    /// Returns a copy controlling fit-width behavior.
    public ScrollView fitWidth(boolean enabled) {
        var b = toBuilder();
        b.fitWidth = enabled;
        return b.build();
    }

    /// Returns a copy controlling fit-height behavior.
    public ScrollView fitHeight(boolean enabled) {
        var b = toBuilder();
        b.fitHeight = enabled;
        return b.build();
    }

    /// Returns a copy setting {@link ScrollBehavior}.
    public ScrollView behavior(ScrollBehavior value) {
        var b = toBuilder();
        b.behavior = Objects.requireNonNull(value, "behavior");
        return b.build();
    }

    /// Returns a copy setting {@link ScrollPhysics}.
    public ScrollView physics(ScrollPhysics value) {
        var b = toBuilder();
        b.physics = Objects.requireNonNull(value, "physics");
        return b.build();
    }

    /// Returns a copy setting {@link ScrollBarPolicy}.
    public ScrollView scrollBarPolicy(ScrollBarPolicy policy) {
        var b = toBuilder();
        b.scrollBarPolicy = Objects.requireNonNull(policy, "policy");
        return b.build();
    }

    /// Returns a copy toggling scroll chaining to parent viewports.
    public ScrollView scrollChaining(boolean enabled) {
        var b = toBuilder();
        b.scrollChaining = enabled;
        return b.build();
    }

    /// Returns a copy toggling touch drag scrolling.
    public ScrollView touchDragEnabled(boolean enabled) {
        var b = toBuilder();
        b.touchDragEnabled = enabled;
        return b.build();
    }

    /// Returns a copy toggling mouse/pointer drag scrolling.
    public ScrollView pointerDragEnabled(boolean enabled) {
        var b = toBuilder();
        b.pointerDragEnabled = enabled;
        return b.build();
    }

    /// Returns a copy controlling single-step snapping.
    public ScrollView scrollOne(boolean enabled) {
        var b = toBuilder();
        b.scrollOne = enabled;
        return b.build();
    }

    /// Returns a copy setting horizontal snap alignment.
    public ScrollView snapAlignX(ScrollSnapAlign align) {
        var b = toBuilder();
        b.snapAlignX = Objects.requireNonNull(align, "align");
        return b.build();
    }

    /// Returns a copy setting vertical snap alignment.
    public ScrollView snapAlignY(ScrollSnapAlign align) {
        var b = toBuilder();
        b.snapAlignY = Objects.requireNonNull(align, "align");
        return b.build();
    }

    /// Returns a copy setting horizontal snap interval.
    public ScrollView snapIntervalX(float interval) {
        var b = toBuilder();
        b.snapIntervalX = interval;
        return b.build();
    }

    /// Returns a copy setting vertical snap interval.
    public ScrollView snapIntervalY(float interval) {
        var b = toBuilder();
        b.snapIntervalY = interval;
        return b.build();
    }

    /// Returns a copy setting the horizontal snap policy.
    public ScrollView snapPolicyX(@Nullable ScrollSnapPolicy policy) {
        var b = toBuilder();
        b.snapPolicyX = policy;
        return b.build();
    }

    /// Returns a copy setting the vertical snap policy.
    public ScrollView snapPolicyY(@Nullable ScrollSnapPolicy policy) {
        var b = toBuilder();
        b.snapPolicyY = policy;
        return b.build();
    }

    /// Returns a copy setting the horizontal inertia modifier.
    public ScrollView inertiaModifierX(@Nullable InertiaModifier modifier) {
        var b = toBuilder();
        b.inertiaModifierX = modifier;
        return b.build();
    }

    /// Returns a copy setting the vertical inertia modifier.
    public ScrollView inertiaModifierY(@Nullable InertiaModifier modifier) {
        var b = toBuilder();
        b.inertiaModifierY = modifier;
        return b.build();
    }

    /// Returns a copy saving and restoring scroll offsets under {@code key}.
    public ScrollView saveableKey(@Nullable String key) {
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        var b = toBuilder();
        b.saveableKey = key;
        return b.build();
    }

    /// Returns a copy registering a deduplicated scroll-geometry observer.
    public <T> ScrollView onScrollGeometryChange(Function<ScrollGeometry, T> transform,
                                                 BiConsumer<T, T> onChange) {
        var next = new ArrayList<GeometryObserver<?>>(geometryObservers);
        next.add(new GeometryObserver<>(Objects.requireNonNull(transform), Objects.requireNonNull(onChange)));
        var b = toBuilder();
        b.geometryObservers = List.copyOf(next);
        return b.build();
    }

    /// Creates a new widget with the configured settings.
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
        if (saveableKey != null) view.saveableKey(saveableKey);
        for (var observer : geometryObservers) observer.attach(view);
        return view;
    }
}
