package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for keyed {@link SwitchWidget} branching.
@NotNullByDefault
public final class Switch<K> extends AbstractWidgetSpec<Switch<K>> {
    /// Reactive branch selector.
    private final ReadableSignal<K> selector;
    /// Branch builder invoked when the selector changes.
    private final Function<? super K, ? extends WidgetSpec> builder;

    /// Constructs a switch spec.
    private Switch(WidgetModifiers modifiers, ReadableSignal<K> selector,
                       Function<? super K, ? extends WidgetSpec> builder) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.builder = Objects.requireNonNull(builder, "builder");
    }

    /// Creates a switch spec selecting branches by {@code selector}.
    public static <K> Switch<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder);
    }

    @Override
    protected Switch<K> withModifiers(WidgetModifiers next) {
        return new Switch<>(next, selector, builder);
    }

    @Override
    protected Widget createWidget() {
        return SwitchWidget.of(selector, builder);
    }
}
