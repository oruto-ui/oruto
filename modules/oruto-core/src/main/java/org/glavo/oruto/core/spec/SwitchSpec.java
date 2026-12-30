package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for keyed {@link Switch} branching.
@NotNullByDefault
public final class SwitchSpec<K> extends AbstractWidgetSpec<SwitchSpec<K>> {
    /// Reactive branch selector.
    private final ReadableSignal<K> selector;
    /// Branch builder invoked when the selector changes.
    private final Function<? super K, ? extends WidgetSpec> builder;

    /// Constructs a switch spec.
    private SwitchSpec(WidgetModifiers modifiers, ReadableSignal<K> selector,
                       Function<? super K, ? extends WidgetSpec> builder) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.builder = Objects.requireNonNull(builder, "builder");
    }

    /// Creates a switch spec selecting branches by {@code selector}.
    public static <K> SwitchSpec<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return new SwitchSpec<>(WidgetModifiers.EMPTY, selector, builder);
    }

    @Override
    protected SwitchSpec<K> withModifiers(WidgetModifiers next) {
        return new SwitchSpec<>(next, selector, builder);
    }

    @Override
    protected Widget createWidget() {
        return Switch.of(selector, builder);
    }
}
