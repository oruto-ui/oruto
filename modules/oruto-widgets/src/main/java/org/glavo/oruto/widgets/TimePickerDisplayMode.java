package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Visual presentation mode for {@link TimePicker} and {@link TimePickerWidget} selectors.
@NotNullByDefault
public enum TimePickerDisplayMode {
    /// Classic compact three-row vertical columns (default desktop behavior).
    COLUMNS,
    /// Inertial vertical {@link WheelPickerWidget} drum columns suited for touch and rotary devices.
    WHEEL
}
