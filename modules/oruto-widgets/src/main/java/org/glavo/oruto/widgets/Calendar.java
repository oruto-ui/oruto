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

/// Immutable declarative description for {@link CalendarWidget}.
@NotNullByDefault
public final class Calendar extends AbstractWidgetSpec<Calendar> {
    /// Initial selected date when uncontrolled.
    private final @Nullable LocalDate initial;
    /// Optional controlled date signal.
    private final @Nullable ReadableSignal<@Nullable LocalDate> value;
    /// Optional date change callback.
    private final @Nullable Consumer<@Nullable LocalDate> onChange;

    /// Full immutable constructor.
    private Calendar(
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

    /// Creates an uncontrolled calendar seeded with {@code initial}.
    public static Calendar of(@Nullable LocalDate initial) {
        return new Calendar(WidgetModifiers.EMPTY, initial, null, null);
    }

    /// Creates a controlled calendar synchronized with {@code value}.
    public static Calendar controlled(ReadableSignal<@Nullable LocalDate> value,
                                      Consumer<@Nullable LocalDate> onChange) {
        return new Calendar(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Calendar withModifiers(WidgetModifiers next) {
        return new Calendar(next, initial, value, onChange);
    }

    @Override
    protected Widget createWidget() {
        return value != null
                ? CalendarWidget.controlled(value, Objects.requireNonNull(onChange))
                : CalendarWidget.of(initial);
    }
}
