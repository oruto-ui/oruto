package org.glavo.oruto.widgets.osk;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Action emitted when a keycap on an {@link OSKKeyboard} is activated.
@NotNullByDefault
public sealed interface OSKKeyAction permits OSKKeyAction.Text, OSKKeyAction.SwitchLayer, OSKKeyAction.Control {
    /// Deletes one grapheme backward.
    Control BACKSPACE = Control.BACKSPACE;
    /// Submits or inserts a newline.
    Control ENTER = Control.ENTER;
    /// Inserts a space or commits active preedit.
    Control SPACE = Control.SPACE;
    /// Inserts a tab or moves focus.
    Control TAB = Control.TAB;
    /// Toggles one-shot shift or locks uppercase on repeated tap.
    Control SHIFT = Control.SHIFT;
    /// Explicitly toggles locked uppercase mode.
    Control CAPS_LOCK = Control.CAPS_LOCK;
    /// Moves the caret one position left.
    Control MOVE_LEFT = Control.MOVE_LEFT;
    /// Moves the caret one position right.
    Control MOVE_RIGHT = Control.MOVE_RIGHT;
    /// Cycles to the next configured {@link OSKInputMethodEngine}.
    Control CYCLE_INPUT_METHOD = Control.CYCLE_INPUT_METHOD;
    /// Dismisses the enclosing {@link OSKHost}.
    Control DISMISS = Control.DISMISS;

    /// Printable text insertion (or input fed into the active {@link OSKInputMethodEngine}).
    @NotNullByDefault
    record Text(String value) implements OSKKeyAction {
        /// Rejects empty text payloads.
        public Text {
            Objects.requireNonNull(value);
            if (value.isEmpty()) {
                throw new IllegalArgumentException("Text key value must not be empty");
            }
        }
    }

    /// Switches the active keyboard layer to the given layer identifier.
    @NotNullByDefault
    record SwitchLayer(String layerId) implements OSKKeyAction {
        /// Rejects blank layer identifiers.
        public SwitchLayer {
            Objects.requireNonNull(layerId);
            if (layerId.isBlank()) {
                throw new IllegalArgumentException("Layer id must not be blank");
            }
        }
    }

    /// Non-character editing, modifier, or host-control keys.
    @NotNullByDefault
    enum Control implements OSKKeyAction {
        /// Deletes one character backward.
        BACKSPACE,
        /// Submits or inserts a newline.
        ENTER,
        /// Inserts a space or commits active preedit.
        SPACE,
        /// Inserts a tab character.
        TAB,
        /// One-shot shift (double tap / tap while shifted enables caps lock).
        SHIFT,
        /// Explicit caps-lock toggle.
        CAPS_LOCK,
        /// Caret left.
        MOVE_LEFT,
        /// Caret right.
        MOVE_RIGHT,
        /// Switches to the next configured input method engine.
        CYCLE_INPUT_METHOD,
        /// Hides the keyboard.
        DISMISS
    }
}
