package org.glavo.oruto.terminal.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;

import static org.glavo.oruto.core.input.KeyEvent.*;

/// Xterm escape sequences with progressive kitty keyboard enhancements.
@NotNullByDefault
public final class VtKeyEncoder {
    /// Static encoder.
    private VtKeyEncoder() {}

    /// Converts Oruto modifier bits into the xterm offset encoding.
    private static int modifiers(int mask) {
        return 1 + (mask & SHIFT) + ((mask & ALT) >> 1) + ((mask & CTRL) << 1) + (mask & META);
    }

    /// Returns an empty string for keys left to the host's text input path.
    public static String encode(KeyEvent event, boolean application, int flags) {
        var key = event.physicalKey();
        int mask = event.modifiersMask();
        boolean release = event.action() == KeyAction.UP;
        if (release && (flags & 2) == 0) return "";
        int type = release ? 3 : event.action() == KeyAction.REPEAT ? 2 : 1;
        int mod = modifiers(mask);
        String params = Integer.toString(mod) + ((flags & 2) != 0 && type != 1 ? ":" + type : "");
        boolean modified = mod != 1 || (flags & 2) != 0 && type != 1;
        char suffix = switch (key) {
            case UP -> 'A';
            case DOWN -> 'B';
            case RIGHT -> 'C';
            case LEFT -> 'D';
            case HOME -> 'H';
            case END -> 'F';
            case F1 -> 'P';
            case F2 -> 'Q';
            case F3 -> 'R';
            case F4 -> 'S';
            default -> 0;
        };
        if (suffix != 0) {
            if (modified) return "\033[1;" + params + suffix;
            return (application || suffix >= 'P' ? "\033O" : "\033[") + suffix;
        }
        int tilde = switch (key) {
            case INSERT -> 2;
            case DELETE -> 3;
            case PAGE_UP -> 5;
            case PAGE_DOWN -> 6;
            case F5 -> 15;
            case F6 -> 17;
            case F7 -> 18;
            case F8 -> 19;
            case F9 -> 20;
            case F10 -> 21;
            case F11 -> 23;
            case F12 -> 24;
            default -> 0;
        };
        if (tilde > 0) return "\033[" + tilde + (modified ? ";" + params : "") + "~";
        int base = switch (key) {
            case ENTER -> 13;
            case TAB -> 9;
            case ESCAPE -> 27;
            case BACKSPACE -> 127;
            case SPACE -> 32;
            case PERIOD -> '.';
            case COMMA -> ',';
            case MINUS -> '-';
            case EQUAL -> '=';
            case BRACKET_LEFT -> '[';
            case BRACKET_RIGHT -> ']';
            case BACKSLASH -> '\\';
            case SEMICOLON -> ';';
            case QUOTE -> '\'';
            case BACKQUOTE -> '`';
            case SLASH -> '/';
            case F13 -> 57376;
            case F14 -> 57377;
            case F15 -> 57378;
            case F16 -> 57379;
            case F17 -> 57380;
            case F18 -> 57381;
            case F19 -> 57382;
            case F20 -> 57383;
            case F21 -> 57384;
            case F22 -> 57385;
            case F23 -> 57386;
            case F24 -> 57387;
            case SHIFT_LEFT -> 57441;
            case CONTROL_LEFT -> 57442;
            case ALT_LEFT -> 57443;
            case META_LEFT -> 57444;
            case SHIFT_RIGHT -> 57447;
            case CONTROL_RIGHT -> 57448;
            case ALT_RIGHT -> 57449;
            case META_RIGHT -> 57450;
            default -> key.ordinal() <= PhysicalKey.Z.ordinal() ? 'a' + key.ordinal()
                    : key.ordinal() <= PhysicalKey.DIGIT_9.ordinal() ? '0' + key.ordinal() - PhysicalKey.DIGIT_0.ordinal()
                    : 0;
        };
        String text = event.text() == null ? "" : event.text();
        if (base == 0 && !text.isEmpty()) base = Character.toLowerCase(text.codePointAt(0));
        if (base == 0 || base >= 57441 && base <= 57444 && (flags & 8) == 0) return "";
        boolean control = (mask & CTRL) != 0, alt = (mask & ALT) != 0;
        boolean shifted = (mask & SHIFT) != 0;
        if ((flags & 8) != 0 || (flags & 1) != 0 && (control || alt || (mask & META) != 0 || base == 27
                || shifted && (base < 32 || base == 127))) {
            String code = Integer.toString(base);
            if ((flags & 4) != 0 && shifted) {
                int other = text.isEmpty() ? Character.toUpperCase(base) : text.codePointAt(0);
                if (other != base) code += ":" + other;
            }
            return "\033[" + code + ";" + params + "u";
        }
        if (release) return "";
        if (key == PhysicalKey.TAB && shifted) return "\033[Z";
        if (control && base >= 'a' && base <= 'z') base -= 96;
        else if (control && base == 32) base = 0;
        else if (base >= 32 && base != 127) {
            if (!text.isEmpty()) return (alt ? "\033" : "") + text;
            if (!alt) return "";
            if (shifted) base = Character.toUpperCase(base);
        }
        return (alt ? "\033" : "") + Character.toString(base);
    }

    /// SGR mouse reports use one-based coordinates and modifier bits in the button field.
    public static String mouse(int button, int x, int y, boolean release, int mask) {
        int code = button | ((modifiers(mask) - 1 & 7) << 2);
        return "\033[<" + code + ";" + (x + 1) + ";" + (y + 1) + (release ? "m" : "M");
    }
}
