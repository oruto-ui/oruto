package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link AutocompleteWidget}.
@NotNullByDefault
public final class Autocomplete<T> extends AbstractWidgetSpec<Autocomplete<T>> {
    /// True when configured for multi-select token mode.
    private final boolean multiMode;
    /// Static options when {@link #itemsSignal} is null.
    private final @Nullable List<AutocompleteOption<T>> items;
    /// Optional reactive options signal.
    private final @Nullable ReadableSignal<List<AutocompleteOption<T>>> itemsSignal;
    /// Initial single value when uncontrolled.
    private final @Nullable T initial;
    /// Optional controlled single selection signal.
    private final @Nullable ReadableSignal<@Nullable T> selected;
    /// Optional single selection change callback.
    private final @Nullable Consumer<@Nullable T> onChange;
    /// Initial multi-select values when uncontrolled.
    private final @Nullable List<T> initialMulti;
    /// Optional controlled multi-select signal.
    private final @Nullable ReadableSignal<List<T>> selectedMulti;
    /// Optional multi-select change callback.
    private final @Nullable Consumer<List<T>> onMultiChange;
    /// Optional input placeholder.
    private final @Nullable String placeholder;
    /// Optional empty-results message.
    private final @Nullable String emptyText;
    /// Optional control density size.
    private final @Nullable ControlSize size;
    /// Optional clear button flag.
    private final @Nullable Boolean clearable;
    /// Optional custom option filter.
    private final @Nullable BiPredicate<AutocompleteOption<T>, String> filter;
    /// Optional custom declarative option renderer.
    private final @Nullable Function<AutocompleteOption<T>, ? extends WidgetSpec> optionRenderer;
    /// Optional dropdown maximum height.
    private final @Nullable Float maxDropdownHeight;
    /// Optional reactive invalid flag.
    private final @Nullable ReadableBooleanSignal invalid;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;
    /// Optional query text observer.
    private final @Nullable Consumer<String> onQueryChange;

    /// Full immutable constructor.
    private Autocomplete(
            WidgetModifiers modifiers,
            boolean multiMode,
            @Nullable List<AutocompleteOption<T>> items,
            @Nullable ReadableSignal<List<AutocompleteOption<T>>> itemsSignal,
            @Nullable T initial,
            @Nullable ReadableSignal<@Nullable T> selected,
            @Nullable Consumer<@Nullable T> onChange,
            @Nullable List<T> initialMulti,
            @Nullable ReadableSignal<List<T>> selectedMulti,
            @Nullable Consumer<List<T>> onMultiChange,
            @Nullable String placeholder,
            @Nullable String emptyText,
            @Nullable ControlSize size,
            @Nullable Boolean clearable,
            @Nullable BiPredicate<AutocompleteOption<T>, String> filter,
            @Nullable Function<AutocompleteOption<T>, ? extends WidgetSpec> optionRenderer,
            @Nullable Float maxDropdownHeight,
            @Nullable ReadableBooleanSignal invalid,
            @Nullable Boolean readOnly,
            @Nullable Consumer<String> onQueryChange
    ) {
        super(modifiers);
        this.multiMode = multiMode;
        this.items = items == null ? null : List.copyOf(items);
        this.itemsSignal = itemsSignal;
        this.initial = initial;
        this.selected = selected;
        this.onChange = onChange;
        this.initialMulti = initialMulti == null ? null : List.copyOf(initialMulti);
        this.selectedMulti = selectedMulti;
        this.onMultiChange = onMultiChange;
        this.placeholder = placeholder;
        this.emptyText = emptyText;
        this.size = size;
        this.clearable = clearable;
        this.filter = filter;
        this.optionRenderer = optionRenderer;
        this.maxDropdownHeight = maxDropdownHeight;
        this.invalid = invalid;
        this.readOnly = readOnly;
        this.onQueryChange = onQueryChange;
    }

    /// Creates an uncontrolled single-select autocomplete from static {@code items}.
    public static <T> Autocomplete<T> of(List<AutocompleteOption<T>> items, @Nullable T initial) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, false, Objects.requireNonNull(items, "items"),
                null, initial, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled single-select autocomplete from static {@code items}.
    public static <T> Autocomplete<T> controlled(
            List<AutocompleteOption<T>> items,
            ReadableSignal<@Nullable T> selected,
            Consumer<@Nullable T> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, false, Objects.requireNonNull(items, "items"),
                null, null, Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled single-select autocomplete from a reactive {@code itemsSignal}.
    public static <T> Autocomplete<T> controlled(
            ReadableSignal<List<AutocompleteOption<T>>> itemsSignal,
            ReadableSignal<@Nullable T> selected,
            Consumer<@Nullable T> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, false, null, Objects.requireNonNull(itemsSignal, "itemsSignal"),
                null, Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled multi-select autocomplete from static {@code items}.
    public static <T> Autocomplete<T> multi(List<AutocompleteOption<T>> items, List<T> initial) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, true, Objects.requireNonNull(items, "items"),
                null, null, null, null, Objects.requireNonNull(initial, "initial"), null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled multi-select autocomplete from static {@code items}.
    public static <T> Autocomplete<T> controlledMulti(
            List<AutocompleteOption<T>> items,
            ReadableSignal<List<T>> selected,
            Consumer<List<T>> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, true, Objects.requireNonNull(items, "items"),
                null, null, null, null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled multi-select autocomplete from a reactive {@code itemsSignal}.
    public static <T> Autocomplete<T> controlledMulti(
            ReadableSignal<List<AutocompleteOption<T>>> itemsSignal,
            ReadableSignal<List<T>> selected,
            Consumer<List<T>> onChange
    ) {
        return new Autocomplete<>(WidgetModifiers.EMPTY, true, null, Objects.requireNonNull(itemsSignal, "itemsSignal"),
                null, null, null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Autocomplete<T> withModifiers(WidgetModifiers next) {
        return new Autocomplete<>(next, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy setting the input placeholder.
    public Autocomplete<T> placeholder(String text) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, Objects.requireNonNull(text, "text"),
                emptyText, size, clearable, filter, optionRenderer, maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy setting the empty-results label.
    public Autocomplete<T> emptyText(String text) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder,
                Objects.requireNonNull(text, "text"), size, clearable, filter, optionRenderer,
                maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy setting control density size.
    public Autocomplete<T> size(ControlSize size) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText,
                Objects.requireNonNull(size, "size"), clearable, filter, optionRenderer,
                maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy toggling the inline clear button.
    public Autocomplete<T> clearable(boolean enabled) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, enabled,
                filter, optionRenderer, maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy installing a custom option filter predicate.
    public Autocomplete<T> filter(@Nullable BiPredicate<AutocompleteOption<T>, String> filter) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy installing a custom declarative option renderer.
    public Autocomplete<T> optionRenderer(@Nullable Function<AutocompleteOption<T>, ? extends WidgetSpec> renderer) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, renderer, maxDropdownHeight, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy setting maximum dropdown height in logical units.
    public Autocomplete<T> maxDropdownHeight(float height) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, height, invalid, readOnly, onQueryChange);
    }

    /// Returns a copy setting static invalid state.
    public Autocomplete<T> invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public Autocomplete<T> invalid(ReadableBooleanSignal signal) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, maxDropdownHeight, Objects.requireNonNull(signal, "signal"), readOnly, onQueryChange);
    }

    /// Returns a copy toggling read-only mode.
    public Autocomplete<T> readOnly(boolean enabled) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, maxDropdownHeight, invalid, enabled, onQueryChange);
    }

    /// Returns a copy registering a query text change observer.
    public Autocomplete<T> onQueryChange(Consumer<String> listener) {
        return new Autocomplete<>(modifiers, multiMode, items, itemsSignal, initial, selected, onChange,
                initialMulti, selectedMulti, onMultiChange, placeholder, emptyText, size, clearable,
                filter, optionRenderer, maxDropdownHeight, invalid, readOnly,
                Objects.requireNonNull(listener, "listener"));
    }

    @Override
    protected Widget createWidget() {
        AutocompleteWidget<T> widget;
        if (multiMode) {
            if (itemsSignal != null) {
                widget = AutocompleteWidget.controlledMulti(itemsSignal,
                        Objects.requireNonNull(selectedMulti), Objects.requireNonNull(onMultiChange));
            } else {
                var list = Objects.requireNonNull(items);
                widget = selectedMulti != null
                        ? AutocompleteWidget.controlledMulti(list, selectedMulti, Objects.requireNonNull(onMultiChange))
                        : AutocompleteWidget.multi(list, Objects.requireNonNull(initialMulti));
            }
        } else if (itemsSignal != null) {
            widget = AutocompleteWidget.controlled(itemsSignal,
                    Objects.requireNonNull(selected), Objects.requireNonNull(onChange));
        } else {
            var list = Objects.requireNonNull(items);
            widget = selected != null
                    ? AutocompleteWidget.controlled(list, selected, Objects.requireNonNull(onChange))
                    : AutocompleteWidget.of(list, initial);
        }
        if (placeholder != null) widget.placeholder(placeholder);
        if (emptyText != null) widget.emptyText(emptyText);
        if (size != null) widget.size(size);
        if (clearable != null) widget.clearable(clearable);
        if (filter != null) widget.filter(filter);
        if (optionRenderer != null) {
            var renderer = optionRenderer;
            widget.optionRenderer(opt -> renderer.apply(opt).materialize());
        }
        if (maxDropdownHeight != null) widget.maxDropdownHeight(maxDropdownHeight);
        if (invalid != null) {
            var inv = invalid;
            widget.invalid(new ReadableSignal<>() {
                @Override public Boolean get() { return inv.get(); }
                @Override public Boolean peek() { return inv.peek(); }
            });
        }
        if (readOnly != null) widget.readOnly(readOnly);
        if (onQueryChange != null) widget.onQueryChange(onQueryChange);
        return widget;
    }
}
