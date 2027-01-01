package org.glavo.oruto.theme.material3.component;

import java.time.LocalTime;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.TimeFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link M3TimePickerWidget}.
@NotNullByDefault
public final class M3TimePicker extends AbstractWidgetSpec<M3TimePicker> {
    /// Whether modal dialog mode is active.
    private final boolean modalMode;
    /// Open state signal (modal mode).
    private final ReadableBooleanSignal open;
    /// Open change callback (modal mode).
    private final Consumer<Boolean> onOpenChange;
    /// Authoritative time signal.
    private final ReadableSignal<LocalTime> value;
    /// Confirm/change handler.
    private final Consumer<LocalTime> onCommit;
    /// Clock format.
    private final TimeFormat format;
    /// Initial input mode.
    private final M3TimePickerInputMode initialInputMode;
    /// Whether Dial↔Input mode toggle is shown.
    private final boolean allowInputModeToggle;
    /// Minute snapping step (`1..30`).
    private final int minuteStep;
    /// Optional title override.
    private final @Nullable String title;
    /// Confirm button label.
    private final String confirmLabel;
    /// Cancel button label.
    private final String cancelLabel;

    private M3TimePicker(WidgetModifiers modifiers, boolean modalMode,
                         ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                         ReadableSignal<LocalTime> value, Consumer<LocalTime> onCommit,
                         TimeFormat format, M3TimePickerInputMode initialInputMode,
                         boolean allowInputModeToggle, int minuteStep,
                         @Nullable String title, String confirmLabel, String cancelLabel) {
        super(modifiers);
        this.modalMode = modalMode;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.value = Objects.requireNonNull(value, "value");
        this.onCommit = Objects.requireNonNull(onCommit, "onCommit");
        this.format = Objects.requireNonNull(format, "format");
        this.initialInputMode = Objects.requireNonNull(initialInputMode, "initialInputMode");
        this.allowInputModeToggle = allowInputModeToggle;
        this.minuteStep = Math.clamp(minuteStep, 1, 30);
        this.title = title;
        this.confirmLabel = Objects.requireNonNull(confirmLabel, "confirmLabel");
        this.cancelLabel = Objects.requireNonNull(cancelLabel, "cancelLabel");
    }

    /// Creates a modal time picker spec.
    public static M3TimePicker modal(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                     ReadableSignal<LocalTime> value, Consumer<LocalTime> onConfirm) {
        return new M3TimePicker(WidgetModifiers.EMPTY, true, open, onOpenChange, value, onConfirm,
                TimeFormat.HOUR_12, M3TimePickerInputMode.DIAL, true, 1, null, "OK", "Cancel");
    }

    /// Creates an inline embeddable time picker spec.
    public static M3TimePicker inline(ReadableSignal<LocalTime> value, Consumer<LocalTime> onChange) {
        var stub = Signal.ofBoolean(false);
        return new M3TimePicker(WidgetModifiers.EMPTY, false, stub, stub::set, value, onChange,
                TimeFormat.HOUR_12, M3TimePickerInputMode.DIAL, true, 1, null, "OK", "Cancel");
    }

    /// Returns a copy selecting `HOUR_12` or `HOUR_24`.
    /// Returns a copy selecting the shared {@link TimeFormat}.
    public M3TimePicker format(TimeFormat value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                Objects.requireNonNull(value, "value"), initialInputMode, allowInputModeToggle,
                minuteStep, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy selecting the legacy {@link M3TimeFormat}.
    @Deprecated(forRemoval = true)
    @SuppressWarnings("removal")
    public M3TimePicker format(M3TimeFormat value) {
        return format(Objects.requireNonNull(value, "value").toTimeFormat());
    }

    /// Returns a copy selecting the initial input mode (`DIAL` or `INPUT`).
    public M3TimePicker initialInputMode(M3TimePickerInputMode value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                format, Objects.requireNonNull(value, "value"), allowInputModeToggle,
                minuteStep, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy toggling visibility of the Dial↔Input button.
    public M3TimePicker allowInputModeToggle(boolean value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                format, initialInputMode, value, minuteStep, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the minute snapping step (`1..30`).
    public M3TimePicker minuteStep(int step) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, value, onCommit,
                format, initialInputMode, allowInputModeToggle, step, title, confirmLabel, cancelLabel);
    }

    /// Returns a copy overriding the supporting header title.
    public M3TimePicker title(@Nullable String value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                format, initialInputMode, allowInputModeToggle, minuteStep, value, confirmLabel, cancelLabel);
    }

    /// Returns a copy setting the confirm button label.
    public M3TimePicker confirmLabel(String value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                format, initialInputMode, allowInputModeToggle, minuteStep, title,
                Objects.requireNonNull(value, "value"), cancelLabel);
    }

    /// Returns a copy setting the cancel button label.
    public M3TimePicker cancelLabel(String value) {
        return new M3TimePicker(modifiers, modalMode, open, onOpenChange, this.value, onCommit,
                format, initialInputMode, allowInputModeToggle, minuteStep, title, confirmLabel,
                Objects.requireNonNull(value, "value"));
    }

    @Override
    protected M3TimePicker withModifiers(WidgetModifiers next) {
        return new M3TimePicker(next, modalMode, open, onOpenChange, value, onCommit,
                format, initialInputMode, allowInputModeToggle, minuteStep, title, confirmLabel, cancelLabel);
    }

    @Override
    protected Widget createWidget() {
        var picker = modalMode
                ? M3TimePickerWidget.modal(open, onOpenChange, value, onCommit)
                : M3TimePickerWidget.inline(value, onCommit);
        return picker.format(format)
                .initialInputMode(initialInputMode)
                .allowInputModeToggle(allowInputModeToggle)
                .minuteStep(minuteStep)
                .title(title)
                .confirmLabel(confirmLabel)
                .cancelLabel(cancelLabel);
    }
}
