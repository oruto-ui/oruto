package org.glavo.oruto.widgets.osk;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls when {@link OSKHost} automatically shows the on-screen keyboard on text focus.
@NotNullByDefault
public enum OSKTriggerPolicy {
    /// Opens automatically when the host surface does not provide a native IME (e.g., KMS or offscreen surfaces).
    AUTO_WHEN_NO_NATIVE_IME,
    /// Opens when the active input modality is touch or gamepad.
    TOUCH_OR_GAMEPAD,
    /// Always opens whenever an editable text control gains focus.
    ALWAYS,
    /// Opens and closes only when {@link OSKHost#show()} or {@link OSKHost#hide()} is called explicitly.
    MANUAL
}
