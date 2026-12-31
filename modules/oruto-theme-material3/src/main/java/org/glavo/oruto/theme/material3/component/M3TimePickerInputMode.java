package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Active input interaction mode inside {@link M3TimePickerWidget}.
@NotNullByDefault
public enum M3TimePickerInputMode {
    /// Interactive radial clock dial.
    DIAL,
    /// Numeric keyboard input fields for hour and minute.
    INPUT
}
