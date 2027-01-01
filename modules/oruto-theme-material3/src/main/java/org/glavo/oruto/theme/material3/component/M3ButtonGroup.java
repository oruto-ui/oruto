package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link M3ButtonGroupWidget}.
///
/// @param <K> stable item key type
@NotNullByDefault
public final class M3ButtonGroup<K> extends AbstractWidgetSpec<M3ButtonGroup<K>> {
    /// Visual variant (`STANDARD` or `CONNECTED`).
    private final M3ButtonGroupVariant variant;
    /// Selection mode (`NONE`, `SINGLE`, or `MULTI`).
    private final M3ButtonGroupSelectionMode selectionMode;
    /// Immutable item descriptors.
    private final @Unmodifiable List<M3ButtonGroupItem<K>> items;
    /// Optional action callback for `NONE` selection mode.
    private final @Nullable Consumer<K> onAction;
    /// Optional reactive single-selection signal.
    private final @Nullable ReadableSignal<K> singleSelected;
    /// Optional single-selection callback.
    private final @Nullable Consumer<K> onSingleSelect;
    /// Optional reactive multi-selection signal.
    private final @Nullable ReadableSignal<Set<K>> multiSelected;
    /// Optional multi-selection callback.
    private final @Nullable Consumer<Set<K>> onMultiSelect;
    /// Optional control size override.
    private final @Nullable ControlSize size;
    /// Optional emphasis style override.
    private final @Nullable ControlStyle controlStyle;
    /// Optional leading checkmark visibility override.
    private final @Nullable Boolean showSelectedCheckmark;
    /// Optional overflow menu collapsing override.
    private final @Nullable Boolean overflowMenu;

    /// Full immutable constructor.
    private M3ButtonGroup(WidgetModifiers modifiers,
                          M3ButtonGroupVariant variant,
                          M3ButtonGroupSelectionMode selectionMode,
                          List<M3ButtonGroupItem<K>> items,
                          @Nullable Consumer<K> onAction,
                          @Nullable ReadableSignal<K> singleSelected,
                          @Nullable Consumer<K> onSingleSelect,
                          @Nullable ReadableSignal<Set<K>> multiSelected,
                          @Nullable Consumer<Set<K>> onMultiSelect,
                          @Nullable ControlSize size,
                          @Nullable ControlStyle controlStyle,
                          @Nullable Boolean showSelectedCheckmark,
                          @Nullable Boolean overflowMenu) {
        super(modifiers);
        this.variant = Objects.requireNonNull(variant, "variant");
        this.selectionMode = Objects.requireNonNull(selectionMode, "selectionMode");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.onAction = onAction;
        this.singleSelected = singleSelected;
        this.onSingleSelect = onSingleSelect;
        this.multiSelected = multiSelected;
        this.onMultiSelect = onMultiSelect;
        this.size = size;
        this.controlStyle = controlStyle;
        this.showSelectedCheckmark = showSelectedCheckmark;
        this.overflowMenu = overflowMenu;
    }

    /// Creates a standard Expressive action button group spec.
    public static <K> M3ButtonGroup<K> standard(List<M3ButtonGroupItem<K>> items, Consumer<K> onAction) {
        return new M3ButtonGroup<>(WidgetModifiers.EMPTY, M3ButtonGroupVariant.STANDARD,
                M3ButtonGroupSelectionMode.NONE, items, Objects.requireNonNull(onAction, "onAction"),
                null, null, null, null, null, null, null, null);
    }

    /// Creates a standard Expressive single-selection toggle button group spec.
    public static <K> M3ButtonGroup<K> standardSingle(List<M3ButtonGroupItem<K>> items,
                                                      ReadableSignal<K> selected,
                                                      Consumer<K> onSelect) {
        return new M3ButtonGroup<>(WidgetModifiers.EMPTY, M3ButtonGroupVariant.STANDARD,
                M3ButtonGroupSelectionMode.SINGLE, items, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onSelect, "onSelect"),
                null, null, null, null, null, null);
    }

    /// Creates a standard Expressive multi-selection toggle button group spec.
    public static <K> M3ButtonGroup<K> standardMulti(List<M3ButtonGroupItem<K>> items,
                                                     ReadableSignal<Set<K>> selected,
                                                     Consumer<Set<K>> onSelect) {
        return new M3ButtonGroup<>(WidgetModifiers.EMPTY, M3ButtonGroupVariant.STANDARD,
                M3ButtonGroupSelectionMode.MULTI, items, null, null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onSelect, "onSelect"),
                null, null, null, null);
    }

    /// Creates a connected single-selection button group spec.
    public static <K> M3ButtonGroup<K> connectedSingle(List<M3ButtonGroupItem<K>> items,
                                                       ReadableSignal<K> selected,
                                                       Consumer<K> onSelect) {
        return new M3ButtonGroup<>(WidgetModifiers.EMPTY, M3ButtonGroupVariant.CONNECTED,
                M3ButtonGroupSelectionMode.SINGLE, items, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onSelect, "onSelect"),
                null, null, null, null, null, null);
    }

    /// Creates a connected multi-selection button group spec.
    public static <K> M3ButtonGroup<K> connectedMulti(List<M3ButtonGroupItem<K>> items,
                                                      ReadableSignal<Set<K>> selected,
                                                      Consumer<Set<K>> onSelect) {
        return new M3ButtonGroup<>(WidgetModifiers.EMPTY, M3ButtonGroupVariant.CONNECTED,
                M3ButtonGroupSelectionMode.MULTI, items, null, null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onSelect, "onSelect"),
                null, null, null, null);
    }

    @Override
    protected M3ButtonGroup<K> withModifiers(WidgetModifiers next) {
        return new M3ButtonGroup<>(next, variant, selectionMode, items, onAction,
                singleSelected, onSingleSelect, multiSelected, onMultiSelect,
                size, controlStyle, showSelectedCheckmark, overflowMenu);
    }

    /// Returns a copy selecting the control size tier.
    public M3ButtonGroup<K> size(ControlSize value) {
        return new M3ButtonGroup<>(modifiers, variant, selectionMode, items, onAction,
                singleSelected, onSingleSelect, multiSelected, onMultiSelect,
                Objects.requireNonNull(value, "value"), controlStyle, showSelectedCheckmark, overflowMenu);
    }

    /// Returns a copy selecting the container emphasis style (`FILL`, `QUIET`, or `OUTLINE`).
    public M3ButtonGroup<K> controlStyle(ControlStyle value) {
        return new M3ButtonGroup<>(modifiers, variant, selectionMode, items, onAction,
                singleSelected, onSingleSelect, multiSelected, onMultiSelect,
                size, Objects.requireNonNull(value, "value"), showSelectedCheckmark, overflowMenu);
    }

    /// Returns a copy toggling leading checkmark glyphs on selected items.
    public M3ButtonGroup<K> showSelectedCheckmark(boolean enabled) {
        return new M3ButtonGroup<>(modifiers, variant, selectionMode, items, onAction,
                singleSelected, onSingleSelect, multiSelected, onMultiSelect,
                size, controlStyle, enabled, overflowMenu);
    }

    /// Returns a copy enabling or disabling the trailing overflow menu when constrained.
    public M3ButtonGroup<K> overflowMenu(boolean enabled) {
        return new M3ButtonGroup<>(modifiers, variant, selectionMode, items, onAction,
                singleSelected, onSingleSelect, multiSelected, onMultiSelect,
                size, controlStyle, showSelectedCheckmark, enabled);
    }

    @Override
    protected Widget createWidget() {
        var widget = new M3ButtonGroupWidget<>(variant, selectionMode, items);
        if (selectionMode == M3ButtonGroupSelectionMode.NONE && onAction != null) {
            widget.actionHandler(onAction);
        } else if (selectionMode == M3ButtonGroupSelectionMode.SINGLE
                && singleSelected != null && onSingleSelect != null) {
            widget.singleSelection(singleSelected, onSingleSelect);
        } else if (selectionMode == M3ButtonGroupSelectionMode.MULTI
                && multiSelected != null && onMultiSelect != null) {
            widget.multiSelection(multiSelected, onMultiSelect);
        }
        if (size != null) widget.size(size);
        if (controlStyle != null) widget.controlStyle(controlStyle);
        if (showSelectedCheckmark != null) widget.showSelectedCheckmark(showSelectedCheckmark);
        if (overflowMenu != null) widget.overflowMenu(overflowMenu);
        return widget;
    }
}
