package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link ColorPickerWidget}.
@NotNullByDefault
public final class ColorPicker extends AbstractWidgetSpec<ColorPicker> {
    /// Initial color when uncontrolled.
    private final Color initial;
    /// Optional controlled color signal.
    private final @Nullable ReadableSignal<Color> value;
    /// Optional color change callback.
    private final @Nullable Consumer<Color> onChange;

    /// Full immutable constructor.
    private ColorPicker(
            WidgetModifiers modifiers,
            Color initial,
            @Nullable ReadableSignal<Color> value,
            @Nullable Consumer<Color> onChange
    ) {
        super(modifiers);
        this.initial = Objects.requireNonNull(initial, "initial");
        this.value = value;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled color picker seeded with {@code initial}.
    public static ColorPicker of(Color initial) {
        return new ColorPicker(WidgetModifiers.EMPTY, initial, null, null);
    }

    /// Creates a controlled color picker synchronized with {@code value}.
    public static ColorPicker controlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        return new ColorPicker(WidgetModifiers.EMPTY, Color.BLACK,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected ColorPicker withModifiers(WidgetModifiers next) {
        return new ColorPicker(next, initial, value, onChange);
    }

    @Override
    protected Widget createWidget() {
        return value != null
                ? ColorPickerWidget.controlled(value, Objects.requireNonNull(onChange))
                : ColorPickerWidget.of(initial);
    }
}
