package org.glavo.oruto.widgets;

import java.time.LocalTime;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TimePickerWidget}.
@NotNullByDefault
public final class TimePicker extends AbstractWidgetSpec<TimePicker> {
    private final @Nullable LocalTime initial;
    private final @Nullable ReadableSignal<LocalTime> valueSignal;
    private final @Nullable Consumer<LocalTime> onChange;
    private final TimeFormat format;
    private final int minuteStep;
    private final boolean showSeconds;
    private final @Nullable LocalTime minTime;
    private final @Nullable LocalTime maxTime;
    private final boolean inline;
    private final String placeholder;
    private final ControlSize size;
    private final TimePickerDisplayMode displayMode;
    private final @Nullable org.glavo.oruto.base.reactive.ReadableBooleanSignal invalid;

    private TimePicker(
            WidgetModifiers modifiers,
            @Nullable LocalTime initial,
            @Nullable ReadableSignal<LocalTime> valueSignal,
            @Nullable Consumer<LocalTime> onChange,
            TimeFormat format,
            int minuteStep,
            boolean showSeconds,
            @Nullable LocalTime minTime,
            @Nullable LocalTime maxTime,
            boolean inline,
            String placeholder,
            ControlSize size,
            TimePickerDisplayMode displayMode,
            @Nullable org.glavo.oruto.base.reactive.ReadableBooleanSignal invalid
    ) {
        super(modifiers);
        this.initial = initial;
        this.valueSignal = valueSignal;
        this.onChange = onChange;
        this.format = format;
        this.minuteStep = minuteStep;
        this.showSeconds = showSeconds;
        this.minTime = minTime;
        this.maxTime = maxTime;
        this.inline = inline;
        this.placeholder = placeholder;
        this.size = size;
        this.displayMode = displayMode;
        this.invalid = invalid;
    }

    /// Creates an uncontrolled time picker initialized to {@code initial}.
    public static TimePicker of(LocalTime initial) {
        return new TimePicker(WidgetModifiers.EMPTY, Objects.requireNonNull(initial, "initial"),
                null, null, TimeFormat.LOCALE_DEFAULT, 1, false, null, null, false, "--:--",
                ControlSize.M, TimePickerDisplayMode.COLUMNS, null);
    }

    /// Creates a controlled time picker bound to {@code value}.
    public static TimePicker controlled(ReadableSignal<LocalTime> value, Consumer<LocalTime> onChange) {
        return new TimePicker(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                TimeFormat.LOCALE_DEFAULT, 1, false, null, null, false, "--:--",
                ControlSize.M, TimePickerDisplayMode.COLUMNS, null);
    }

    @Override
    protected TimePicker withModifiers(WidgetModifiers next) {
        return new TimePicker(next, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, inline, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy selecting the clock display format.
    public TimePicker format(TimeFormat value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, Objects.requireNonNull(value, "value"),
                minuteStep, showSeconds, minTime, maxTime, inline, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy setting minute increment (`1..30`).
    public TimePicker minuteStep(int step) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, step, showSeconds,
                minTime, maxTime, inline, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy showing or hiding the seconds column.
    public TimePicker showSeconds(boolean value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, value,
                minTime, maxTime, inline, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy setting optional inclusive bounds.
    public TimePicker range(@Nullable LocalTime min, @Nullable LocalTime max) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                min, max, inline, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy rendering inline columns instead of a popup trigger.
    public TimePicker inline(boolean value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, value, placeholder, size, displayMode, invalid);
    }

    /// Returns a copy setting the trigger placeholder.
    public TimePicker placeholder(String value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, inline, Objects.requireNonNull(value, "value"), size, displayMode, invalid);
    }

    /// Returns a copy setting trigger density size.
    public TimePicker size(ControlSize value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, inline, placeholder, Objects.requireNonNull(value, "value"), displayMode, invalid);
    }

    /// Returns a copy selecting compact columns or inertial {@link WheelPickerWidget} drum columns.
    public TimePicker displayMode(TimePickerDisplayMode mode) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, inline, placeholder, size, Objects.requireNonNull(mode, "mode"), invalid);
    }

    /// Returns a copy binding a reactive validation error flag.
    public TimePicker invalid(ReadableSignal<Boolean> value) {
        Objects.requireNonNull(value, "value");
        return invalid(new org.glavo.oruto.base.reactive.ReadableBooleanSignal() {
            @Override public boolean get() { return value.get(); }
            @Override public boolean peek() { return value.peek(); }
        });
    }

    /// Returns a copy binding invalid validation chrome to an unboxed primitive boolean signal.
    public TimePicker invalid(org.glavo.oruto.base.reactive.ReadableBooleanSignal value) {
        return new TimePicker(modifiers, initial, valueSignal, onChange, format, minuteStep, showSeconds,
                minTime, maxTime, inline, placeholder, size, displayMode, Objects.requireNonNull(value, "value"));
    }

    /// Returns a copy attaching an external value listener.
    public TimePicker onChange(Consumer<LocalTime> listener) {
        return new TimePicker(modifiers, initial, valueSignal, Objects.requireNonNull(listener, "listener"),
                format, minuteStep, showSeconds, minTime, maxTime, inline, placeholder, size, displayMode, invalid);
    }

    @Override
    protected Widget createWidget() {
        TimePickerWidget widget = valueSignal != null
                ? TimePickerWidget.controlled(valueSignal, Objects.requireNonNull(onChange))
                : TimePickerWidget.of(Objects.requireNonNull(initial));
        widget.format(format)
                .minuteStep(minuteStep)
                .showSeconds(showSeconds)
                .range(minTime, maxTime)
                .inline(inline)
                .placeholder(placeholder)
                .size(size)
                .displayMode(displayMode);
        if (invalid != null) widget.invalid(invalid);
        if (onChange != null && valueSignal == null) widget.onChange(onChange);
        return widget;
    }
}
