package org.glavo.oruto.nativeinput.input;

import org.glavo.oruto.spi.surface.*;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java mappings from Linux {@code evdev} scan codes ({@code input-event-codes.h}) to
/// normalized USB HID usage codes (Page {@code 0x07}, or {@code 0x0C0000}-prefixed Consumer Page
/// {@code 0x0C}) and host virtual key codes.
@NotNullByDefault
public final class LinuxEvdevKeymap {
    /// Static mapping tables only.
    private LinuxEvdevKeymap() {}

    /// Converts a Linux {@code evdev} keycode to the common host virtual key namespace.
    /// Returns {@code 0} when unmapped.
    public static int virtualKey(int evdevCode) {
        if (evdevCode >= 2 && evdevCode <= 11) return "1234567890".charAt(evdevCode - 2);
        if (evdevCode >= 16 && evdevCode <= 25) return "QWERTYUIOP".charAt(evdevCode - 16);
        if (evdevCode >= 30 && evdevCode <= 38) return "ASDFGHJKL".charAt(evdevCode - 30);
        if (evdevCode >= 44 && evdevCode <= 50) return "ZXCVBNM".charAt(evdevCode - 44);
        if (evdevCode >= 59 && evdevCode <= 68) return 112 + evdevCode - 59; // F1-F10
        if (evdevCode == 87 || evdevCode == 88) return 122 + evdevCode - 87; // F11-F12
        if (evdevCode >= 183 && evdevCode <= 194) return 124 + evdevCode - 183; // F13-F24
        return switch (evdevCode) {
            case 1 -> 27;       // KEY_ESC
            case 12 -> 189;     // KEY_MINUS
            case 13 -> 187;     // KEY_EQUAL
            case 14 -> 8;       // KEY_BACKSPACE
            case 15 -> 9;       // KEY_TAB
            case 26 -> 219;     // KEY_LEFTBRACE
            case 27 -> 221;     // KEY_RIGHTBRACE
            case 28, 96 -> 13;  // KEY_ENTER, KEY_KPENTER
            case 29, 97 -> 17;  // KEY_LEFTCTRL, KEY_RIGHTCTRL
            case 39 -> 186;     // KEY_SEMICOLON
            case 40 -> 222;     // KEY_APOSTROPHE
            case 41 -> 192;     // KEY_GRAVE
            case 42, 54 -> 16;  // KEY_LEFTSHIFT, KEY_RIGHTSHIFT
            case 43 -> 220;     // KEY_BACKSLASH
            case 51 -> 188;     // KEY_COMMA
            case 52 -> 190;     // KEY_DOT
            case 53 -> 191;     // KEY_SLASH
            case 55 -> 106;     // KEY_KPASTERISK
            case 56, 100 -> 18; // KEY_LEFTALT, KEY_RIGHTALT
            case 57 -> 32;      // KEY_SPACE
            case 58 -> 20;      // KEY_CAPSLOCK
            case 69 -> 144;     // KEY_NUMLOCK
            case 70 -> 145;     // KEY_SCROLLLOCK
            case 71 -> 103;     // KEY_KP7
            case 72 -> 104;     // KEY_KP8
            case 73 -> 105;     // KEY_KP9
            case 74 -> 109;     // KEY_KPMINUS
            case 75 -> 100;     // KEY_KP4
            case 76 -> 101;     // KEY_KP5
            case 77 -> 102;     // KEY_KP6
            case 78 -> 107;     // KEY_KPPLUS
            case 79 -> 97;      // KEY_KP1
            case 80 -> 98;      // KEY_KP2
            case 81 -> 99;      // KEY_KP3
            case 82 -> 96;      // KEY_KP0
            case 83 -> 110;     // KEY_KPDOT
            case 98 -> 111;     // KEY_KPSLASH
            case 99 -> 44;      // KEY_SYSRQ
            case 102 -> 36;     // KEY_HOME
            case 103 -> 38;     // KEY_UP
            case 104 -> 33;     // KEY_PAGEUP
            case 105 -> 37;     // KEY_LEFT
            case 106 -> 39;     // KEY_RIGHT
            case 107 -> 35;     // KEY_END
            case 108 -> 40;     // KEY_DOWN
            case 109 -> 34;     // KEY_PAGEDOWN
            case 110 -> 45;     // KEY_INSERT
            case 111 -> 46;     // KEY_DELETE
            case 119 -> 19;     // KEY_PAUSE
            case 125 -> 91;     // KEY_LEFTMETA
            case 126 -> 92;     // KEY_RIGHTMETA
            case 127 -> 93;     // KEY_COMPOSE
            default -> 0;
        };
    }

    /// Converts a Linux {@code evdev} keycode into a normalized USB HID usage code with distinct
    /// left/right modifiers, {@code F1}–{@code F24}, ISO/JIS keys, numpad, and media/browser keys.
    /// Returns {@code 0} when unmapped.
    public static int hidUsage(int evdevCode) {
        if (evdevCode >= 2 && evdevCode <= 10) return 0x1E + evdevCode - 2; // 1-9
        if (evdevCode >= 59 && evdevCode <= 68) return 0x3A + evdevCode - 59; // F1-F10
        if (evdevCode >= 183 && evdevCode <= 194) return 0x68 + evdevCode - 183; // F13-F24
        return switch (evdevCode) {
            case 1 -> 0x29;   // KEY_ESC
            case 11 -> 0x27;  // KEY_0
            case 12 -> 0x2D;  // KEY_MINUS
            case 13 -> 0x2E;  // KEY_EQUAL
            case 14 -> 0x2A;  // KEY_BACKSPACE
            case 15 -> 0x2B;  // KEY_TAB
            case 16 -> 0x14;  // Q
            case 17 -> 0x1A;  // W
            case 18 -> 0x08;  // E
            case 19 -> 0x15;  // R
            case 20 -> 0x17;  // T
            case 21 -> 0x1C;  // Y
            case 22 -> 0x18;  // U
            case 23 -> 0x0C;  // I
            case 24 -> 0x12;  // O
            case 25 -> 0x13;  // P
            case 26 -> 0x2F;  // [
            case 27 -> 0x30;  // ]
            case 28 -> 0x28;  // Enter
            case 29 -> 0xE0;  // Control Left
            case 30 -> 0x04;  // A
            case 31 -> 0x16;  // S
            case 32 -> 0x07;  // D
            case 33 -> 0x09;  // F
            case 34 -> 0x0A;  // G
            case 35 -> 0x0B;  // H
            case 36 -> 0x0D;  // J
            case 37 -> 0x0E;  // K
            case 38 -> 0x0F;  // L
            case 39 -> 0x33;  // ;
            case 40 -> 0x34;  // '
            case 41 -> 0x35;  // `
            case 42 -> 0xE1;  // Shift Left
            case 43 -> 0x31;  // \
            case 44 -> 0x1D;  // Z
            case 45 -> 0x1B;  // X
            case 46 -> 0x06;  // C
            case 47 -> 0x19;  // V
            case 48 -> 0x05;  // B
            case 49 -> 0x11;  // N
            case 50 -> 0x10;  // M
            case 51 -> 0x36;  // ,
            case 52 -> 0x37;  // .
            case 53 -> 0x38;  // /
            case 54 -> 0xE5;  // Shift Right
            case 55 -> 0x55;  // Numpad *
            case 56 -> 0xE2;  // Alt Left
            case 57 -> 0x2C;  // Space
            case 58 -> 0x39;  // Caps Lock
            case 69 -> 0x53;  // Num Lock
            case 70 -> 0x47;  // Scroll Lock
            case 71 -> 0x5F;  // Numpad 7
            case 72 -> 0x60;  // Numpad 8
            case 73 -> 0x61;  // Numpad 9
            case 74 -> 0x56;  // Numpad -
            case 75 -> 0x5C;  // Numpad 4
            case 76 -> 0x5D;  // Numpad 5
            case 77 -> 0x5E;  // Numpad 6
            case 78 -> 0x57;  // Numpad +
            case 79 -> 0x59;  // Numpad 1
            case 80 -> 0x5A;  // Numpad 2
            case 81 -> 0x5B;  // Numpad 3
            case 82 -> 0x62;  // Numpad 0
            case 83 -> 0x63;  // Numpad .
            case 85 -> 0x94;  // KEY_ZENKAKUHANKAKU
            case 86 -> 0x64;  // KEY_102ND (ISO Intl Backslash)
            case 87 -> 0x44;  // F11
            case 88 -> 0x45;  // F12
            case 89 -> 0x87;  // KEY_RO (Intl Ro)
            case 90 -> 0x92;  // KEY_KATAKANA
            case 91 -> 0x93;  // KEY_HIRAGANA
            case 92 -> 0x8A;  // KEY_HENKAN (Convert)
            case 93 -> 0x88;  // KEY_KATAKANAHIRAGANA (Kana Mode)
            case 94 -> 0x8B;  // KEY_MUHENKAN (Non-Convert)
            case 96 -> 0x58;  // Numpad Enter
            case 97 -> 0xE4;  // Control Right
            case 98 -> 0x54;  // Numpad Divide
            case 99 -> 0x46;  // Print Screen
            case 100 -> 0xE6; // Alt Right / AltGr
            case 102 -> 0x4A; // Home
            case 103 -> 0x52; // Up
            case 104 -> 0x4B; // Page Up
            case 105 -> 0x50; // Left
            case 106 -> 0x4F; // Right
            case 107 -> 0x4D; // End
            case 108 -> 0x51; // Down
            case 109 -> 0x4E; // Page Down
            case 110 -> 0x49; // Insert
            case 111 -> 0x4C; // Delete
            case 113 -> 0x0C00E2; // Volume Mute
            case 114 -> 0x0C00EA; // Volume Down
            case 115 -> 0x0C00E9; // Volume Up
            case 117 -> 0x67;     // Numpad Equal
            case 119 -> 0x48;     // Pause
            case 121 -> 0x85;     // Numpad Comma
            case 122 -> 0x90;     // KEY_HANGEUL
            case 123 -> 0x91;     // KEY_HANJA
            case 124 -> 0x89;     // KEY_YEN (Intl Yen)
            case 125 -> 0xE3;     // Meta Left
            case 126 -> 0xE7;     // Meta Right
            case 127 -> 0x65;     // Context Menu
            case 158 -> 0x0C0224; // Browser Back
            case 159 -> 0x0C0225; // Browser Forward
            case 163 -> 0x0C00B5; // Media Next
            case 164 -> 0x0C00CD; // Media Play/Pause
            case 165 -> 0x0C00B6; // Media Prev
            case 166 -> 0x0C00B7; // Media Stop
            case 172 -> 0x0C0223; // Browser Home
            case 173 -> 0x0C0227; // Browser Refresh
            case 217 -> 0x0C0221; // Browser Search
            default -> 0;
        };
    }
}
