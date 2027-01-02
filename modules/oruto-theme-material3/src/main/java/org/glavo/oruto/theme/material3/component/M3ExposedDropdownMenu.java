package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.material3.M3MenuStyle;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 Exposed Dropdown Menu spec backed by {@link M3ExposedDropdownMenuWidget}.
@NotNullByDefault
public final class M3ExposedDropdownMenu<T> extends AbstractWidgetSpec<M3ExposedDropdownMenu<T>> {
    /// Text field surface variant (`OUTLINED` or `FILLED`).
    private final M3TextFieldVariant variant;
    /// Floating label text.
    private final String label;
    /// Immutable option list.
    private final @Unmodifiable List<T> items;
    /// Label extractor.
    private final Function<T, String> labelFn;
    /// Controlled selection signal.
    private final ReadableSignal<@Nullable T> selected;
    /// Selection callback.
    private final Consumer<@Nullable T> onSelect;
    /// Editable / filterable mode flag.
    private final boolean editable;
    /// Optional leading icon.
    private final @Nullable StandardIcon leading;
    /// Optional prefix text.
    private final @Nullable String prefixText;
    /// Optional suffix text.
    private final @Nullable String suffixText;
    /// Optional supporting helper text.
    private final @Nullable String support;
    /// Optional reactive validation error message.
    private final @Nullable ReadableSignal<@Nullable String> error;
    /// Optional live filter predicate.
    private final @Nullable BiPredicate<T, String> filter;
    /// Optional group key extractor for grouped card menus.
    private final @Nullable Function<T, @Nullable String> groupKey;
    /// Optional empty filter message.
    private final @Nullable String emptyText;
    /// Optional clear button flag.
    private final @Nullable Boolean clearable;
    /// Optional max dropdown height in dp.
    private final @Nullable Float maxDropdownHeight;
    /// Optional explicit menu style.
    private final @Nullable M3MenuStyle menuStyle;
    /// Optional explicit grouped card toggle.
    private final @Nullable Boolean menuGrouped;

    private M3ExposedDropdownMenu(WidgetModifiers modifiers, M3TextFieldVariant variant, String label,
                                  @Unmodifiable List<T> items, Function<T, String> labelFn,
                                  ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> onSelect,
                                  boolean editable, @Nullable StandardIcon leading,
                                  @Nullable String prefixText, @Nullable String suffixText,
                                  @Nullable String support, @Nullable ReadableSignal<@Nullable String> error,
                                  @Nullable BiPredicate<T, String> filter,
                                  @Nullable Function<T, @Nullable String> groupKey,
                                  @Nullable String emptyText, @Nullable Boolean clearable,
                                  @Nullable Float maxDropdownHeight,
                                  @Nullable M3MenuStyle menuStyle, @Nullable Boolean menuGrouped) {
        super(modifiers);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.label = Objects.requireNonNull(label, "label");
        this.items = items;
        this.labelFn = Objects.requireNonNull(labelFn, "labelFn");
        this.selected = Objects.requireNonNull(selected, "selected");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.editable = editable;
        this.leading = leading;
        this.prefixText = prefixText;
        this.suffixText = suffixText;
        this.support = support;
        this.error = error;
        this.filter = filter;
        this.groupKey = groupKey;
        this.emptyText = emptyText;
        this.clearable = clearable;
        this.maxDropdownHeight = maxDropdownHeight;
        this.menuStyle = menuStyle;
        this.menuGrouped = menuGrouped;
    }

    /// Creates a non-editable Material 3 exposed dropdown menu.
    public static <T> M3ExposedDropdownMenu<T> of(
            M3TextFieldVariant variant, String label,
            List<T> items, Function<T, String> labelFn,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> onSelect) {
        return new M3ExposedDropdownMenu<>(WidgetModifiers.EMPTY, variant, label, List.copyOf(items),
                labelFn, selected, onSelect, false, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an editable / live-filterable Material 3 exposed dropdown menu.
    public static <T> M3ExposedDropdownMenu<T> editable(
            M3TextFieldVariant variant, String label,
            List<T> items, Function<T, String> labelFn,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> onSelect) {
        return new M3ExposedDropdownMenu<>(WidgetModifiers.EMPTY, variant, label, List.copyOf(items),
                labelFn, selected, onSelect, true, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Returns a copy setting a leading icon.
    public M3ExposedDropdownMenu<T> leadingIcon(@Nullable StandardIcon icon) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, icon, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting inline prefix text.
    public M3ExposedDropdownMenu<T> prefixText(@Nullable String text) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, text, suffixText, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting inline suffix text.
    public M3ExposedDropdownMenu<T> suffixText(@Nullable String text) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, text, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting supporting helper text.
    public M3ExposedDropdownMenu<T> supportingText(String text) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, Objects.requireNonNull(text, "text"), error, filter,
                groupKey, emptyText, clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy binding a reactive validation error message.
    public M3ExposedDropdownMenu<T> errorText(ReadableSignal<@Nullable String> signal) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, Objects.requireNonNull(signal, "signal"),
                filter, groupKey, emptyText, clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting a custom live filter predicate.
    public M3ExposedDropdownMenu<T> filter(@Nullable BiPredicate<T, String> predicate) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, predicate, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting a group key extractor for grouped card menus.
    public M3ExposedDropdownMenu<T> groupKey(@Nullable Function<T, @Nullable String> extractor) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, extractor, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting the empty filter state text.
    public M3ExposedDropdownMenu<T> emptyText(String text) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey,
                Objects.requireNonNull(text, "text"), clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy toggling the trailing clear action.
    public M3ExposedDropdownMenu<T> clearable(boolean enabled) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                enabled, maxDropdownHeight, menuStyle, menuGrouped);
    }

    /// Returns a copy setting the maximum dropdown height in logical dp.
    public M3ExposedDropdownMenu<T> maxDropdownHeight(float dp) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                clearable, dp, menuStyle, menuGrouped);
    }

    /// Returns a copy setting the menu color style (`STANDARD` or `VIBRANT`).
    public M3ExposedDropdownMenu<T> menuStyle(M3MenuStyle style) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, Objects.requireNonNull(style, "style"), menuGrouped);
    }

    /// Returns a copy enabling or disabling grouped card rendering.
    public M3ExposedDropdownMenu<T> menuGrouped(boolean grouped) {
        return new M3ExposedDropdownMenu<>(modifiers, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, grouped);
    }

    @Override
    protected M3ExposedDropdownMenu<T> withModifiers(WidgetModifiers next) {
        return new M3ExposedDropdownMenu<>(next, variant, label, items, labelFn, selected, onSelect,
                editable, leading, prefixText, suffixText, support, error, filter, groupKey, emptyText,
                clearable, maxDropdownHeight, menuStyle, menuGrouped);
    }

    @Override
    protected Widget createWidget() {
        var menu = new M3ExposedDropdownMenuWidget<>(variant, label, items, labelFn, selected, onSelect,
                editable, Boolean.TRUE.equals(clearable));
        if (leading != null) menu.leadingIcon(leading);
        if (prefixText != null) menu.prefixText(prefixText);
        if (suffixText != null) menu.suffixText(suffixText);
        if (support != null) menu.supportingText(support);
        if (error != null) menu.errorText(error);
        if (filter != null) menu.filter(filter);
        if (groupKey != null) menu.groupKey(groupKey);
        if (emptyText != null) menu.emptyText(emptyText);
        if (maxDropdownHeight != null) menu.maxDropdownHeight(maxDropdownHeight);
        if (menuStyle != null) menu.menuStyle(menuStyle);
        if (menuGrouped != null) menu.menuGrouped(menuGrouped);
        return menu;
    }
}
