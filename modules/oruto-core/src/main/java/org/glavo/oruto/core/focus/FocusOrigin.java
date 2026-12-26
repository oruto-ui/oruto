package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// Cause of a focus transition.
@NotNullByDefault
@SuppressWarnings("exports")
public enum FocusOrigin {
    POINTER, KEYBOARD, GAMEPAD, PROGRAMMATIC, ACCESSIBILITY, WINDOW_RESTORE,
    /// Sequential rotary navigation.
    ENCODER;

    /// Window restoration uses the saved ring state instead.
    public boolean showsFocusRing() {
        return this == KEYBOARD || this == GAMEPAD || this == ENCODER || this == ACCESSIBILITY;
    }
}
