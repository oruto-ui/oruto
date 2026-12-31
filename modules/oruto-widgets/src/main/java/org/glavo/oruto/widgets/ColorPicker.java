package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link ColorPickerWidget}.
@NotNullByDefault
public final class ColorPicker extends AbstractWidgetSpec<ColorPicker> {
    /// True when rendered as an inline panel instead of a popover trigger.
    private final boolean inlinePanel;
    /// Initial color when uncontrolled.
    private final Color initial;
    /// Optional controlled color signal.
    private final @Nullable ReadableSignal<Color> value;
    /// Optional color change callback.
    private final @Nullable Consumer<Color> onChange;
    /// Optional alpha channel toggle.
    private final @Nullable Boolean showAlpha;
    /// Optional text format override.
    private final @Nullable ColorFormat format;
    /// Optional preset swatch colors.
    private final @Nullable @Unmodifiable List<Color> presets;
    /// Optional trigger control density.
    private final @Nullable ControlSize size;

    /// Full immutable constructor.
    private ColorPicker(
            WidgetModifiers modifiers,
            boolean inlinePanel,
            Color initial,
            @Nullable ReadableSignal<Color> value,
            @Nullable Consumer<Color> onChange,
            @Nullable Boolean showAlpha,
            @Nullable ColorFormat format,
            @Nullable @Unmodifiable List<Color> presets,
            @Nullable ControlSize size
    ) {
        super(modifiers);
        this.inlinePanel = inlinePanel;
        this.initial = Objects.requireNonNull(initial, "initial");
        this.value = value;
        this.onChange = onChange;
        this.showAlpha = showAlpha;
        this.format = format;
        this.presets = presets;
        this.size = size;
    }

    /// Creates an uncontrolled popover-backed color picker seeded with {@code initial}.
    public static ColorPicker of(Color initial) {
        return new ColorPicker(WidgetModifiers.EMPTY, false, initial, null, null, null, null, null, null);
    }

    /// Creates a controlled popover-backed color picker synchronized with {@code value}.
    public static ColorPicker controlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        return new ColorPicker(WidgetModifiers.EMPTY, false, Color.BLACK,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null);
    }

    /// Creates an uncontrolled inline color picker panel seeded with {@code initial}.
    public static ColorPicker panel(Color initial) {
        return new ColorPicker(WidgetModifiers.EMPTY, true, initial, null, null, null, null, null, null);
    }

    /// Creates a controlled inline color picker panel synchronized with {@code value}.
    public static ColorPicker controlledPanel(ReadableSignal<Color> value, Consumer<Color> onChange) {
        return new ColorPicker(WidgetModifiers.EMPTY, true, Color.BLACK,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null);
    }

    @Override
    protected ColorPicker withModifiers(WidgetModifiers next) {
        return new ColorPicker(next, inlinePanel, initial, value, onChange, showAlpha, format, presets, size);
    }

    /// Returns a copy registering a color change listener.
    public ColorPicker onChange(Consumer<Color> listener) {
        return new ColorPicker(modifiers, inlinePanel, initial, value,
                Objects.requireNonNull(listener, "listener"), showAlpha, format, presets, size);
    }

    /// Returns a copy toggling the alpha slider and translucent formatting.
    public ColorPicker showAlpha(boolean enabled) {
        return new ColorPicker(modifiers, inlinePanel, initial, value, onChange, enabled, format, presets, size);
    }

    /// Returns a copy setting the active text serialization format.
    public ColorPicker format(ColorFormat format) {
        return new ColorPicker(modifiers, inlinePanel, initial, value, onChange, showAlpha,
                Objects.requireNonNull(format, "format"), presets, size);
    }

    /// Returns a copy replacing preset swatch colors.
    public ColorPicker presets(List<Color> colors) {
        return new ColorPicker(modifiers, inlinePanel, initial, value, onChange, showAlpha, format,
                List.copyOf(Objects.requireNonNull(colors, "colors")), size);
    }

    /// Returns a copy setting trigger control density.
    public ColorPicker size(ControlSize size) {
        return new ColorPicker(modifiers, inlinePanel, initial, value, onChange, showAlpha, format, presets,
                Objects.requireNonNull(size, "size"));
    }

    @Override
    protected Widget createWidget() {
        ColorPickerWidget picker;
        if (inlinePanel) {
            picker = value != null
                    ? ColorPickerWidget.panelControlled(value, Objects.requireNonNull(onChange))
                    : ColorPickerWidget.panel(initial);
        } else {
            picker = value != null
                    ? ColorPickerWidget.controlled(value, Objects.requireNonNull(onChange))
                    : ColorPickerWidget.of(initial);
        }
        if (value == null && onChange != null) picker.onChange(onChange);
        if (showAlpha != null) picker.showAlpha(showAlpha);
        if (format != null) picker.format(format);
        if (presets != null) picker.presets(presets);
        if (size != null) picker.size(size);
        return picker;
    }
}
