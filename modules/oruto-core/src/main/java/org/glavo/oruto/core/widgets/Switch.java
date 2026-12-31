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
    /// Whether visited branches stay mounted and hibernated instead of unmounting.
    private final boolean keepAlive;

    /// Constructs a switch spec.
    private Switch(WidgetModifiers modifiers, ReadableSignal<K> selector,
                   Function<? super K, ? extends WidgetSpec> builder, boolean keepAlive) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.keepAlive = keepAlive;
    }

    /// Creates a switch spec selecting branches by {@code selector}.
    public static <K> Switch<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, false);
    }

    /// Creates a switch spec that keeps visited branches mounted and hibernated when unselected.
    public static <K> Switch<K> keepAlive(ReadableSignal<K> selector,
                                          Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, true);
    }

    /// Returns a copy configuring whether visited branches remain mounted and hibernated.
    public Switch<K> keepAlive(boolean enabled) {
        return new Switch<>(modifiers, selector, builder, enabled);
    }

    @Override
    protected Switch<K> withModifiers(WidgetModifiers next) {
        return new Switch<>(next, selector, builder, keepAlive);
    }

    @Override
    protected Widget createWidget() {
        return keepAlive ? SwitchWidget.keepAlive(selector, builder) : SwitchWidget.of(selector, builder);
    }
}
