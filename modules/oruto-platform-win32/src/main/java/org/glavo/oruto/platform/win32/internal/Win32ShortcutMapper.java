package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;

/// Win32 MOD_* flags with auto-repeat suppressed and explicit HID-to-VK translation.
@NotNullByDefault
public record Win32ShortcutMapper(int modifiers, int vk) {
    /// Converts portable event bits and maps USB HID shortcut keys to Win32 virtual keys.
    public static Win32ShortcutMapper map(GlobalShortcut value) {
        int m = value.modifiersMask();
        return new Win32ShortcutMapper(0x4000 | (m & 10) | (m & 1) << 2 | (m & 4) >> 2, virtualKey(value.key()));
    }

    /// Returns the Win32 `VK_*` constant corresponding to {@code key}.
    public static int virtualKey(ShortcutKey key) {
        int hid = key.hidUsageCode();
        if (hid >= 0x04 && hid <= 0x1D) return 'A' + (hid - 0x04);
        if (hid >= 0x1E && hid <= 0x26) return '1' + (hid - 0x1E);
        if (hid == 0x27) return '0';
        if (hid >= 0x3A && hid <= 0x45) return 0x70 + (hid - 0x3A); // F1..F12
        if (hid >= 0x68 && hid <= 0x73) return 0x7C + (hid - 0x68); // F13..F24
        if (hid >= 0x59 && hid <= 0x61) return 0x61 + (hid - 0x59); // Numpad 1..9
        if (hid == 0x62) return 0x60; // Numpad 0
        return switch (key) {
            case SPACE -> 32;
            case ENTER -> 13;
            case ESCAPE -> 27;
            case TAB -> 9;
            case BACKSPACE -> 8;
            case DELETE -> 46;
            case INSERT -> 45;
            case HOME -> 36;
            case END -> 35;
            case PAGE_UP -> 33;
            case PAGE_DOWN -> 34;
            case LEFT -> 37;
            case RIGHT -> 39;
            case UP -> 38;
            case DOWN -> 40;
            case PRINT_SCREEN -> 44;
            case PAUSE -> 19;
            case CONTEXT_MENU -> 93;
            case MINUS -> 189;
            case EQUAL -> 187;
            case BRACKET_LEFT -> 219;
            case BRACKET_RIGHT -> 221;
            case BACKSLASH -> 220;
            case SEMICOLON -> 186;
            case QUOTE -> 222;
            case BACKQUOTE -> 192;
            case COMMA -> 188;
            case PERIOD -> 190;
            case SLASH -> 191;
            case NUMPAD_MULTIPLY -> 106;
            case NUMPAD_ADD -> 107;
            case NUMPAD_SUBTRACT -> 109;
            case NUMPAD_DECIMAL -> 110;
            case NUMPAD_DIVIDE -> 111;
            case MEDIA_PLAY_PAUSE -> 179;
            case MEDIA_STOP -> 178;
            case MEDIA_TRACK_NEXT -> 176;
            case MEDIA_TRACK_PREVIOUS -> 177;
            case AUDIO_VOLUME_MUTE -> 173;
            case AUDIO_VOLUME_DOWN -> 174;
            case AUDIO_VOLUME_UP -> 175;
            case BROWSER_BACK -> 166;
            case BROWSER_FORWARD -> 167;
            default -> throw new IllegalArgumentException(key.name());
        };
    }
}
