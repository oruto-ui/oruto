package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for keyed {@link SwitchWidget} branching.
@NotNullByDefault
public final class Switch<K> extends AbstractWidgetSpec<Switch<K>> {
    /// Reactive branch selector.
    private final ReadableSignal<K> selector;
    /// Branch builder invoked when the selector changes.
    private final Function<? super K, ? extends WidgetSpec> builder;
    /// Whether visited branches stay mounted and hibernated instead of unmounting.
    private final boolean keepAlive;
    /// Whether selector updates defer branch reconciliation to the next frame.
    private final boolean deferred;
    /// Optional listener notified when deferred selector staleness changes.
    private final @Nullable Consumer<Boolean> onStale;

    /// Constructs a switch spec.
    private Switch(WidgetModifiers modifiers, ReadableSignal<K> selector,
                   Function<? super K, ? extends WidgetSpec> builder,
                   boolean keepAlive, boolean deferred, @Nullable Consumer<Boolean> onStale) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.keepAlive = keepAlive;
        this.deferred = deferred;
        this.onStale = onStale;
    }

    /// Creates a switch spec selecting branches by {@code selector}.
    public static <K> Switch<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, false, false, null);
    }

    /// Creates a switch spec that keeps visited branches mounted and hibernated when unselected.
    public static <K> Switch<K> keepAlive(ReadableSignal<K> selector,
                                          Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, true, false, null);
    }

    /// Creates a switch spec whose branch reconciliation yields to urgent work and runs next frame.
    public static <K> Switch<K> deferred(ReadableSignal<K> selector,
                                         Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, false, true, null);
    }

    /// Returns a copy configuring whether visited branches remain mounted and hibernated.
    public Switch<K> keepAlive(boolean enabled) {
        return new Switch<>(modifiers, selector, builder, enabled, deferred, onStale);
    }

    /// Returns a copy configuring whether selector transitions defer branch reconciliation to the next frame.
    public Switch<K> deferred(boolean enabled) {
        return new Switch<>(modifiers, selector, builder, keepAlive, enabled, onStale);
    }

    /// Returns a copy attaching a listener notified when deferred selector staleness changes.
    public Switch<K> onStale(@Nullable Consumer<Boolean> listener) {
        return new Switch<>(modifiers, selector, builder, keepAlive, deferred, listener);
    }

    @Override
    protected Switch<K> withModifiers(WidgetModifiers next) {
        return new Switch<>(next, selector, builder, keepAlive, deferred, onStale);
    }

    @Override
    protected Widget createWidget() {
        SwitchWidget<K> widget = keepAlive
                ? SwitchWidget.keepAlive(selector, builder)
                : SwitchWidget.of(selector, builder);
        if (deferred) widget.deferred(true);
        if (onStale != null) widget.onStale(onStale);
        return widget;
    }
}
