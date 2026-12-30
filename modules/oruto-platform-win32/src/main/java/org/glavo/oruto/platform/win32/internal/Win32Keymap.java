package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java mapping from Win32 Set-1 scancodes (with {@code E0} extended bit at bit 8)
/// to normalized USB HID usage codes (Page 0x07, or {@code 0x0C0000}-prefixed Consumer Page 0x0C).
@NotNullByDefault
public final class Win32Keymap {
    private Win32Keymap() {}

    /// Converts a Win32 {@code lParam} scancode ({@code (lParam >>> 16) & 0x1ff}) into a USB HID usage code.
    /// Returns {@code 0} when unmapped.
    public static int hidUsageFromSet1(int scan) {
        boolean ext = (scan & 0x100) != 0;
        int code = scan & 0xFF;
        if (ext) {
            return switch (code) {
                case 0x1C -> 0x58; // Numpad Enter
                case 0x1D -> 0xE4; // Control Right
                case 0x35 -> 0x54; // Numpad Divide
                case 0x37 -> 0x46; // Print Screen
                case 0x38 -> 0xE6; // Alt Right / AltGr
                case 0x47 -> 0x4A; // Home
                case 0x48 -> 0x52; // Up
                case 0x49 -> 0x4B; // Page Up
                case 0x4B -> 0x50; // Left
                case 0x4D -> 0x4F; // Right
                case 0x4F -> 0x4D; // End
                case 0x50 -> 0x51; // Down
                case 0x51 -> 0x4E; // Page Down
                case 0x52 -> 0x49; // Insert
                case 0x53 -> 0x4C; // Delete
                case 0x5B -> 0xE3; // Meta Left
                case 0x5C -> 0xE7; // Meta Right
                case 0x5D -> 0x65; // Context Menu
                case 0x10 -> 0x0C00B6; // Media Prev
                case 0x19 -> 0x0C00B5; // Media Next
                case 0x20 -> 0x0C00E2; // Volume Mute
                case 0x22 -> 0x0C00CD; // Media Play/Pause
                case 0x24 -> 0x0C00B7; // Media Stop
                case 0x2E -> 0x0C00EA; // Volume Down
                case 0x30 -> 0x0C00E9; // Volume Up
                case 0x32 -> 0x0C0223; // Browser Home
                case 0x65 -> 0x0C0221; // Browser Search
                case 0x66 -> 0x0C022A; // Browser Favorites
                case 0x67 -> 0x0C0227; // Browser Refresh
                case 0x68 -> 0x0C0226; // Browser Stop
                case 0x69 -> 0x0C0225; // Browser Forward
                case 0x6A -> 0x0C0224; // Browser Back
                default -> 0;
            };
        }
        return switch (code) {
            case 0x01 -> 0x29; // Escape
            case 0x02 -> 0x1E; // 1
            case 0x03 -> 0x1F; // 2
            case 0x04 -> 0x20; // 3
            case 0x05 -> 0x21; // 4
            case 0x06 -> 0x22; // 5
            case 0x07 -> 0x23; // 6
            case 0x08 -> 0x24; // 7
            case 0x09 -> 0x25; // 8
            case 0x0A -> 0x26; // 9
            case 0x0B -> 0x27; // 0
            case 0x0C -> 0x2D; // Minus
            case 0x0D -> 0x2E; // Equal
            case 0x0E -> 0x2A; // Backspace
            case 0x0F -> 0x2B; // Tab
            case 0x10 -> 0x14; // Q
            case 0x11 -> 0x1A; // W
            case 0x12 -> 0x08; // E
            case 0x13 -> 0x15; // R
            case 0x14 -> 0x17; // T
            case 0x15 -> 0x1C; // Y
            case 0x16 -> 0x18; // U
            case 0x17 -> 0x0C; // I
            case 0x18 -> 0x12; // O
            case 0x19 -> 0x13; // P
            case 0x1A -> 0x2F; // [
            case 0x1B -> 0x30; // ]
            case 0x1C -> 0x28; // Enter
            case 0x1D -> 0xE0; // Control Left
            case 0x1E -> 0x04; // A
            case 0x1F -> 0x16; // S
            case 0x20 -> 0x07; // D
            case 0x21 -> 0x09; // F
            case 0x22 -> 0x0A; // G
            case 0x23 -> 0x0B; // H
            case 0x24 -> 0x0D; // J
            case 0x25 -> 0x0E; // K
            case 0x26 -> 0x0F; // L
            case 0x27 -> 0x33; // ;
            case 0x28 -> 0x34; // '
            case 0x29 -> 0x35; // `
            case 0x2A -> 0xE1; // Shift Left
            case 0x2B -> 0x31; // \
            case 0x2C -> 0x1D; // Z
            case 0x2D -> 0x1B; // X
            case 0x2E -> 0x06; // C
            case 0x2F -> 0x19; // V
            case 0x30 -> 0x05; // B
            case 0x31 -> 0x11; // N
            case 0x32 -> 0x10; // M
            case 0x33 -> 0x36; // ,
            case 0x34 -> 0x37; // .
            case 0x35 -> 0x38; // /
            case 0x36 -> 0xE5; // Shift Right
            case 0x37 -> 0x55; // Numpad *
            case 0x38 -> 0xE2; // Alt Left
            case 0x39 -> 0x2C; // Space
            case 0x3A -> 0x39; // Caps Lock
            case 0x3B -> 0x3A; // F1
            case 0x3C -> 0x3B; // F2
            case 0x3D -> 0x3C; // F3
            case 0x3E -> 0x3D; // F4
            case 0x3F -> 0x3E; // F5
            case 0x40 -> 0x3F; // F6
            case 0x41 -> 0x40; // F7
            case 0x42 -> 0x41; // F8
            case 0x43 -> 0x42; // F9
            case 0x44 -> 0x43; // F10
            case 0x45 -> 0x53; // Num Lock
            case 0x46 -> 0x47; // Scroll Lock
            case 0x47 -> 0x5F; // Numpad 7
            case 0x48 -> 0x60; // Numpad 8
            case 0x49 -> 0x61; // Numpad 9
            case 0x4A -> 0x56; // Numpad -
            case 0x4B -> 0x5C; // Numpad 4
            case 0x4C -> 0x5D; // Numpad 5
            case 0x4D -> 0x5E; // Numpad 6
            case 0x4E -> 0x57; // Numpad +
            case 0x4F -> 0x59; // Numpad 1
            case 0x50 -> 0x5A; // Numpad 2
            case 0x51 -> 0x5B; // Numpad 3
            case 0x52 -> 0x62; // Numpad 0
            case 0x53 -> 0x63; // Numpad .
            case 0x56 -> 0x64; // ISO Intl Backslash
            case 0x57 -> 0x44; // F11
            case 0x58 -> 0x45; // F12
            case 0x59 -> 0x67; // Numpad =
            case 0x64 -> 0x68; // F13
            case 0x65 -> 0x69; // F14
            case 0x66 -> 0x6A; // F15
            case 0x67 -> 0x6B; // F16
            case 0x68 -> 0x6C; // F17
            case 0x69 -> 0x6D; // F18
            case 0x6A -> 0x6E; // F19
            case 0x6B -> 0x6F; // F20
            case 0x6C -> 0x70; // F21
            case 0x6D -> 0x71; // F22
            case 0x6E -> 0x72; // F23
            case 0x76 -> 0x73; // F24
            case 0x70 -> 0x88; // Kana Mode
            case 0x73 -> 0x87; // Intl Ro
            case 0x79 -> 0x8A; // Convert
            case 0x7B -> 0x8B; // Non-Convert
            case 0x7D -> 0x89; // Intl Yen
            case 0x7E -> 0x85; // Numpad Comma
            default -> 0;
        };
    }
}
