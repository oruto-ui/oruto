package org.glavo.oruto.widgets;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link CalendarWidget}.
@NotNullByDefault
public final class Calendar extends AbstractWidgetSpec<Calendar> {
    /// True when operating in inclusive date-range mode.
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
    /// Optional minimum selectable date.
    private final @Nullable LocalDate minDate;
    /// Optional maximum selectable date.
    private final @Nullable LocalDate maxDate;
    /// Optional disabled-date predicate.
    private final @Nullable Predicate<LocalDate> disabledDates;
    /// Optional Today footer button toggle.
    private final @Nullable Boolean showTodayButton;
    /// Optional initial displayed month.
    private final @Nullable YearMonth visibleMonth;

    /// Full immutable constructor.
    private Calendar(
            WidgetModifiers modifiers,
            boolean rangeMode,
            @Nullable LocalDate initialDate,
            @Nullable ReadableSignal<@Nullable LocalDate> dateValue,
            @Nullable Consumer<@Nullable LocalDate> onChange,
            @Nullable DateRange initialRange,
            @Nullable ReadableSignal<@Nullable DateRange> rangeValue,
            @Nullable Consumer<@Nullable DateRange> onRangeChange,
            @Nullable LocalDate minDate,
            @Nullable LocalDate maxDate,
            @Nullable Predicate<LocalDate> disabledDates,
            @Nullable Boolean showTodayButton,
            @Nullable YearMonth visibleMonth
    ) {
        super(modifiers);
        this.rangeMode = rangeMode;
        this.initialDate = initialDate;
        this.dateValue = dateValue;
        this.onChange = onChange;
        this.initialRange = initialRange;
        this.rangeValue = rangeValue;
        this.onRangeChange = onRangeChange;
        this.minDate = minDate;
        this.maxDate = maxDate;
        this.disabledDates = disabledDates;
        this.showTodayButton = showTodayButton;
        this.visibleMonth = visibleMonth;
    }

    /// Creates an uncontrolled single-date calendar seeded with {@code initial}.
    public static Calendar of(@Nullable LocalDate initial) {
        return new Calendar(WidgetModifiers.EMPTY, false, initial, null, null, null, null, null,
                null, null, null, null, null);
    }

    /// Creates a controlled single-date calendar synchronized with {@code value}.
    public static Calendar controlled(ReadableSignal<@Nullable LocalDate> value,
                                      Consumer<@Nullable LocalDate> onChange) {
        return new Calendar(WidgetModifiers.EMPTY, false, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null);
    }

    /// Creates an uncontrolled date-range calendar seeded with {@code initial}.
    public static Calendar range(@Nullable DateRange initial) {
        return new Calendar(WidgetModifiers.EMPTY, true, null, null, null, initial, null, null,
                null, null, null, null, null);
    }

    /// Creates a controlled date-range calendar synchronized with {@code value}.
    public static Calendar controlledRange(ReadableSignal<@Nullable DateRange> value,
                                           Consumer<@Nullable DateRange> onRangeChange) {
        return new Calendar(WidgetModifiers.EMPTY, true, null, null, null, null,
                Objects.requireNonNull(value, "value"), Objects.requireNonNull(onRangeChange, "onRangeChange"),
                null, null, null, null, null);
    }

    /// Creates a controlled date-range calendar synchronized with {@code value} (alias for {@link #controlledRange}).
    public static Calendar rangeControlled(ReadableSignal<@Nullable DateRange> value,
                                           Consumer<@Nullable DateRange> onRangeChange) {
        return controlledRange(value, onRangeChange);
    }

    @Override
    protected Calendar withModifiers(WidgetModifiers next) {
        return new Calendar(next, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, minDate, maxDate, disabledDates, showTodayButton, visibleMonth);
    }

    /// Returns a copy registering a single-date change listener.
    public Calendar onChange(Consumer<@Nullable LocalDate> listener) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue,
                Objects.requireNonNull(listener, "listener"), initialRange, rangeValue, onRangeChange,
                minDate, maxDate, disabledDates, showTodayButton, visibleMonth);
    }

    /// Returns a copy registering a date-range change listener.
    public Calendar onRangeChange(Consumer<@Nullable DateRange> listener) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, Objects.requireNonNull(listener, "listener"),
                minDate, maxDate, disabledDates, showTodayButton, visibleMonth);
    }

    /// Returns a copy setting the inclusive minimum selectable date.
    public Calendar minDate(@Nullable LocalDate min) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, min, maxDate, disabledDates, showTodayButton, visibleMonth);
    }

    /// Returns a copy setting the inclusive maximum selectable date.
    public Calendar maxDate(@Nullable LocalDate max) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, minDate, max, disabledDates, showTodayButton, visibleMonth);
    }

    /// Returns a copy setting a custom disabled-date predicate.
    public Calendar disabledDates(Predicate<LocalDate> predicate) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, minDate, maxDate, Objects.requireNonNull(predicate, "predicate"),
                showTodayButton, visibleMonth);
    }

    /// Returns a copy toggling the footer Today shortcut button.
    public Calendar showTodayButton(boolean enabled) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, minDate, maxDate, disabledDates, enabled, visibleMonth);
    }

    /// Returns a copy setting the initial displayed month.
    public Calendar visibleMonth(YearMonth month) {
        return new Calendar(modifiers, rangeMode, initialDate, dateValue, onChange, initialRange,
                rangeValue, onRangeChange, minDate, maxDate, disabledDates, showTodayButton,
                Objects.requireNonNull(month, "month"));
    }

    @Override
    protected Widget createWidget() {
        CalendarWidget calendar;
        if (rangeMode) {
            calendar = rangeValue != null
                    ? CalendarWidget.rangeControlled(rangeValue, Objects.requireNonNull(onRangeChange))
                    : CalendarWidget.range(initialRange);
            if (rangeValue == null && onRangeChange != null) calendar.onRangeChange(onRangeChange);
        } else {
            calendar = dateValue != null
                    ? CalendarWidget.controlled(dateValue, Objects.requireNonNull(onChange))
                    : CalendarWidget.of(initialDate);
            if (dateValue == null && onChange != null) calendar.onChange(onChange);
        }
        if (minDate != null) calendar.minDate(minDate);
        if (maxDate != null) calendar.maxDate(maxDate);
        if (disabledDates != null) calendar.disabledDates(disabledDates);
        if (showTodayButton != null) calendar.showTodayButton(showTodayButton);
        if (visibleMonth != null) calendar.visibleMonth(visibleMonth);
        return calendar;
    }
}
