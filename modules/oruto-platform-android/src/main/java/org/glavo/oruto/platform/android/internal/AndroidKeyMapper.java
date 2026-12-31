package org.glavo.oruto.platform.android.internal;

import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Maps Android `AKEYCODE_*` and `AMETA_*` constants into Oruto host key and gamepad events.
@NotNullByDefault
public final class AndroidKeyMapper {
    /// Android `AKEY_EVENT_ACTION_DOWN`.
    public static final int ACTION_DOWN = 0;
    /// Android `AKEY_EVENT_ACTION_UP`.
    public static final int ACTION_UP = 1;
    /// Android `AKEY_EVENT_ACTION_MULTIPLE`.
    public static final int ACTION_MULTIPLE = 2;

    /// Android `AMETA_ALT_ON` and side-specific left/right masks.
    public static final int AMETA_ALT_ON = 0x02;
    /// Android `AMETA_ALT_LEFT_ON`.
    public static final int AMETA_ALT_LEFT_ON = 0x10;
    /// Android `AMETA_ALT_RIGHT_ON`.
    public static final int AMETA_ALT_RIGHT_ON = 0x20;
    /// Android `AMETA_SYM_ON`.
    public static final int AMETA_SYM_ON = 0x04;
    /// Android `AMETA_SHIFT_ON`.
    public static final int AMETA_SHIFT_ON = 0x01;
    /// Android `AMETA_SHIFT_LEFT_ON`.
    public static final int AMETA_SHIFT_LEFT_ON = 0x40;
    /// Android `AMETA_SHIFT_RIGHT_ON`.
    public static final int AMETA_SHIFT_RIGHT_ON = 0x80;
    /// Android `AMETA_CTRL_ON`.
    public static final int AMETA_CTRL_ON = 0x1000;
    /// Android `AMETA_CTRL_LEFT_ON`.
    public static final int AMETA_CTRL_LEFT_ON = 0x2000;
    /// Android `AMETA_CTRL_RIGHT_ON`.
    public static final int AMETA_CTRL_RIGHT_ON = 0x4000;
    /// Android `AMETA_META_ON`.
    public static final int AMETA_META_ON = 0x10000;
    /// Android `AMETA_META_LEFT_ON`.
    public static final int AMETA_META_LEFT_ON = 0x20000;
    /// Android `AMETA_META_RIGHT_ON`.
    public static final int AMETA_META_RIGHT_ON = 0x40000;
    /// Android flag marking dead combining accents in `KeyEvent.getUnicodeChar()`.
    private static final int COMBINING_ACCENT = 0x80000000;

    /// Static mapping helpers only.
    private AndroidKeyMapper() {}

    /// Converts Android `AMETA_*` combined and side-specific bits into Oruto modifier bits
    /// (`SHIFT=1`, `CTRL=2`, `ALT=4`, `META=8`).
    public static int mapModifiers(int metaState) {
        int mask = 0;
        if ((metaState & (AMETA_SHIFT_ON | AMETA_SHIFT_LEFT_ON | AMETA_SHIFT_RIGHT_ON)) != 0) mask |= 1;
        if ((metaState & (AMETA_CTRL_ON | AMETA_CTRL_LEFT_ON | AMETA_CTRL_RIGHT_ON)) != 0) mask |= 2;
        if ((metaState & (AMETA_ALT_ON | AMETA_ALT_LEFT_ON | AMETA_ALT_RIGHT_ON)) != 0) mask |= 4;
        if ((metaState & (AMETA_META_ON | AMETA_META_LEFT_ON | AMETA_META_RIGHT_ON)) != 0) mask |= 8;
        return mask;
    }

    /// Maps Android `AKEYCODE_*` values to the host virtual key namespace consumed by `WindowHostSession`.
    public static int mapVirtualKey(int keyCode) {
        if (keyCode >= 29 && keyCode <= 54) return 'A' + (keyCode - 29);
        if (keyCode >= 7 && keyCode <= 16) return '0' + (keyCode - 7);
        if (keyCode >= 144 && keyCode <= 153) return '0' + (keyCode - 144);
        if (keyCode >= 131 && keyCode <= 142) return 112 + (keyCode - 131);
        return switch (keyCode) {
            case 67 -> 8;          // AKEYCODE_DEL -> BACKSPACE
            case 61 -> 9;          // AKEYCODE_TAB -> TAB
            case 23, 66, 160 -> 13; // DPAD_CENTER, ENTER, NUMPAD_ENTER -> ENTER
            case 59, 60 -> 16;     // SHIFT_LEFT, SHIFT_RIGHT
            case 113, 114 -> 17;   // CTRL_LEFT, CTRL_RIGHT
            case 57, 58 -> 18;     // ALT_LEFT, ALT_RIGHT
            case 111 -> 27;        // ESCAPE
            case 62 -> 32;         // SPACE
            case 92 -> 33;         // PAGE_UP
            case 93 -> 34;         // PAGE_DOWN
            case 123 -> 35;        // MOVE_END
            case 122 -> 36;        // MOVE_HOME
            case 21 -> 37;         // DPAD_LEFT
            case 19 -> 38;         // DPAD_UP
            case 22 -> 39;         // DPAD_RIGHT
            case 20 -> 40;         // DPAD_DOWN
            case 124 -> 45;        // INSERT
            case 112 -> 46;        // FORWARD_DEL -> DELETE
            case 117, 118 -> 91;   // META_LEFT, META_RIGHT
            case 55 -> 188;        // COMMA
            case 56 -> 190;        // PERIOD
            default -> 0;
        };
    }

    /// Maps Android gamepad button key codes into [GamepadButton], returning null for non-gamepad keys.
    public static @Nullable GamepadButton mapGamepadButton(int keyCode) {
        return switch (keyCode) {
            case 96 -> GamepadButton.SOUTH;          // AKEYCODE_BUTTON_A
            case 97 -> GamepadButton.EAST;           // AKEYCODE_BUTTON_B
            case 99 -> GamepadButton.WEST;           // AKEYCODE_BUTTON_X
            case 100 -> GamepadButton.NORTH;         // AKEYCODE_BUTTON_Y
            case 102 -> GamepadButton.LEFT_SHOULDER; // AKEYCODE_BUTTON_L1
            case 103 -> GamepadButton.RIGHT_SHOULDER;// AKEYCODE_BUTTON_R1
            case 106 -> GamepadButton.LEFT_STICK;    // AKEYCODE_BUTTON_THUMBL
            case 107 -> GamepadButton.RIGHT_STICK;   // AKEYCODE_BUTTON_THUMBR
            case 108 -> GamepadButton.START;         // AKEYCODE_BUTTON_START
            case 109 -> GamepadButton.BACK;          // AKEYCODE_BUTTON_SELECT
            case 110 -> GamepadButton.GUIDE;         // AKEYCODE_BUTTON_MODE
            case 19 -> GamepadButton.DPAD_UP;        // AKEYCODE_DPAD_UP
            case 20 -> GamepadButton.DPAD_DOWN;      // AKEYCODE_DPAD_DOWN
            case 21 -> GamepadButton.DPAD_LEFT;      // AKEYCODE_DPAD_LEFT
            case 22 -> GamepadButton.DPAD_RIGHT;     // AKEYCODE_DPAD_RIGHT
            default -> null;
        };
    }

    /// Maps Android TV and remote control key codes to semantic {@link UINavigationAction} intents.
    public static @Nullable UINavigationAction mapRemoteNavigationAction(int keyCode) {
        return switch (keyCode) {
            case 19 -> UINavigationAction.UP;          // AKEYCODE_DPAD_UP
            case 20 -> UINavigationAction.DOWN;        // AKEYCODE_DPAD_DOWN
            case 21 -> UINavigationAction.LEFT;        // AKEYCODE_DPAD_LEFT
            case 22 -> UINavigationAction.RIGHT;       // AKEYCODE_DPAD_RIGHT
            case 23 -> UINavigationAction.CONFIRM;     // AKEYCODE_DPAD_CENTER
            case 4 -> UINavigationAction.CANCEL;       // AKEYCODE_BACK
            case 82 -> UINavigationAction.MENU;        // AKEYCODE_MENU
            case 92, 166 -> UINavigationAction.PAGE_PREV; // PAGE_UP / CHANNEL_UP
            case 93, 167 -> UINavigationAction.PAGE_NEXT; // PAGE_DOWN / CHANNEL_DOWN
            default -> null;
        };
    }

    /// Maps Android `AKEYCODE_*` values to normalized USB HID usage codes with distinct
    /// left/right modifiers, {@code F1}–{@code F12}, numpad, punctuation, and navigation keys.
    public static int mapHIDUsage(int keyCode) {
        if (keyCode >= 29 && keyCode <= 54) return 0x04 + (keyCode - 29); // A-Z
        if (keyCode >= 8 && keyCode <= 16) return 0x1E + (keyCode - 8);   // 1-9
        if (keyCode >= 131 && keyCode <= 142) return 0x3A + (keyCode - 131); // F1-F12
        if (keyCode >= 145 && keyCode <= 153) return 0x59 + (keyCode - 145); // Numpad 1-9
        return switch (keyCode) {
            case 7 -> 0x27;    // 0
            case 23 -> 0x28;   // DPAD_CENTER
            case 55 -> 0x36;   // COMMA
            case 56 -> 0x37;   // PERIOD
            case 57 -> 0xE2;   // ALT_LEFT
            case 58 -> 0xE6;   // ALT_RIGHT
            case 59 -> 0xE1;   // SHIFT_LEFT
            case 60 -> 0xE5;   // SHIFT_RIGHT
            case 61 -> 0x2B;   // TAB
            case 62 -> 0x2C;   // SPACE
            case 66 -> 0x28;   // ENTER
            case 67 -> 0x2A;   // DEL (Backspace)
            case 68 -> 0x35;   // GRAVE
            case 69 -> 0x2D;   // MINUS
            case 70 -> 0x2E;   // EQUALS
            case 71 -> 0x2F;   // LEFT_BRACKET
            case 72 -> 0x30;   // RIGHT_BRACKET
            case 73 -> 0x31;   // BACKSLASH
            case 74 -> 0x33;   // SEMICOLON
            case 75 -> 0x34;   // APOSTROPHE
            case 76 -> 0x38;   // SLASH
            case 82 -> 0x65;   // MENU
            case 92 -> 0x4B;   // PAGE_UP
            case 93 -> 0x4E;   // PAGE_DOWN
            case 111 -> 0x29;  // ESCAPE
            case 112 -> 0x4C;  // FORWARD_DEL
            case 113 -> 0xE0;  // CTRL_LEFT
            case 114 -> 0xE4;  // CTRL_RIGHT
            case 115 -> 0x39;  // CAPS_LOCK
            case 116 -> 0x47;  // SCROLL_LOCK
            case 117 -> 0xE3;  // META_LEFT
            case 118 -> 0xE7;  // META_RIGHT
            case 120 -> 0x46;  // SYSRQ
            case 121 -> 0x48;  // BREAK / PAUSE
            case 122 -> 0x4A;  // MOVE_HOME
            case 123 -> 0x4D;  // MOVE_END
            case 124 -> 0x49;  // INSERT
            case 19 -> 0x52;   // DPAD_UP
            case 20 -> 0x51;   // DPAD_DOWN
            case 21 -> 0x50;   // DPAD_LEFT
            case 22 -> 0x4F;   // DPAD_RIGHT
            case 143 -> 0x53;  // NUM_LOCK
            case 144 -> 0x62;  // NUMPAD_0
            case 154 -> 0x54;  // NUMPAD_DIVIDE
            case 155 -> 0x55;  // NUMPAD_MULTIPLY
            case 156 -> 0x56;  // NUMPAD_SUBTRACT
            case 157 -> 0x57;  // NUMPAD_ADD
            case 158 -> 0x63;  // NUMPAD_DOT
            case 159 -> 0x85;  // NUMPAD_COMMA
            case 160 -> 0x58;  // NUMPAD_ENTER
            case 161 -> 0x67;  // NUMPAD_EQUALS
            default -> 0;
        };
    }

    /// Converts an Android key callback payload into a [HostKeyEvent].
    public static HostKeyEvent toHostKeyEvent(int action, int keyCode, int unicodeChar, int metaState,
                                              int repeatCount, long eventTimeNanos) {
        var hostAction = action == ACTION_UP ? HostKeyAction.UP
                : repeatCount > 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        int modifiers = mapModifiers(metaState);
        @Nullable String text = null;
        if (hostAction != HostKeyAction.UP && (modifiers & 14) == 0 && (unicodeChar & COMBINING_ACCENT) == 0) {
            int cp = unicodeChar;
            if (cp > 0 && Character.isValidCodePoint(cp) && !Character.isISOControl(cp)) {
                text = Character.toString(cp);
            }
        }
        @Nullable String logical = (unicodeChar & COMBINING_ACCENT) == 0 && unicodeChar > 0
                && Character.isValidCodePoint(unicodeChar) && !Character.isISOControl(unicodeChar)
                ? Character.toString(unicodeChar) : null;
        boolean altGraph = (metaState & (AMETA_ALT_RIGHT_ON | AMETA_SYM_ON)) != 0;
        return new HostKeyEvent(hostAction, mapVirtualKey(keyCode), keyCode, text, modifiers, eventTimeNanos,
                mapHIDUsage(keyCode), logical, null, altGraph);
    }
}
