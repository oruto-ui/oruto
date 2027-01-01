package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link ButtonMatrixWidget}.
@NotNullByDefault
public final class ButtonMatrix extends AbstractWidgetSpec<ButtonMatrix> {
    private final @Unmodifiable List<ButtonMatrixRow> rows;
    private final ButtonMatrixStyle style;
    private final ButtonMatrixSelectionMode selectionMode;
    private final ControlSize size;
    private final float columnGap;
    private final float rowGap;
    private final boolean popoverPreview;
    private final boolean slideSelection;
    private final @Nullable Consumer<String> onActivate;
    private final @Nullable Set<String> initialChecked;
    private final @Nullable ReadableSignal<@Unmodifiable Set<String>> checkedSource;
    private final @Nullable Consumer<@Unmodifiable Set<String>> onCheckedChange;
    private final @Nullable ReadableSignal<@Nullable String> selectedSource;
    private final @Nullable Consumer<@Nullable String> onSelect;

    /// Optional focus-on-press toggle.
    private final @Nullable Boolean focusOnPress;
    /// Optional highlighted cell ID.
    private final @Nullable String highlightedId;

    private ButtonMatrix(
            WidgetModifiers modifiers,
            List<ButtonMatrixRow> rows,
            ButtonMatrixStyle style,
            ButtonMatrixSelectionMode selectionMode,
            ControlSize size,
            float columnGap,
            float rowGap,
            boolean popoverPreview,
            boolean slideSelection,
            @Nullable Consumer<String> onActivate,
            @Nullable Set<String> initialChecked,
            @Nullable ReadableSignal<@Unmodifiable Set<String>> checkedSource,
            @Nullable Consumer<@Unmodifiable Set<String>> onCheckedChange,
            @Nullable ReadableSignal<@Nullable String> selectedSource,
            @Nullable Consumer<@Nullable String> onSelect,
            @Nullable Boolean focusOnPress,
            @Nullable String highlightedId
    ) {
        super(modifiers);
        this.rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
        this.style = Objects.requireNonNull(style, "style");
        this.selectionMode = Objects.requireNonNull(selectionMode, "selectionMode");
        this.size = Objects.requireNonNull(size, "size");
        this.columnGap = columnGap;
        this.rowGap = rowGap;
        this.popoverPreview = popoverPreview;
        this.slideSelection = slideSelection;
        this.onActivate = onActivate;
        this.initialChecked = initialChecked;
        this.checkedSource = checkedSource;
        this.onCheckedChange = onCheckedChange;
        this.selectedSource = selectedSource;
        this.onSelect = onSelect;
        this.focusOnPress = focusOnPress;
        this.highlightedId = highlightedId;
    }

    /// Creates a button matrix from varargs rows.
    public static ButtonMatrix of(ButtonMatrixRow... rows) {
        return of(List.of(rows));
    }

    /// Creates a button matrix from a list of rows.
    public static ButtonMatrix of(List<ButtonMatrixRow> rows) {
        return new ButtonMatrix(WidgetModifiers.EMPTY, rows,
                ButtonMatrixStyle.SEPARATED, ButtonMatrixSelectionMode.NONE, ControlSize.M,
                ButtonMatrixWidget.DEFAULT_GAP, ButtonMatrixWidget.DEFAULT_GAP,
                false, true, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled single-selection radio matrix bound to {@code selectedId}.
    public static ButtonMatrix singleSelect(
            List<ButtonMatrixRow> rows,
            ReadableSignal<@Nullable String> selectedId,
            Consumer<@Nullable String> onSelect
    ) {
        Objects.requireNonNull(selectedId, "selectedId");
        Objects.requireNonNull(onSelect, "onSelect");
        return new ButtonMatrix(WidgetModifiers.EMPTY, rows,
                ButtonMatrixStyle.SEPARATED, ButtonMatrixSelectionMode.SINGLE, ControlSize.M,
                ButtonMatrixWidget.DEFAULT_GAP, ButtonMatrixWidget.DEFAULT_GAP,
                false, true, null, null, null, null, selectedId, onSelect, null, null);
    }

    /// Creates a controlled multi-selection toggle matrix bound to {@code checkedIds}.
    public static ButtonMatrix multiSelect(
            List<ButtonMatrixRow> rows,
            ReadableSignal<@Unmodifiable Set<String>> checkedIds,
            Consumer<@Unmodifiable Set<String>> onCheckedChange
    ) {
        Objects.requireNonNull(checkedIds, "checkedIds");
        Objects.requireNonNull(onCheckedChange, "onCheckedChange");
        return new ButtonMatrix(WidgetModifiers.EMPTY, rows,
                ButtonMatrixStyle.SEPARATED, ButtonMatrixSelectionMode.MULTIPLE, ControlSize.M,
                ButtonMatrixWidget.DEFAULT_GAP, ButtonMatrixWidget.DEFAULT_GAP,
                false, true, null, null, checkedIds, onCheckedChange, null, null, null, null);
    }

    /// Returns a copy with the specified visual style.
    public ButtonMatrix style(ButtonMatrixStyle value) {
        return new ButtonMatrix(modifiers, rows, value, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy with the specified selection mode.
    public ButtonMatrix selectionMode(ButtonMatrixSelectionMode value) {
        return new ButtonMatrix(modifiers, rows, style, value, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy with the specified control size preset.
    public ButtonMatrix size(ControlSize value) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, value,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy with uniform horizontal and vertical gaps.
    public ButtonMatrix gap(float value) {
        return gaps(value, value);
    }

    /// Returns a copy with explicit column and row gaps.
    public ButtonMatrix gaps(float colGap, float rGap) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                colGap, rGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy enabling or disabling touch key-preview popovers.
    public ButtonMatrix popoverPreview(boolean enabled) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, enabled, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy enabling or disabling slide-across selection while pressed.
    public ButtonMatrix slideSelection(boolean enabled) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, enabled, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy attaching an activation callback receiving the cell ID.
    public ButtonMatrix onActivate(Consumer<String> listener) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, Objects.requireNonNull(listener),
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy specifying initial uncontrolled checked cell IDs.
    public ButtonMatrix checkedIds(Set<String> ids) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                Set.copyOf(Objects.requireNonNull(ids)), null, onCheckedChange, null, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy binding a controlled checked-ID set signal and listener.
    public ButtonMatrix checkedIds(ReadableSignal<@Unmodifiable Set<String>> source,
                                   Consumer<@Unmodifiable Set<String>> listener) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                null, Objects.requireNonNull(source), Objects.requireNonNull(listener), null, onSelect, focusOnPress, highlightedId);
    }

    /// Returns a copy controlling whether pointer press moves focus into the matrix.
    public ButtonMatrix focusOnPress(boolean enabled) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect,
                enabled, highlightedId);
    }

    /// Returns a copy highlighting a cell by ID without changing selection state.
    public ButtonMatrix highlightedId(@Nullable String cellId) {
        return new ButtonMatrix(modifiers, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect,
                focusOnPress, cellId);
    }

    @Override
    protected ButtonMatrix withModifiers(WidgetModifiers next) {
        return new ButtonMatrix(next, rows, style, selectionMode, size,
                columnGap, rowGap, popoverPreview, slideSelection, onActivate,
                initialChecked, checkedSource, onCheckedChange, selectedSource, onSelect, focusOnPress, highlightedId);
    }

    @Override
    protected Widget createWidget() {
        var widget = ButtonMatrixWidget.of(rows)
                .style(style)
                .selectionMode(selectionMode)
                .size(size)
                .gaps(columnGap, rowGap)
                .popoverPreview(popoverPreview)
                .slideSelection(slideSelection);
        if (onActivate != null) widget.onActivate(onActivate);
        if (focusOnPress != null) widget.focusOnPress(focusOnPress);
        if (highlightedId != null) widget.highlightedId(highlightedId);
        if (selectedSource != null) {
            var mapped = selectedSource.map(id -> id == null ? Set.<String>of() : Set.of(id));
            widget.checkedIds(mapped, set -> {
                if (onSelect != null) onSelect.accept(set.isEmpty() ? null : set.iterator().next());
            });
        } else if (checkedSource != null) {
            widget.checkedIds(checkedSource, Objects.requireNonNull(onCheckedChange));
        } else if (initialChecked != null) {
            widget.checkedIds(initialChecked);
        }
        return widget;
    }
}
