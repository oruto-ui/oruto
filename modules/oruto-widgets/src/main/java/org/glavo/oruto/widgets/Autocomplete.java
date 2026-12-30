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

/// Immutable declarative description for {@link AutocompleteWidget}.
@NotNullByDefault
public final class Autocomplete<T> extends AbstractWidgetSpec<Autocomplete<T>> {
    /// Static options when {@link #itemsSignal} is null.
    private final @Nullable List<AutocompleteOption<T>> items;
    /// Optional reactive options signal.
    private final @Nullable ReadableSignal<List<AutocompleteOption<T>>> itemsSignal;
    /// Initial selected value when uncontrolled.
    private final @Nullable T initial;
    /// Optional controlled selection signal.
    private final @Nullable ReadableSignal<@Nullable T> selected;
    /// Optional selection change callback.
    private final @Nullable Consumer<@Nullable T> onChange;

    /// Full immutable constructor.
    private Autocomplete(
            WidgetModifiers modifiers,
            @Nullable List<AutocompleteOption<T>> items,
            @Nullable ReadableSignal<List<AutocompleteOption<T>>> itemsSignal,
            @Nullable T initial,
            @Nullable ReadableSignal<@Nullable T> selected,
            @Nullable Consumer<@Nullable T> onChange
    ) {
        super(modifiers);
        this.items = items == null ? null : List.copyOf(items);
        this.itemsSignal = itemsSignal;
        this.initial = initial;
        this.selected = selected;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled autocomplete from static {@code items}.
    public static <T> Autocomplete<T> of(List<AutocompleteOption<T>> items, @Nullable T initial) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, Objects.requireNonNull(items, "items"),
                null, initial, null, null);
    }

    /// Creates a controlled autocomplete from static {@code items}.
    public static <T> Autocomplete<T> controlled(
            List<AutocompleteOption<T>> items,
            ReadableSignal<@Nullable T> selected,
            Consumer<@Nullable T> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, Objects.requireNonNull(items, "items"),
                null, null, Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"));
    }

    /// Creates a controlled autocomplete from a reactive {@code itemsSignal}.
    public static <T> Autocomplete<T> controlled(
            ReadableSignal<List<AutocompleteOption<T>>> itemsSignal,
            ReadableSignal<@Nullable T> selected,
            Consumer<@Nullable T> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, null, Objects.requireNonNull(itemsSignal, "itemsSignal"),
                null, Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Autocomplete<T> withModifiers(WidgetModifiers next) {
        return new Autocomplete<>(next, items, itemsSignal, initial, selected, onChange);
    }

    @Override
    protected Widget createWidget() {
        if (itemsSignal != null) {
            return AutocompleteWidget.controlled(itemsSignal,
                    Objects.requireNonNull(selected), Objects.requireNonNull(onChange));
        }
        var list = Objects.requireNonNull(items);
        return selected != null
                ? AutocompleteWidget.controlled(list, selected, Objects.requireNonNull(onChange))
                : AutocompleteWidget.of(list, initial);
    }
}
