package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Most recently used input family.
@NotNullByDefault
@SuppressWarnings("exports")
public enum InputModality {
    /// Pointer or physical keyboard input.
    MOUSE_KEYBOARD,
    /// Direct touch contact.
    TOUCH,
    /// Controller buttons, analog sticks or semantic navigation.
    GAMEPAD
}
