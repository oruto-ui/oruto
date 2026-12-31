package org.glavo.oruto.theme.material3.component;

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
import org.glavo.oruto.widgets.DateRange;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3DatePickerWidget}.
@NotNullByDefault
public final class M3DatePicker extends AbstractWidgetSpec<M3DatePicker> {
    /// Presentation mode.
    private final M3DatePickerMode mode;
    /// Whether range mode is enabled.
    private final boolean rangeMode;
    /// Modal open signal.
    private final ReadableBooleanSignal open;
    /// Modal open change handler.
    private final Consumer<Boolean> onOpenChange;
    /// Authoritative single date signal.
    private final ReadableSignal<@Nullable LocalDate> singleValue;
    /// Single date confirm/change handler.
    private final Consumer<@Nullable LocalDate> onSingleCommit;
    /// Authoritative range signal.
    private final ReadableSignal<@Nullable DateRange> rangeValue;
    /// Range confirm/change handler.
    private final Consumer<@Nullable DateRange> onRangeCommit;
    /// Initial input mode.
    private final M3DatePickerInputMode initialInputMode;
    /// Whether Calendar↔Input toggle is shown.
    private final boolean allowInputModeToggle;
    /// Optional inclusive min date.
    private final @Nullable LocalDate minDate;
    /// Optional inclusive max date.
    private final @Nullable LocalDate maxDate;
    /// Optional custom disabled date predicate.
    private final @Nullable Predicate<LocalDate> disabledDates;
    /// Optional display/parse formatter.
    private final @Nullable DateTimeFormatter formatter;
    /// Optional supporting title.
    private final @Nullable String title;
    /// Confirm button label.
    private final String confirmLabel;
    /// Cancel button label.
    private final String cancelLabel;

    private M3DatePicker(
            WidgetModifiers modifiers, M3DatePickerMode mode, boolean rangeMode,
            ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
            ReadableSignal<@Nullable LocalDate> singleValue, Consumer<@Nullable LocalDate> onSingleCommit,
            ReadableSignal<@Nullable DateRange> rangeValue, Consumer<@Nullable DateRange> onRangeCommit,
            M3DatePickerInputMode initialInputMode, boolean allowInputModeToggle,
            @Nullable LocalDate minDate, @Nullable LocalDate maxDate,
            @Nullable Predicate<LocalDate> disabledDates, @Nullable DateTimeFormatter formatter,
            @Nullable String title, String confirmLabel, String cancelLabel) {
        super(modifiers);
        this.mode = Objects.requireNonNull(mode, "mode");
        this.rangeMode = rangeMode;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.singleValue = Objects.requireNonNull(singleValue, "singleValue");
        this.onSingleCommit = Objects.requireNonNull(onSingleCommit, "onSingleCommit");
        this.rangeValue = Objects.requireNonNull(rangeValue, "rangeValue");
        this.onRangeCommit = Objects.requireNonNull(onRangeCommit, "onRangeCommit");
        this.initialInputMode = Objects.requireNonNull(initialInputMode, "initialInputMode");
        this.allowInputModeToggle = allowInputModeToggle;
        this.minDate = minDate;
        this.maxDate = maxDate;
        this.disabledDates = disabledDates;
        this.formatter = formatter;
        this.title = title;
        this.confirmLabel = Objects.requireNonNull(confirmLabel, "confirmLabel");
        this.cancelLabel = Objects.requireNonNull(cancelLabel, "cancelLabel");
    }

    /// Creates a modal single-date picker spec.
    public static M3DatePicker modal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                     ReadableSignal<@Nullable LocalDate> value,
                                     Consumer<@Nullable LocalDate> onConfirm) {
        return new M3DatePicker(WidgetModifiers.EMPTY, M3DatePickerMode.MODAL, false,
                open, onOpenChange, value, onConfirm, Signal.of(null), _ -> {},
                M3DatePickerInputMode.CALENDAR, true, null, null, null, null, null, "OK", "Cancel");
    }

    /// Creates a docked single-date picker spec with outlined trigger field and popover.
    public static M3DatePicker docked(ReadableSignal<@Nullable LocalDate> value,
                                      Consumer<@Nullable LocalDate> onChange) {
        var stub = Signal.ofBoolean(false);
        return new M3DatePicker(WidgetModifiers.EMPTY, M3DatePickerMode.DOCKED, false,
                stub, stub::set, value, onChange, Signal.of(null), _ -> {},
                M3DatePickerInputMode.CALENDAR, true, null, null, null, null, null, "OK", "Cancel");
    }

    /// Creates an inline single-date picker spec.
    public static M3DatePicker inline(ReadableSignal<@Nullable LocalDate> value,
                                      Consumer<@Nullable LocalDate> onChange) {
        var stub = Signal.ofBoolean(false);
        return new M3DatePicker(WidgetModifiers.EMPTY, M3DatePickerMode.INLINE, false,
                stub, stub::set, value, onChange, Signal.of(null), _ -> {},
                M3DatePickerInputMode.CALENDAR, true, null, null, null, null, null, "OK", "Cancel");
    }

    /// Creates a modal inclusive date-range picker spec.
    public static M3DatePicker rangeModal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                          ReadableSignal<@Nullable DateRange> value,
                                          Consumer<@Nullable DateRange> onConfirm) {
        return new M3DatePicker(WidgetModifiers.EMPTY, M3DatePickerMode.MODAL, true,
                open, onOpenChange, Signal.of(null), _ -> {}, value, onConfirm,
                M3DatePickerInputMode.CALENDAR, true, null, null, null, null, null, "OK", "Cancel");
    }

    /// Creates an inline inclusive date-range picker spec.
    public static M3DatePicker rangeInline(ReadableSignal<@Nullable DateRange> value,
                                           Consumer<@Nullable DateRange> onChange) {
        var stub = Signal.ofBoolean(false);
        return new M3DatePicker(WidgetModifiers.EMPTY, M3DatePickerMode.INLINE, true,
                stub, stub::set, Signal.of(null), _ -> {}, value, onChange,
                M3DatePickerInputMode.CALENDAR, true, null, null, null, null, null, "OK", "Cancel");
    }

    /// Returns a copy setting the initial input mode.
    public M3DatePicker initialInputMode(M3DatePickerInputMode value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, Objects.requireNonNull(value, "value"), allowInputModeToggle,
                minDate, maxDate, disabledDates, formatter, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy enabling or hiding the Calendar↔Input toggle button.
    public M3DatePicker allowInputModeToggle(boolean value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, value,
                minDate, maxDate, disabledDates, formatter, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the inclusive minimum selectable date.
    public M3DatePicker minDate(@Nullable LocalDate value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                value, maxDate, disabledDates, formatter, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the inclusive maximum selectable date.
    public M3DatePicker maxDate(@Nullable LocalDate value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, value, disabledDates, formatter, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting a custom disabled-date predicate.
    public M3DatePicker disabledDates(@Nullable Predicate<LocalDate> predicate) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, predicate, formatter, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the date display/parse formatter.
    public M3DatePicker formatter(DateTimeFormatter value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, disabledDates, Objects.requireNonNull(value, "value"),
                title, confirmLabel, cancelLabel);
    }

    /// Returns a copy overriding the supporting title text.
    public M3DatePicker title(@Nullable String value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, disabledDates, formatter, value, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the confirm button label.
    public M3DatePicker confirmLabel(String value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, disabledDates, formatter, title,
                Objects.requireNonNull(value, "value"), cancelLabel);
    }

    /// Returns a copy setting the cancel button label.
    public M3DatePicker cancelLabel(String value) {
        return new M3DatePicker(modifiers, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, disabledDates, formatter, title, confirmLabel,
                Objects.requireNonNull(value, "value"));
    }

    @Override
    protected M3DatePicker withModifiers(WidgetModifiers next) {
        return new M3DatePicker(next, mode, rangeMode, open, onOpenChange, singleValue, onSingleCommit,
                rangeValue, onRangeCommit, initialInputMode, allowInputModeToggle,
                minDate, maxDate, disabledDates, formatter, title, confirmLabel, cancelLabel);
    }

    @Override
    protected Widget createWidget() {
        M3DatePickerWidget w;
        if (rangeMode) {
            w = mode == M3DatePickerMode.MODAL
                    ? M3DatePickerWidget.rangeModal(open, onOpenChange, rangeValue, onRangeCommit)
                    : M3DatePickerWidget.rangeInline(rangeValue, onRangeCommit);
        } else {
            w = switch (mode) {
                case MODAL -> M3DatePickerWidget.modal(open, onOpenChange, singleValue, onSingleCommit);
                case DOCKED -> M3DatePickerWidget.docked(singleValue, onSingleCommit);
                case INLINE -> M3DatePickerWidget.inline(singleValue, onSingleCommit);
            };
        }
        w.initialInputMode(initialInputMode)
                .allowInputModeToggle(allowInputModeToggle)
                .minDate(minDate)
                .maxDate(maxDate)
                .disabledDates(disabledDates)
                .title(title)
                .confirmLabel(confirmLabel)
                .cancelLabel(cancelLabel);
        if (formatter != null) w.formatter(formatter);
        return w;
    }
}
