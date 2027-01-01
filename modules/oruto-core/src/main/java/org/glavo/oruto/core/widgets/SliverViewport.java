package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.InertiaModifier;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollSnapPolicy;
import org.glavo.oruto.core.scroll.VirtualPrefetchPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link SliverViewportWidget}.
@NotNullByDefault
public final class SliverViewport extends AbstractWidgetSpec<SliverViewport> {
    /// Scroll axis for all sections.
    private final ScrollAxis axis;
    /// Ordered declarative section descriptions.
    private final @Unmodifiable List<SliverSpec> slivers;
    /// Optional external scroll controller.
    private final @Nullable ScrollController controller;
    /// Optional full scroll behavior configuration.
    private final @Nullable ScrollBehavior behavior;
    /// Optional boundary and coasting physics override.
    private final @Nullable ScrollPhysics physics;
    /// Optional scroll-chaining override.
    private final @Nullable Boolean scrollChaining;
    /// Optional overscan extent in logical units.
    private final @Nullable Float overscanExtent;
    /// Optional maximum new row realizations per commit.
    private final @Nullable Integer maxRealizationsPerCommit;
    /// Optional anchor gravity override.
    private final @Nullable AnchorGravity anchorGravity;
    /// Optional explicit snap policy override.
    private final @Nullable ScrollSnapPolicy snapPolicy;
    /// Optional single-stop-per-gesture override.
    private final @Nullable Boolean scrollOne;
    /// Optional inertia modifier override.
    private final @Nullable InertiaModifier inertiaModifier;
    /// Optional direction-aware idle prefetch policy.
    private final @Nullable VirtualPrefetchPolicy prefetchPolicy;
    /// Optional key persisting {@link org.glavo.oruto.core.scroll.SliverAnchor} in the saveable state registry.
    private final @Nullable String saveableKey;

    /// Full immutable constructor.
    private SliverViewport(
            WidgetModifiers modifiers,
            ScrollAxis axis,
            @Unmodifiable List<SliverSpec> slivers,
            @Nullable ScrollController controller,
            @Nullable ScrollBehavior behavior,
            @Nullable ScrollPhysics physics,
            @Nullable Boolean scrollChaining,
            @Nullable Float overscanExtent,
            @Nullable Integer maxRealizationsPerCommit,
            @Nullable AnchorGravity anchorGravity,
            @Nullable ScrollSnapPolicy snapPolicy,
            @Nullable Boolean scrollOne,
            @Nullable InertiaModifier inertiaModifier,
            @Nullable VirtualPrefetchPolicy prefetchPolicy,
            @Nullable String saveableKey
    ) {
        super(modifiers);
        this.axis = Objects.requireNonNull(axis, "axis");
        this.slivers = List.copyOf(slivers);
        this.controller = controller;
        this.behavior = behavior;
        this.physics = physics;
        this.scrollChaining = scrollChaining;
        this.overscanExtent = overscanExtent;
        this.maxRealizationsPerCommit = maxRealizationsPerCommit;
        this.anchorGravity = anchorGravity;
        this.snapPolicy = snapPolicy;
        this.scrollOne = scrollOne;
        this.inertiaModifier = inertiaModifier;
        this.prefetchPolicy = prefetchPolicy;
        this.saveableKey = saveableKey;
    }

    /// Creates a vertical declarative sliver viewport.
    public static SliverViewport vertical(SliverSpec... slivers) {
        return of(ScrollAxis.VERTICAL, List.of(slivers));
    }

    /// Creates a vertical declarative sliver viewport from a list of sections.
    public static SliverViewport vertical(List<SliverSpec> slivers) {
        return of(ScrollAxis.VERTICAL, slivers);
    }

    /// Creates a horizontal declarative sliver viewport.
    public static SliverViewport horizontal(SliverSpec... slivers) {
        return of(ScrollAxis.HORIZONTAL, List.of(slivers));
    }

    /// Creates a horizontal declarative sliver viewport from a list of sections.
    public static SliverViewport horizontal(List<SliverSpec> slivers) {
        return of(ScrollAxis.HORIZONTAL, slivers);
    }

    /// Creates a declarative sliver viewport on {@code axis}.
    public static SliverViewport of(ScrollAxis axis, SliverSpec... slivers) {
        return of(axis, List.of(slivers));
    }

    /// Creates a declarative sliver viewport on {@code axis} from a list of sections.
    public static SliverViewport of(ScrollAxis axis, List<SliverSpec> slivers) {
        return new SliverViewport(WidgetModifiers.EMPTY, axis, List.copyOf(slivers),
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected SliverViewport withModifiers(WidgetModifiers next) {
        return new SliverViewport(next, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy binding an optional {@link ScrollController}.
    public SliverViewport controller(@Nullable ScrollController controller) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy replacing the {@link ScrollBehavior}.
    public SliverViewport behavior(ScrollBehavior behavior) {
        return new SliverViewport(modifiers, axis, slivers, controller,
                Objects.requireNonNull(behavior, "behavior"), physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy replacing {@link ScrollPhysics}.
    public SliverViewport physics(ScrollPhysics physics) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior,
                Objects.requireNonNull(physics, "physics"), scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy configuring whether unconsumed travel chains to enclosing viewports.
    public SliverViewport scrollChaining(boolean enabled) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, enabled,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy setting the extra realization distance on each side of the viewport.
    public SliverViewport overscanExtent(float value) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                value, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy capping new row realizations per commit.
    public SliverViewport maxRealizationsPerCommit(int value) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, value, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy configuring {@link AnchorGravity}.
    public SliverViewport anchorGravity(AnchorGravity value) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, Objects.requireNonNull(value, "value"),
                snapPolicy, scrollOne, inertiaModifier, prefetchPolicy, saveableKey);
    }

    /// Returns a copy overriding {@link ScrollSnapPolicy}.
    public SliverViewport snapPolicy(@Nullable ScrollSnapPolicy value) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, value, scrollOne, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy limiting snapping to adjacent stops per gesture.
    public SliverViewport scrollOne(boolean value) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, value, inertiaModifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy attaching an optional {@link InertiaModifier}.
    public SliverViewport inertiaModifier(@Nullable InertiaModifier modifier) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, modifier,
                prefetchPolicy, saveableKey);
    }

    /// Returns a copy configuring direction-aware idle prefetching.
    public SliverViewport prefetchPolicy(VirtualPrefetchPolicy policy) {
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                Objects.requireNonNull(policy, "policy"), saveableKey);
    }

    /// Returns a copy saving and restoring {@link org.glavo.oruto.core.scroll.SliverAnchor} under {@code key}.
    public SliverViewport saveableKey(@Nullable String key) {
        if (key != null && key.isEmpty()) throw new IllegalArgumentException("saveableKey must not be empty");
        return new SliverViewport(modifiers, axis, slivers, controller, behavior, physics, scrollChaining,
                overscanExtent, maxRealizationsPerCommit, anchorGravity, snapPolicy, scrollOne, inertiaModifier,
                prefetchPolicy, key);
    }

    @Override
    protected Widget createWidget() {
        var view = axis == ScrollAxis.HORIZONTAL
                ? SliverViewportWidget.horizontal()
                : SliverViewportWidget.vertical();
        if (controller != null) view.controller(controller);
        if (behavior != null) view.behavior(behavior);
        if (physics != null) view.physics(physics);
        if (scrollChaining != null) view.scrollChaining(scrollChaining);
        if (overscanExtent != null) view.overscanExtent(overscanExtent);
        if (maxRealizationsPerCommit != null) view.maxRealizationsPerCommit(maxRealizationsPerCommit);
        if (anchorGravity != null) view.anchorGravity(anchorGravity);
        if (snapPolicy != null) view.snapPolicy(snapPolicy);
        if (scrollOne != null) view.scrollOne(scrollOne);
        if (inertiaModifier != null) view.inertiaModifier(inertiaModifier);
        if (prefetchPolicy != null) view.prefetchPolicy(prefetchPolicy);
        if (saveableKey != null) view.saveableKey(saveableKey);
        if (!slivers.isEmpty()) {
            var built = slivers.stream().map(SliverSpec::materialize).toList();
            view.slivers(built);
        }
        return view;
    }
}
