package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link BreakpointSwitchWidget}.
@NotNullByDefault
public final class BreakpointSwitch<K> extends AbstractWidgetSpec<BreakpointSwitch<K>> {
    /// Factory materializing the underlying {@link BreakpointSwitchWidget}.
    private final Function<Void, BreakpointSwitchWidget<K>> factory;

    /// Constructs a breakpoint switch spec.
    private BreakpointSwitch(WidgetModifiers modifiers, Function<Void, BreakpointSwitchWidget<K>> factory) {
        super(modifiers);
        this.factory = factory;
    }

    /// Creates a spec switching on {@link AdaptiveContext}.
    public static <K> BreakpointSwitch<K> ofContext(Function<AdaptiveContext, K> classifier,
                                                        Function<K, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(classifier, "classifier");
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitch<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitchWidget.ofContext(classifier, k -> builder.apply(k).materialize()));
    }

    /// Creates a spec switching on {@link WindowSizeClass}.
    public static BreakpointSwitch<WindowSizeClass> ofSizeClass(Function<WindowSizeClass, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitch<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitchWidget.ofSizeClass(k -> builder.apply(k).materialize()));
    }

    /// Creates a spec switching on a compact width breakpoint.
    public static BreakpointSwitch<Boolean> ofCompact(float breakpoint, Function<Boolean, ? extends WidgetSpec> builder) {
        Objects.requireNonNull(builder, "builder");
        return new BreakpointSwitch<>(WidgetModifiers.EMPTY,
                _ -> BreakpointSwitchWidget.ofCompact(breakpoint, k -> builder.apply(k).materialize()));
    }

    @Override
    protected BreakpointSwitch<K> withModifiers(WidgetModifiers next) {
        return new BreakpointSwitch<>(next, factory);
    }

    @Override
    protected Widget createWidget() {
        return factory.apply(null);
    }
}
