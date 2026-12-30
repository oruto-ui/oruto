package org.glavo.oruto.widgets.spec;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Tabs}.
@NotNullByDefault
public final class TabsSpec<K> extends AbstractWidgetSpec<TabsSpec<K>> {
    /// Immutable tab items snapshot.
    private final @Unmodifiable List<TabItem<K>> items;
    /// Initial selection for uncontrolled tabs.
    private final @Nullable K initial;
    /// Optional external reactive selection signal.
    private final @Nullable ReadableSignal<K> selected;
    /// Optional change listener.
    private final @Nullable Consumer<K> onChange;

    /// Constructs a tabs spec.
    private TabsSpec(WidgetModifiers modifiers, @Unmodifiable List<TabItem<K>> items,
                     @Nullable K initial, @Nullable ReadableSignal<K> selected,
                     @Nullable Consumer<K> onChange) {
        super(modifiers);
        this.items = items;
        this.initial = initial;
        this.selected = selected;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled tabs spec.
    public static <K> TabsSpec<K> of(List<TabItem<K>> items, K initial) {
        return new TabsSpec<>(WidgetModifiers.EMPTY, List.copyOf(items),
                Objects.requireNonNull(initial, "initial"), null, null);
    }

    /// Creates a controlled tabs spec.
    public static <K> TabsSpec<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected,
                                             Consumer<K> onChange) {
        return new TabsSpec<>(WidgetModifiers.EMPTY, List.copyOf(items), null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected TabsSpec<K> withModifiers(WidgetModifiers next) {
        return new TabsSpec<>(next, items, initial, selected, onChange);
    }

    @Override
    protected Widget createWidget() {
        return selected != null
                ? Tabs.controlled(items, selected, Objects.requireNonNull(onChange))
                : Tabs.of(items, Objects.requireNonNull(initial));
    }
}
