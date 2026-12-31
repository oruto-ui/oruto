package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;

/// Carbon virtual key and EventModifiers mapped directly from USB HID shortcut keys.
/// Print Screen uses the extended keyboard F13 key.
@NotNullByDefault
public record MacOSShortcutMapper(int keyCode, int modifiers) {
    /// Converts portable modifier bits and looks up the Carbon virtual key code in O(1).
    public static MacOSShortcutMapper map(GlobalShortcut s) {
        int m = s.modifiersMask();
        int flags = ((m & 1) << 9) | ((m & 2) << 11) | ((m & 4) << 9) | ((m & 8) << 5);
        return new MacOSShortcutMapper(carbonKeyCode(s.key()), flags);
    }

    /// Maps a {@link ShortcutKey} to its Carbon `kVK_*` key code.
    public static int carbonKeyCode(ShortcutKey key) {
        return switch (key) {
            case A -> 0;
            case S -> 1;
            case D -> 2;
            case F -> 3;
            case H -> 4;
            case G -> 5;
            case Z -> 6;
            case X -> 7;
            case C -> 8;
            case V -> 9;
            case B -> 11;
            case Q -> 12;
            case W -> 13;
            case E -> 14;
            case R -> 15;
            case Y -> 16;
            case T -> 17;
            case DIGIT_1 -> 18;
            case DIGIT_2 -> 19;
            case DIGIT_3 -> 20;
            case DIGIT_4 -> 21;
            case DIGIT_6 -> 22;
            case DIGIT_5 -> 23;
            case EQUAL -> 24;
            case DIGIT_9 -> 25;
            case DIGIT_7 -> 26;
            case MINUS -> 27;
            case DIGIT_8 -> 28;
            case DIGIT_0 -> 29;
            case BRACKET_RIGHT -> 30;
            case O -> 31;
            case U -> 32;
            case BRACKET_LEFT -> 33;
            case I -> 34;
            case P -> 35;
            case ENTER -> 36;
            case L -> 37;
            case J -> 38;
            case QUOTE -> 39;
            case K -> 40;
            case SEMICOLON -> 41;
            case BACKSLASH -> 42;
            case COMMA -> 43;
            case SLASH -> 44;
            case N -> 45;
            case M -> 46;
            case PERIOD -> 47;
            case TAB -> 48;
            case SPACE -> 49;
            case BACKQUOTE -> 50;
            case BACKSPACE -> 51;
            case ESCAPE -> 53;
            case F17 -> 64;
            case NUMPAD_DECIMAL -> 65;
            case NUMPAD_MULTIPLY -> 67;
            case NUMPAD_ADD -> 69;
            case AUDIO_VOLUME_UP -> 72;
            case AUDIO_VOLUME_DOWN -> 73;
            case AUDIO_VOLUME_MUTE -> 74;
            case NUMPAD_DIVIDE -> 75;
            case NUMPAD_SUBTRACT -> 78;
            case F18 -> 79;
            case F19 -> 80;
            case NUMPAD_0 -> 82;
            case NUMPAD_1 -> 83;
            case NUMPAD_2 -> 84;
            case NUMPAD_3 -> 85;
            case NUMPAD_4 -> 86;
            case NUMPAD_5 -> 87;
            case NUMPAD_6 -> 88;
            case NUMPAD_7 -> 89;
            case F20 -> 90;
            case NUMPAD_8 -> 91;
            case NUMPAD_9 -> 92;
            case F5 -> 96;
            case F6 -> 97;
            case F7 -> 98;
            case F3 -> 99;
            case F8 -> 100;
            case F9 -> 101;
            case F11 -> 103;
            case PRINT_SCREEN, F13 -> 105;
            case F16 -> 106;
            case F14 -> 107;
            case F10 -> 109;
            case F12 -> 111;
            case F15 -> 113;
            case INSERT -> 114;
            case HOME -> 115;
            case PAGE_UP -> 116;
            case DELETE -> 117;
            case F4 -> 118;
            case END -> 119;
            case F2 -> 120;
            case PAGE_DOWN -> 121;
            case F1 -> 122;
            case LEFT -> 123;
            case RIGHT -> 124;
            case DOWN -> 125;
            case UP -> 126;
            default -> throw new IllegalArgumentException(key.name());
        };
    }
}
