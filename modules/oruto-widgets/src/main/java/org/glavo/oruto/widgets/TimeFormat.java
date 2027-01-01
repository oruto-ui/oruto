package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Clock display convention used by {@link TimePickerWidget} and {@link TimePicker}.
@NotNullByDefault
public enum TimeFormat {
    /// Follow the active {@code Environment.LOCALE} short time pattern.
    LOCALE_DEFAULT,
    /// Twelve-hour clock with an AM/PM period column.
    HOUR_12,
    /// Twenty-four-hour clock without an AM/PM column.
    HOUR_24
}
