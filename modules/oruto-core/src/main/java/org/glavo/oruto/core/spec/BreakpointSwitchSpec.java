package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AdaptiveContext;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.widgets.BreakpointSwitch;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link BreakpointSwitch}.
@NotNullByDefault
public final class BreakpointSwitchSpec<K> extends AbstractWidgetSpec<BreakpointSwitchSpec<K>> {
    /// Factory materializing the underlying {@link BreakpointSwitch}.
    private final Function<Void, BreakpointSwitch<K>> factory;

    /// Constructs a breakpoint switch spec.
    private BreakpointSwitchSpec(WidgetModifiers modifiers, Function<Void, BreakpointSwitch<K>> factory) {
        super(modifiers);
        this.factory = factory;
    }

    /// Creates a spec switching on {@link AdaptiveContext}.
    public static <K> BreakpointSwitchSpec<K> ofContext(Function<AdaptiveContext, K> classifier,
                                                        Function<K, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(classifier, "classifier");
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitchSpec<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitch.ofContext(classifier, k -> builder.apply(k).materialize()));
    }

    /// Creates a spec switching on {@link WindowSizeClass}.
    public static BreakpointSwitchSpec<WindowSizeClass> ofSizeClass(Function<WindowSizeClass, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitchSpec<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitch.ofSizeClass(k -> builder.apply(k).materialize()));
    }

    /// Creates a spec switching on a compact width breakpoint.
    public static BreakpointSwitchSpec<Boolean> ofCompact(float breakpoint, Function<Boolean, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitchSpec<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitch.ofCompact(breakpoint, k -> builder.apply(k).materialize()));
    }

    @Override
    protected BreakpointSwitchSpec<K> withModifiers(WidgetModifiers next) {
        return new BreakpointSwitchSpec<>(next, factory);
    }

    @Override
    protected Widget createWidget() {
        return factory.apply(null);
    }
}
