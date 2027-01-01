package org.glavo.oruto.widgets;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link NavigationStackWidget}.
@NotNullByDefault
public final class NavigationStack<R> extends AbstractWidgetSpec<NavigationStack<R>> {
    /// Navigation stack path state.
    private final NavigationPath<R> path;
    /// Root route builder.
    private final Supplier<? extends WidgetSpec> rootBuilder;
    /// Optional pushed destination builder.
    private final @Nullable Function<? super R, ? extends WidgetSpec> destinationBuilder;
    /// Registered typed route builders.
    private final @Unmodifiable Map<Class<?>, Function<Object, WidgetSpec>> typedDestinations;
    /// Optional back-stack state preservation flag.
    private final @Nullable Boolean preserveBackStackState;
    /// Optional explicit retention tier for off-screen pages.
    private final @Nullable BranchRetentionPolicy retentionPolicy;
    /// Optional system back handling flag.
    private final @Nullable Boolean handleSystemBack;
    /// Optional directional transition toggle.
    private final @Nullable Boolean transitionEnabled;
    /// Optional browser history codec.
    private final @Nullable RouteCodec<R> historyCodec;
    /// Optional initial browser location sync flag.
    private final @Nullable Boolean syncInitialLocation;

    /// Full immutable constructor.
    private NavigationStack(
            WidgetModifiers modifiers,
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder,
            @Nullable Function<? super R, ? extends WidgetSpec> destinationBuilder,
            @Unmodifiable Map<Class<?>, Function<Object, WidgetSpec>> typedDestinations,
            @Nullable Boolean preserveBackStackState,
            @Nullable BranchRetentionPolicy retentionPolicy,
            @Nullable Boolean handleSystemBack,
            @Nullable Boolean transitionEnabled,
            @Nullable RouteCodec<R> historyCodec,
            @Nullable Boolean syncInitialLocation
    ) {
        super(modifiers);
        this.path = Objects.requireNonNull(path, "path");
        this.rootBuilder = Objects.requireNonNull(rootBuilder, "rootBuilder");
        this.destinationBuilder = destinationBuilder;
        this.typedDestinations = typedDestinations;
        this.preserveBackStackState = preserveBackStackState;
        this.retentionPolicy = retentionPolicy;
        this.handleSystemBack = handleSystemBack;
        this.transitionEnabled = transitionEnabled;
        this.historyCodec = historyCodec;
        this.syncInitialLocation = syncInitialLocation;
    }

    /// Creates a navigation stack with a root builder and route destination builder.
    public static <R> NavigationStack<R> of(
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder,
            Function<? super R, ? extends WidgetSpec> destinationBuilder
    ) {
        return new NavigationStack<>(WidgetModifiers.EMPTY, path, rootBuilder,
                Objects.requireNonNull(destinationBuilder, "destinationBuilder"), Map.of(),
                null, null, null, null, null, null);
    }

    /// Creates a navigation stack with registered route destinations.
    public static <R> NavigationStack<R> of(
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder
    ) {
        return new NavigationStack<>(WidgetModifiers.EMPTY, path, rootBuilder, null, Map.of(),
                null, null, null, null, null, null);
    }

    @Override
    protected NavigationStack<R> withModifiers(WidgetModifiers next) {
        return new NavigationStack<>(next, path, rootBuilder, destinationBuilder, typedDestinations,
                preserveBackStackState, retentionPolicy, handleSystemBack, transitionEnabled,
                historyCodec, syncInitialLocation);
    }

    /// Returns a copy registering a typed route destination builder without reflection.
    @SuppressWarnings("unchecked")
    public <T extends R> NavigationStack<R> destination(Class<T> routeType,
                                                        Function<T, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(routeType, "routeType");
        Objects.requireNonNull(builder, "builder");
        var next = new LinkedHashMap<>(typedDestinations);
        next.put(routeType, route -> builder.apply((T) route));
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, Map.copyOf(next),
                preserveBackStackState, retentionPolicy, handleSystemBack, transitionEnabled,
                historyCodec, syncInitialLocation);
    }

    /// Returns a copy setting a fallback route destination builder.
    public NavigationStack<R> fallbackDestination(Function<? super R, ? extends WidgetSpec> builder) {
        return new NavigationStack<>(modifiers, path, rootBuilder, Objects.requireNonNull(builder, "builder"),
                typedDestinations, preserveBackStackState, retentionPolicy, handleSystemBack, transitionEnabled,
                historyCodec, syncInitialLocation);
    }

    /// Returns a copy toggling back-stack state preservation.
    public NavigationStack<R> preserveBackStackState(boolean enabled) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                enabled, enabled ? BranchRetentionPolicy.KEEP_ALIVE : BranchRetentionPolicy.DISPOSE,
                handleSystemBack, transitionEnabled, historyCodec, syncInitialLocation);
    }

    /// Returns a copy selecting the retention tier for off-screen stack pages.
    public NavigationStack<R> retentionPolicy(BranchRetentionPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                policy != BranchRetentionPolicy.DISPOSE, policy, handleSystemBack, transitionEnabled,
                historyCodec, syncInitialLocation);
    }

    /// Returns a copy toggling automatic system Back handling.
    public NavigationStack<R> handleSystemBack(boolean enabled) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                preserveBackStackState, retentionPolicy, enabled, transitionEnabled, historyCodec, syncInitialLocation);
    }

    /// Returns a copy toggling directional transitions.
    public NavigationStack<R> transitionEnabled(boolean enabled) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                preserveBackStackState, retentionPolicy, handleSystemBack, enabled, historyCodec, syncInitialLocation);
    }

    /// Returns a copy installing a browser history codec.
    public NavigationStack<R> historyCodec(@Nullable RouteCodec<R> codec) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                preserveBackStackState, retentionPolicy, handleSystemBack, transitionEnabled, codec, syncInitialLocation);
    }

    /// Returns a copy controlling initial browser location synchronization.
    public NavigationStack<R> syncInitialLocation(boolean enabled) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, typedDestinations,
                preserveBackStackState, retentionPolicy, handleSystemBack, transitionEnabled, historyCodec, enabled);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Widget createWidget() {
        NavigationStackWidget<R> stack = destinationBuilder != null
                ? NavigationStackWidget.of(path, () -> rootBuilder.get().materialize(),
                        route -> destinationBuilder.apply(route).materialize())
                : NavigationStackWidget.of(path, () -> rootBuilder.get().materialize());
        for (var entry : typedDestinations.entrySet()) {
            var fn = entry.getValue();
            stack.destination((Class<R>) entry.getKey(), r -> fn.apply(r).materialize());
        }
        if (retentionPolicy != null) stack.retentionPolicy(retentionPolicy);
        else if (preserveBackStackState != null) stack.preserveBackStackState(preserveBackStackState);
        if (handleSystemBack != null) stack.handleSystemBack(handleSystemBack);
        if (transitionEnabled != null) stack.transitionEnabled(transitionEnabled);
        if (historyCodec != null) stack.historyCodec(historyCodec);
        if (syncInitialLocation != null) stack.syncInitialLocation(syncInitialLocation);
        return stack;
    }
}
