package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link TabsWidget}.
@NotNullByDefault
public final class Tabs<K> extends AbstractWidgetSpec<Tabs<K>> {
    /// Immutable tab items snapshot.
    private final @Unmodifiable List<TabItem<K>> items;
    /// Initial selection for uncontrolled tabs.
    private final @Nullable K initial;
    /// Optional external reactive selection signal.
    private final @Nullable ReadableSignal<K> selected;
    /// Optional change listener.
    private final @Nullable Consumer<K> onChange;

    /// Constructs a tabs spec.
    private Tabs(WidgetModifiers modifiers, @Unmodifiable List<TabItem<K>> items,
                     @Nullable K initial, @Nullable ReadableSignal<K> selected,
                     @Nullable Consumer<K> onChange) {
        super(modifiers);
        this.items = items;
        this.initial = initial;
        this.selected = selected;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled tabs spec.
    public static <K> Tabs<K> of(List<TabItem<K>> items, K initial) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items),
                Objects.requireNonNull(initial, "initial"), null, null);
    }

    /// Creates a controlled tabs spec.
    public static <K> Tabs<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected,
                                             Consumer<K> onChange) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items), null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Tabs<K> withModifiers(WidgetModifiers next) {
        return new Tabs<>(next, items, initial, selected, onChange);
    }

    /// Returns a copy attaching a selection change listener.
    public Tabs<K> onChange(Consumer<K> listener) {
        return new Tabs<>(modifiers, items, initial, selected, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        if (selected != null) {
            return TabsWidget.controlled(items, selected, Objects.requireNonNull(onChange));
        }
        var widget = TabsWidget.of(items, Objects.requireNonNull(initial));
        if (onChange != null) widget.onChange(onChange);
        return widget;
    }
}
