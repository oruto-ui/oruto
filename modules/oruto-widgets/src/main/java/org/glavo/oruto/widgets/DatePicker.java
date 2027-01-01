package org.glavo.oruto.widgets;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DatePickerWidget}.
@NotNullByDefault
public final class DatePicker extends AbstractWidgetSpec<DatePicker> {
    /// True when selecting an inclusive {@link DateRange}.
    private final boolean rangeMode;
    /// Initial selected date when uncontrolled.
    private final @Nullable LocalDate initialDate;
    /// Optional controlled single-date signal.
    private final @Nullable ReadableSignal<@Nullable LocalDate> dateValue;
    /// Optional single-date change callback.
    private final @Nullable Consumer<@Nullable LocalDate> onChange;
    /// Initial selected range when uncontrolled.
    private final @Nullable DateRange initialRange;
    /// Optional controlled range signal.
    private final @Nullable ReadableSignal<@Nullable DateRange> rangeValue;
    /// Optional range change callback.
    private final @Nullable Consumer<@Nullable DateRange> onRangeChange;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional display formatter.
    private final @Nullable DateTimeFormatter format;
    /// Optional minimum selectable date.
    private final @Nullable LocalDate minDate;
    /// Optional maximum selectable date.
    private final @Nullable LocalDate maxDate;
    /// Optional disabled-date predicate.
    private final @Nullable Predicate<LocalDate> disabledDates;
    /// Optional clear button flag.
    private final @Nullable Boolean clearable;
    /// Optional control density size.
    private final @Nullable ControlSize size;
    /// Optional reactive invalid state.
    private final @Nullable ReadableBooleanSignal invalid;

    /// Full immutable constructor.
    private DatePicker(
            WidgetModifiers modifiers,
            boolean rangeMode,
            @Nullable LocalDate initialDate,
            @Nullable ReadableSignal<@Nullable LocalDate> dateValue,
            @Nullable Consumer<@Nullable LocalDate> onChange,
            @Nullable DateRange initialRange,
            @Nullable ReadableSignal<@Nullable DateRange> rangeValue,
            @Nullable Consumer<@Nullable DateRange> onRangeChange,
            @Nullable String placeholder,
            @Nullable DateTimeFormatter format,
            @Nullable LocalDate minDate,
            @Nullable LocalDate maxDate,
            @Nullable Predicate<LocalDate> disabledDates,
            @Nullable Boolean clearable,
            @Nullable ControlSize size,
            @Nullable ReadableBooleanSignal invalid
    ) {
        super(modifiers);
        this.rangeMode = rangeMode;
        this.initialDate = initialDate;
        this.dateValue = dateValue;
        this.onChange = onChange;
        this.initialRange = initialRange;
        this.rangeValue = rangeValue;
        this.onRangeChange = onRangeChange;
        this.placeholder = placeholder;
        this.format = format;
        this.minDate = minDate;
        this.maxDate = maxDate;
        this.disabledDates = disabledDates;
        this.clearable = clearable;
        this.size = size;
        this.invalid = invalid;
    }

    /// Creates an uncontrolled single-date picker seeded with {@code initial}.
    public static DatePicker of(@Nullable LocalDate initial) {
        return new DatePicker(WidgetModifiers.EMPTY, false, initial, null, null, null, null, null,
                null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled single-date picker synchronized with {@code value}.
    public static DatePicker controlled(ReadableSignal<@Nullable LocalDate> value,
                                        Consumer<@Nullable LocalDate> onChange) {
        return new DatePicker(WidgetModifiers.EMPTY, false, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled date-range picker seeded with {@code initial}.
    public static DatePicker range(@Nullable DateRange initial) {
        return new DatePicker(WidgetModifiers.EMPTY, true, null, null, null, initial, null, null,
                null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled date-range picker synchronized with {@code value}.
    public static DatePicker controlledRange(ReadableSignal<@Nullable DateRange> value,
                                             Consumer<@Nullable DateRange> onRangeChange) {
        return new DatePicker(WidgetModifiers.EMPTY, true, null, null, null, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onRangeChange, "onRangeChange"),
                null, null, null, null, null, null, null, null);
    }

    @Override
    protected DatePicker withModifiers(WidgetModifiers next) {
        return new DatePicker(next, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, maxDate, disabledDates,
                clearable, size, invalid);
    }

    /// Returns a copy registering a single-date change listener.
    public DatePicker onChange(Consumer<@Nullable LocalDate> listener) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue,
                Objects.requireNonNull(listener, "listener"), initialRange, rangeValue, onRangeChange,
                placeholder, format, minDate, maxDate, disabledDates, clearable, size, invalid);
    }

    /// Returns a copy registering a date-range change listener.
    public DatePicker onRangeChange(Consumer<@Nullable DateRange> listener) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, Objects.requireNonNull(listener, "listener"),
                placeholder, format, minDate, maxDate, disabledDates, clearable, size, invalid);
    }

    /// Creates a controlled range date picker spec bound to an external signal (alias for {@link #controlledRange}).
    public static DatePicker rangeControlled(ReadableSignal<@Nullable DateRange> value,
                                             Consumer<@Nullable DateRange> onRangeChange) {
        return controlledRange(value, onRangeChange);
    }

    /// Returns a copy setting placeholder text.
    public DatePicker placeholder(String text) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, Objects.requireNonNull(text, "text"),
                format, minDate, maxDate, disabledDates, clearable, size, invalid);
    }

    /// Returns a copy setting the display formatter.
    public DatePicker format(DateTimeFormatter formatter) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, Objects.requireNonNull(formatter, "formatter"),
                minDate, maxDate, disabledDates, clearable, size, invalid);
    }

    /// Returns a copy setting the inclusive minimum selectable date.
    public DatePicker minDate(@Nullable LocalDate min) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, min, maxDate, disabledDates,
                clearable, size, invalid);
    }

    /// Returns a copy setting the inclusive maximum selectable date.
    public DatePicker maxDate(@Nullable LocalDate max) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, max, disabledDates,
                clearable, size, invalid);
    }

    /// Returns a copy setting a custom disabled-date predicate.
    public DatePicker disabledDates(Predicate<LocalDate> predicate) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, maxDate,
                Objects.requireNonNull(predicate, "predicate"), clearable, size, invalid);
    }

    /// Returns a copy toggling the inline clear button.
    public DatePicker clearable(boolean enabled) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, maxDate, disabledDates,
                enabled, size, invalid);
    }

    /// Returns a copy setting trigger control density.
    public DatePicker size(ControlSize size) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, maxDate, disabledDates,
                clearable, Objects.requireNonNull(size, "size"), invalid);
    }

    /// Returns a copy setting static invalid state.
    public DatePicker invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid state.
    public DatePicker invalid(ReadableBooleanSignal signal) {
        return new DatePicker(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, placeholder, format, minDate, maxDate, disabledDates,
                clearable, size, Objects.requireNonNull(signal, "signal"));
    }

    @Override
    protected Widget createWidget() {
        DatePickerWidget picker;
        if (rangeMode) {
            picker = rangeValue != null
                    ? DatePickerWidget.rangeControlled(rangeValue, Objects.requireNonNull(onRangeChange))
                    : DatePickerWidget.range(initialRange);
            if (rangeValue == null && onRangeChange != null) picker.onRangeChange(onRangeChange);
        } else {
            picker = dateValue != null
                    ? DatePickerWidget.controlled(dateValue, Objects.requireNonNull(onChange))
                    : DatePickerWidget.of(initialDate);
            if (dateValue == null && onChange != null) picker.onChange(onChange);
        }
        if (placeholder != null) picker.placeholder(placeholder);
        if (format != null) picker.format(format);
        if (minDate != null) picker.minDate(minDate);
        if (maxDate != null) picker.maxDate(maxDate);
        if (disabledDates != null) picker.disabledDates(disabledDates);
        if (clearable != null) picker.clearable(clearable);
        if (size != null) picker.size(size);
        if (invalid != null) picker.invalid(invalid);
        return picker;
    }
}
