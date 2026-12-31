package org.glavo.oruto.widgets.osk;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls when {@link OSKHostWidget} opens under {@link org.glavo.oruto.core.input.InputModality#GAMEPAD}.
@NotNullByDefault
public enum OSKGamepadTriggerMode {
    /// Focusing an editable control arms it without popping up the tray; pressing CONFIRM opens the keyboard.
    ON_CONFIRM,
    /// Opens the keyboard immediately when an editable control gains focus under gamepad modality.
    ON_FOCUS
}
