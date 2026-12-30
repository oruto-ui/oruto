package org.glavo.oruto.widgets;

import java.time.LocalDate;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DatePickerWidget}.
@NotNullByDefault
public final class DatePicker extends AbstractWidgetSpec<DatePicker> {
    /// Initial selected date when uncontrolled.
    private final @Nullable LocalDate initial;
    /// Optional controlled date signal.
    private final @Nullable ReadableSignal<@Nullable LocalDate> value;
    /// Optional date change callback.
    private final @Nullable Consumer<@Nullable LocalDate> onChange;

    /// Full immutable constructor.
    private DatePicker(
            WidgetModifiers modifiers,
            @Nullable LocalDate initial,
            @Nullable ReadableSignal<@Nullable LocalDate> value,
            @Nullable Consumer<@Nullable LocalDate> onChange
    ) {
        super(modifiers);
        this.initial = initial;
        this.value = value;
        this.onChange = onChange;
    }

    /// Creates an uncontrolled date picker seeded with {@code initial}.
    public static DatePicker of(@Nullable LocalDate initial) {
        return new DatePicker(WidgetModifiers.EMPTY, initial, null, null);
    }

    /// Creates a controlled date picker synchronized with {@code value}.
    public static DatePicker controlled(ReadableSignal<@Nullable LocalDate> value,
                                        Consumer<@Nullable LocalDate> onChange) {
        return new DatePicker(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected DatePicker withModifiers(WidgetModifiers next) {
        return new DatePicker(next, initial, value, onChange);
    }

    @Override
    protected Widget createWidget() {
        return value != null
                ? DatePickerWidget.controlled(value, Objects.requireNonNull(onChange))
                : DatePickerWidget.of(initial);
    }
}
