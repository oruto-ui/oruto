package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link NavigationStackWidget}.
@NotNullByDefault
public final class NavigationStack<R> extends AbstractWidgetSpec<NavigationStack<R>> {
    /// Navigation stack path state.
    private final NavigationPath<R> path;
    /// Root route builder.
    private final Supplier<? extends WidgetSpec> rootBuilder;
    /// Optional pushed destination builder.
    private final @Nullable Function<? super R, ? extends WidgetSpec> destinationBuilder;
    /// Optional back-stack state preservation flag.
    private final @Nullable Boolean preserveBackStackState;

    /// Full immutable constructor.
    private NavigationStack(
            WidgetModifiers modifiers,
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder,
            @Nullable Function<? super R, ? extends WidgetSpec> destinationBuilder,
            @Nullable Boolean preserveBackStackState
    ) {
        super(modifiers);
        this.path = Objects.requireNonNull(path, "path");
        this.rootBuilder = Objects.requireNonNull(rootBuilder, "rootBuilder");
        this.destinationBuilder = destinationBuilder;
        this.preserveBackStackState = preserveBackStackState;
    }

    /// Creates a navigation stack with a root builder and route destination builder.
    public static <R> NavigationStack<R> of(
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder,
            Function<? super R, ? extends WidgetSpec> destinationBuilder
    ) {
        return new NavigationStack<>(WidgetModifiers.EMPTY, path, rootBuilder,
                Objects.requireNonNull(destinationBuilder, "destinationBuilder"), null);
    }

    /// Creates a navigation stack with registered route destinations.
    public static <R> NavigationStack<R> of(
            NavigationPath<R> path,
            Supplier<? extends WidgetSpec> rootBuilder
    ) {
        return new NavigationStack<>(WidgetModifiers.EMPTY, path, rootBuilder, null, null);
    }

    @Override
    protected NavigationStack<R> withModifiers(WidgetModifiers next) {
        return new NavigationStack<>(next, path, rootBuilder, destinationBuilder, preserveBackStackState);
    }

    /// Returns a copy toggling back-stack state preservation.
    public NavigationStack<R> preserveBackStackState(boolean enabled) {
        return new NavigationStack<>(modifiers, path, rootBuilder, destinationBuilder, enabled);
    }

    @Override
    protected Widget createWidget() {
        NavigationStackWidget<R> stack = destinationBuilder != null
                ? NavigationStackWidget.of(path, () -> rootBuilder.get().materialize(),
                        route -> destinationBuilder.apply(route).materialize())
                : NavigationStackWidget.of(path, () -> rootBuilder.get().materialize());
        if (preserveBackStackState != null) stack.preserveBackStackState(preserveBackStackState);
        return stack;
    }
}
