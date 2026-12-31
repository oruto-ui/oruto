package org.glavo.oruto.platform.macos.internal;

import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.jetbrains.annotations.*;

/// Device-independent translations of AppKit input codes.
@NotNullByDefault
public final class MacOSKeymap {
    /// Static translation only.
    private MacOSKeymap() {}
    /// Virtual keys indexed by Carbon scan code.
    private static final int @Unmodifiable [] KEYS = {
        65,83,68,70,72,71,90,88,67,86,0,66,81,87,69,82,
        89,84,49,50,51,52,54,53,187,57,55,189,56,48,221,79,
        85,219,73,80,13,76,74,222,75,186,220,188,191,78,77,190,
        9,32,192,8,13,27,92,91,16,20,18,17,16,18,17,0,
        128,110,0,106,0,107,0,144,175,174,173,111,13,0,109,129,
        130,187,96,97,98,99,100,101,102,103,131,104,105,0,0,0,
        116,117,118,114,119,120,0,122,0,124,127,125,0,121,0,123,
        0,126,45,36,33,46,115,35,113,34,112,37,39,40,38,0
    };
    /// Returns zero for unknown scan codes.
    public static int key(int code) { return code >= 0 && code < KEYS.length ? KEYS[code] : 0; }

    /// Converts a Carbon virtual key code into a normalized USB HID usage code
    /// (with distinct left/right modifiers, {@code F1}–{@code F20}, ISO/JIS, and numpad keys).
    public static int hidUsage(int carbonKeyCode) {
        return switch (carbonKeyCode) {
            case 0 -> 0x04;   // A
            case 1 -> 0x16;   // S
            case 2 -> 0x07;   // D
            case 3 -> 0x09;   // F
            case 4 -> 0x0B;   // H
            case 5 -> 0x0A;   // G
            case 6 -> 0x1D;   // Z
            case 7 -> 0x1B;   // X
            case 8 -> 0x06;   // C
            case 9 -> 0x19;   // V
            case 10 -> 0x64;  // ISO Section
            case 11 -> 0x05;  // B
            case 12 -> 0x14;  // Q
            case 13 -> 0x1A;  // W
            case 14 -> 0x08;  // E
            case 15 -> 0x15;  // R
            case 16 -> 0x1C;  // Y
            case 17 -> 0x17;  // T
            case 18 -> 0x1E;  // 1
            case 19 -> 0x1F;  // 2
            case 20 -> 0x20;  // 3
            case 21 -> 0x21;  // 4
            case 22 -> 0x23;  // 6
            case 23 -> 0x22;  // 5
            case 24 -> 0x2E;  // =
            case 25 -> 0x26;  // 9
            case 26 -> 0x24;  // 7
            case 27 -> 0x2D;  // -
            case 28 -> 0x25;  // 8
            case 29 -> 0x27;  // 0
            case 30 -> 0x30;  // ]
            case 31 -> 0x12;  // O
            case 32 -> 0x18;  // U
            case 33 -> 0x2F;  // [
            case 34 -> 0x0C;  // I
            case 35 -> 0x13;  // P
            case 36 -> 0x28;  // Return
            case 37 -> 0x0F;  // L
            case 38 -> 0x0D;  // J
            case 39 -> 0x34;  // '
            case 40 -> 0x0E;  // K
            case 41 -> 0x33;  // ;
            case 42 -> 0x31;  // \
            case 43 -> 0x36;  // ,
            case 44 -> 0x38;  // /
            case 45 -> 0x11;  // N
            case 46 -> 0x10;  // M
            case 47 -> 0x37;  // .
            case 48 -> 0x2B;  // Tab
            case 49 -> 0x2C;  // Space
            case 50 -> 0x35;  // `
            case 51 -> 0x2A;  // Delete (Backspace)
            case 53 -> 0x29;  // Escape
            case 54 -> 0xE7;  // Right Command
            case 55 -> 0xE3;  // Left Command
            case 56 -> 0xE1;  // Left Shift
            case 57 -> 0x39;  // Caps Lock
            case 58 -> 0xE2;  // Left Option
            case 59 -> 0xE0;  // Left Control
            case 60 -> 0xE5;  // Right Shift
            case 61 -> 0xE6;  // Right Option
            case 62 -> 0xE4;  // Right Control
            case 64 -> 0x6C;  // F17
            case 65 -> 0x63;  // Numpad .
            case 67 -> 0x55;  // Numpad *
            case 69 -> 0x57;  // Numpad +
            case 71 -> 0x53;  // Numpad Clear / NumLock
            case 72 -> 0x0C00E9; // Volume Up
            case 73 -> 0x0C00EA; // Volume Down
            case 74 -> 0x0C00E2; // Volume Mute
            case 75 -> 0x54;  // Numpad /
            case 76 -> 0x58;  // Numpad Enter
            case 78 -> 0x56;  // Numpad -
            case 79 -> 0x6D;  // F18
            case 80 -> 0x6E;  // F19
            case 81 -> 0x67;  // Numpad =
            case 82 -> 0x62;  // Numpad 0
            case 83 -> 0x59;  // Numpad 1
            case 84 -> 0x5A;  // Numpad 2
            case 85 -> 0x5B;  // Numpad 3
            case 86 -> 0x5C;  // Numpad 4
            case 87 -> 0x5D;  // Numpad 5
            case 88 -> 0x5E;  // Numpad 6
            case 89 -> 0x5F;  // Numpad 7
            case 90 -> 0x6F;  // F20
            case 91 -> 0x60;  // Numpad 8
            case 92 -> 0x61;  // Numpad 9
            case 93 -> 0x89;  // JIS Yen
            case 94 -> 0x87;  // JIS Underscore / IntlRo
            case 95 -> 0x85;  // Numpad Comma
            case 96 -> 0x3E;  // F5
            case 97 -> 0x3F;  // F6
            case 98 -> 0x40;  // F7
            case 99 -> 0x3C;  // F3
            case 100 -> 0x41; // F8
            case 101 -> 0x42; // F9
            case 102 -> 0x8B; // JIS Eisu / Non-Convert
            case 103 -> 0x44; // F11
            case 104 -> 0x88; // JIS Kana
            case 105 -> 0x68; // F13
            case 106 -> 0x6B; // F16
            case 107 -> 0x69; // F14
            case 109 -> 0x43; // F10
            case 110 -> 0x65; // Context Menu
            case 111 -> 0x45; // F12
            case 113 -> 0x6A; // F15
            case 114 -> 0x49; // Help / Insert
            case 115 -> 0x4A; // Home
            case 116 -> 0x4B; // Page Up
            case 117 -> 0x4C; // Forward Delete
            case 118 -> 0x3D; // F4
            case 119 -> 0x4D; // End
            case 120 -> 0x3B; // F2
            case 121 -> 0x4E; // Page Down
            case 122 -> 0x3A; // F1
            case 123 -> 0x50; // Left
            case 124 -> 0x4F; // Right
            case 125 -> 0x51; // Down
            case 126 -> 0x52; // Up
            default -> 0;
        };
    }
    /// Converts Shift, Control, Option and Command flags.
    public static int modifiers(long flags) { return (int) (flags >>> 17) & 15; }

    /// Terminal bits take precedence in a combined AppKit phase mask.
    public static HostScrollPhase scrollPhase(int phase) {
        if ((phase & 16) != 0) return HostScrollPhase.CANCELLED;
        if ((phase & 8) != 0) return HostScrollPhase.ENDED;
        if ((phase & 1) != 0) return HostScrollPhase.BEGAN;
        if ((phase & 6) != 0) return HostScrollPhase.CHANGED;
        return (phase & 32) != 0 ? HostScrollPhase.MAY_BEGIN : HostScrollPhase.NONE;
    }
}
