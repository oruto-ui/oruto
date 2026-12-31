package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Active input interaction mode inside {@link M3DatePickerWidget}.
@NotNullByDefault
public enum M3DatePickerInputMode {
    /// Interactive month/year calendar matrix.
    CALENDAR,
    /// Keyboard-editable ISO/formatted date fields with live validation.
    INPUT
}
