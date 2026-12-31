package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;

/// XKB key symbols, X11 masks and portal trigger names.
@NotNullByDefault
public final class XDGShortcutMapper {
    /// Static translations.
    private XDGShortcutMapper() {}

    /// Accelerator syntax used by the desktop portal.
    public static String trigger(GlobalShortcut shortcut) {
        int m = shortcut.modifiersMask();
        var key = shortcut.key();
        return ((m&8)!=0?"LOGO+":"") + ((m&2)!=0?"CTRL+":"") + ((m&4)!=0?"ALT+":"")
                + ((m&1)!=0?"SHIFT+":"") + switch (key) {
            case PRINT_SCREEN -> "Print";
            case ENTER -> "Return";
            case BACKSPACE -> "BackSpace";
            case SPACE -> "space";
            case PAGE_UP -> "Page_Up";
            case PAGE_DOWN -> "Page_Down";
            default -> {
                int hid = key.hidUsageCode();
                if ((hid >= 0x04 && hid <= 0x1D) || (hid >= 0x1E && hid <= 0x27)) {
                    yield Character.toString(symbol(key));
                }
                yield key.name().charAt(0)+key.name().substring(1).toLowerCase(java.util.Locale.ROOT);
            }
        };
    }

    /// Unshifted keysym.
    public static int symbol(ShortcutKey key) {
        return switch (key) {
            case ENTER -> 0xff0d;
            case ESCAPE -> 0xff1b;
            case TAB -> 0xff09;
            case BACKSPACE -> 0xff08;
            case DELETE -> 0xffff;
            case INSERT -> 0xff63;
            case HOME -> 0xff50;
            case END -> 0xff57;
            case PAGE_UP -> 0xff55;
            case PAGE_DOWN -> 0xff56;
            case LEFT -> 0xff51;
            case UP -> 0xff52;
            case RIGHT -> 0xff53;
            case DOWN -> 0xff54;
            case PRINT_SCREEN -> 0xff61;
            case PAUSE -> 0xff13;
            case CONTEXT_MENU -> 0xff67;
            case MINUS -> '-';
            case EQUAL -> '=';
            case BRACKET_LEFT -> '[';
            case BRACKET_RIGHT -> ']';
            case BACKSLASH -> '\\';
            case SEMICOLON -> ';';
            case QUOTE -> '\'';
            case BACKQUOTE -> '`';
            case COMMA -> ',';
            case PERIOD -> '.';
            case SLASH -> '/';
            case NUMPAD_MULTIPLY -> 0xffaa;
            case NUMPAD_ADD -> 0xffab;
            case NUMPAD_SUBTRACT -> 0xffad;
            case NUMPAD_DECIMAL -> 0xffae;
            case NUMPAD_DIVIDE -> 0xffaf;
            case MEDIA_PLAY_PAUSE -> 0x1008ff14;
            case MEDIA_STOP -> 0x1008ff15;
            case MEDIA_TRACK_NEXT -> 0x1008ff17;
            case MEDIA_TRACK_PREVIOUS -> 0x1008ff16;
            case AUDIO_VOLUME_MUTE -> 0x1008ff12;
            case AUDIO_VOLUME_DOWN -> 0x1008ff11;
            case AUDIO_VOLUME_UP -> 0x1008ff13;
            case BROWSER_BACK -> 0x1008ff26;
            case BROWSER_FORWARD -> 0x1008ff27;
            default -> {
                int hid = key.hidUsageCode();
                if (hid >= 0x04 && hid <= 0x1D) yield 'a' + (hid - 0x04);
                if (hid >= 0x1E && hid <= 0x26) yield '1' + (hid - 0x1E);
                if (hid == 0x27) yield '0';
                if (hid >= 0x59 && hid <= 0x61) yield 0xffb1 + (hid - 0x59);
                if (hid == 0x62) yield 0xffb0;
                if (hid >= 0x3A && hid <= 0x45) yield 0xffbe + (hid - 0x3A);
                if (hid >= 0x68 && hid <= 0x73) yield 0xffca + (hid - 0x68);
                throw new IllegalArgumentException(key.name());
            }
        };
    }

    /// Shift, Control, Mod1 and Mod4.
    public static int modifiers(int mask) { return (mask&1) | ((mask&6)<<1) | ((mask&8)<<3); }
}
