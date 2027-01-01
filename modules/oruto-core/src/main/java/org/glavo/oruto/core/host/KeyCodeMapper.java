package org.glavo.oruto.core.host;

import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.jetbrains.annotations.NotNullByDefault;

/// Maps platform virtual key codes and USB HID usage codes to normalized {@link PhysicalKey} values.
@NotNullByDefault
final class KeyCodeMapper {
    /// Static mapping utilities only.
    private KeyCodeMapper() {}

    /// Resolves a {@link PhysicalKey} preferring normalized USB HID usage codes over virtual keys.
    static PhysicalKey physicalKey(HostKeyEvent event) {
        PhysicalKey fromHID = PhysicalKey.fromHIDUsageCode(event.hidUsageCode());
        return fromHID != PhysicalKey.UNKNOWN ? fromHID : physicalKey(event.virtualKeyCode());
    }

    /// Maps common virtual key codes independently of printable text.
    static PhysicalKey physicalKey(int code) {
        if (code >= 'A' && code <= 'Z') return PhysicalKey.values()[code - 'A'];
        if (code >= '0' && code <= '9') return PhysicalKey.values()[PhysicalKey.DIGIT_0.ordinal() + code - '0'];
        return switch (code) {
            case 8 -> PhysicalKey.BACKSPACE;
            case 9 -> PhysicalKey.TAB;
            case 13 -> PhysicalKey.ENTER;
            case 16 -> PhysicalKey.SHIFT_LEFT;
            case 17 -> PhysicalKey.CONTROL_LEFT;
            case 18 -> PhysicalKey.ALT_LEFT;
            case 19 -> PhysicalKey.PAUSE;
            case 20 -> PhysicalKey.CAPS_LOCK;
            case 27 -> PhysicalKey.ESCAPE;
            case 32 -> PhysicalKey.SPACE;
            case 33 -> PhysicalKey.PAGE_UP;
            case 34 -> PhysicalKey.PAGE_DOWN;
            case 35 -> PhysicalKey.END;
            case 36 -> PhysicalKey.HOME;
            case 37 -> PhysicalKey.LEFT;
            case 38 -> PhysicalKey.UP;
            case 39 -> PhysicalKey.RIGHT;
            case 40 -> PhysicalKey.DOWN;
            case 44 -> PhysicalKey.PRINT_SCREEN;
            case 45 -> PhysicalKey.INSERT;
            case 46 -> PhysicalKey.DELETE;
            case 91 -> PhysicalKey.META_LEFT;
            case 92 -> PhysicalKey.META_RIGHT;
            case 93 -> PhysicalKey.CONTEXT_MENU;
            case 96 -> PhysicalKey.NUMPAD_0;
            case 97 -> PhysicalKey.NUMPAD_1;
            case 98 -> PhysicalKey.NUMPAD_2;
            case 99 -> PhysicalKey.NUMPAD_3;
            case 100 -> PhysicalKey.NUMPAD_4;
            case 101 -> PhysicalKey.NUMPAD_5;
            case 102 -> PhysicalKey.NUMPAD_6;
            case 103 -> PhysicalKey.NUMPAD_7;
            case 104 -> PhysicalKey.NUMPAD_8;
            case 105 -> PhysicalKey.NUMPAD_9;
            case 106 -> PhysicalKey.NUMPAD_MULTIPLY;
            case 107 -> PhysicalKey.NUMPAD_ADD;
            case 109 -> PhysicalKey.NUMPAD_SUBTRACT;
            case 110 -> PhysicalKey.NUMPAD_DECIMAL;
            case 111 -> PhysicalKey.NUMPAD_DIVIDE;
            case 112 -> PhysicalKey.F1;
            case 113 -> PhysicalKey.F2;
            case 114 -> PhysicalKey.F3;
            case 115 -> PhysicalKey.F4;
            case 116 -> PhysicalKey.F5;
            case 117 -> PhysicalKey.F6;
            case 118 -> PhysicalKey.F7;
            case 119 -> PhysicalKey.F8;
            case 120 -> PhysicalKey.F9;
            case 121 -> PhysicalKey.F10;
            case 122 -> PhysicalKey.F11;
            case 123 -> PhysicalKey.F12;
            case 124 -> PhysicalKey.F13;
            case 125 -> PhysicalKey.F14;
            case 126 -> PhysicalKey.F15;
            case 127 -> PhysicalKey.F16;
            case 128 -> PhysicalKey.F17;
            case 129 -> PhysicalKey.F18;
            case 130 -> PhysicalKey.F19;
            case 131 -> PhysicalKey.F20;
            case 132 -> PhysicalKey.F21;
            case 133 -> PhysicalKey.F22;
            case 134 -> PhysicalKey.F23;
            case 135 -> PhysicalKey.F24;
            case 144 -> PhysicalKey.NUM_LOCK;
            case 145 -> PhysicalKey.SCROLL_LOCK;
            case 160 -> PhysicalKey.SHIFT_LEFT;
            case 161 -> PhysicalKey.SHIFT_RIGHT;
            case 162 -> PhysicalKey.CONTROL_LEFT;
            case 163 -> PhysicalKey.CONTROL_RIGHT;
            case 164 -> PhysicalKey.ALT_LEFT;
            case 165 -> PhysicalKey.ALT_RIGHT;
            case 166 -> PhysicalKey.BROWSER_BACK;
            case 167 -> PhysicalKey.BROWSER_FORWARD;
            case 168 -> PhysicalKey.BROWSER_REFRESH;
            case 169 -> PhysicalKey.BROWSER_STOP;
            case 170 -> PhysicalKey.BROWSER_SEARCH;
            case 171 -> PhysicalKey.BROWSER_FAVORITES;
            case 172 -> PhysicalKey.BROWSER_HOME;
            case 173 -> PhysicalKey.AUDIO_VOLUME_MUTE;
            case 174 -> PhysicalKey.AUDIO_VOLUME_DOWN;
            case 175 -> PhysicalKey.AUDIO_VOLUME_UP;
            case 176 -> PhysicalKey.MEDIA_TRACK_NEXT;
            case 177 -> PhysicalKey.MEDIA_TRACK_PREVIOUS;
            case 178 -> PhysicalKey.MEDIA_STOP;
            case 179 -> PhysicalKey.MEDIA_PLAY_PAUSE;
            case 186 -> PhysicalKey.SEMICOLON;
            case 187 -> PhysicalKey.EQUAL;
            case 188 -> PhysicalKey.COMMA;
            case 189 -> PhysicalKey.MINUS;
            case 190 -> PhysicalKey.PERIOD;
            case 191 -> PhysicalKey.SLASH;
            case 192 -> PhysicalKey.BACKQUOTE;
            case 219 -> PhysicalKey.BRACKET_LEFT;
            case 220 -> PhysicalKey.BACKSLASH;
            case 221 -> PhysicalKey.BRACKET_RIGHT;
            case 222 -> PhysicalKey.QUOTE;
            case 226 -> PhysicalKey.INTL_BACKSLASH;
            default -> PhysicalKey.UNKNOWN;
        };
    }
}
