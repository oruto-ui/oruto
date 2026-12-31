package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Physical key identity and US fallback text without a native keyboard library.
@NotNullByDefault
public final class XDGKeymap {
    /// Evdev positions with US punctuation.
    private static final String PLAIN = "1234567890-=[];'`\\,./";
    /// Corresponding shifted glyphs.
    private static final String UPPER = "!@#$%^&*()_+{}:\"~|<>?";

    /// Static mappings only.
    private XDGKeymap() {}

    /// Evdev scan code to the host virtual key namespace.
    public static int evdev(int code) {
        if (code >= 2 && code <= 11) return "1234567890".charAt(code - 2);
        if (code >= 16 && code <= 25) return "QWERTYUIOP".charAt(code - 16);
        if (code >= 30 && code <= 38) return "ASDFGHJKL".charAt(code - 30);
        if (code >= 44 && code <= 50) return "ZXCVBNM".charAt(code - 44);
        if (code >= 59 && code <= 68) return code + 53;
        if (code == 87 || code == 88) return code + 35;
        return switch (code) {
            case 1 -> 27;
            case 14 -> 8;
            case 15 -> 9;
            case 28, 96 -> 13;
            case 29, 97 -> 17;
            case 42, 54 -> 16;
            case 56, 100 -> 18;
            case 51 -> 188;
            case 52 -> 190;
            case 57 -> 32;
            case 102 -> 36;
            case 103 -> 38;
            case 104 -> 33;
            case 105 -> 37;
            case 106 -> 39;
            case 107 -> 35;
            case 108 -> 40;
            case 109 -> 34;
            case 110 -> 45;
            case 111 -> 46;
            case 125 -> 91;
            case 126 -> 92;
            default -> 0;
        };
    }

    /// X keysym to host virtual key. Punctuation must not alias navigation keys.
    public static int keysym(int sym) {
        if (sym >= 'a' && sym <= 'z') return sym - 32;
        if (sym >= 'A' && sym <= 'Z' || sym >= '0' && sym <= '9') return sym;
        if (sym >= 0xffbe && sym <= 0xffc9) return 112 + sym - 0xffbe;
        return switch (sym) {
            case 0xff08 -> 8;
            case 0xff09, 0xfe20 -> 9;
            case 0xff0d, 0xff8d -> 13;
            case 0xff1b -> 27;
            case 32 -> 32;
            case ',' -> 188;
            case '.' -> 190;
            case 0xff50 -> 36;
            case 0xff51 -> 37;
            case 0xff52 -> 38;
            case 0xff53 -> 39;
            case 0xff54 -> 40;
            case 0xff55 -> 33;
            case 0xff56 -> 34;
            case 0xff57 -> 35;
            case 0xff63 -> 45;
            case 0xffff -> 46;
            case 0xffe1, 0xffe2 -> 16;
            case 0xffe3, 0xffe4 -> 17;
            case 0xffe9, 0xffea -> 18;
            case 0xffe7, 0xffeb -> 91;
            case 0xffe8, 0xffec -> 92;
            default -> 0;
        };
    }

    /// Conventional XKB Shift, Control, Mod1 and Mod4 bits to host modifiers.
    public static int modifiers(int state) {
        return (state & 1) | ((state & 12) >> 1) | ((state & 64) >> 3);
    }

    /// Evdev button codes to host button bits.
    public static int evdevButton(int code) {
        return code >= 0x110 && code <= 0x114 ? 1 << (code - 0x110) : 0;
    }

    /// Wheel buttons 4 through 7 are scroll axes and do not set held bits.
    public static int x11Button(int detail) {
        return switch (detail) {
            case 1 -> 1;
            case 2 -> 4;
            case 3 -> 2;
            case 8 -> 8;
            case 9 -> 16;
            default -> 0;
        };
    }

    /// Converts X keycodes and a state-selected keysym, or zero for the US fallback.
    public static HostKeyEvent x11Key(int code, int sym, int state, boolean down) {
        int scan = code - 8;
        int vk = keysym(sym);
        int mask = modifiers(state);
        int cp = (sym >>> 24) == 1 ? sym & 0xffffff : sym <= 255 ? sym : 0;
        @Nullable String text = null;
        if (down && (mask & 14) == 0) {
            if (sym == 0) text = fallback(scan, state);
            else if (Character.isValidCodePoint(cp) && !Character.isISOControl(cp)
                    && (cp < 0xd800 || cp > 0xdfff)) text = Character.toString(cp);
        }
        @Nullable String logical = (cp > 0 && Character.isValidCodePoint(cp) && !Character.isISOControl(cp)
                && (cp < 0xd800 || cp > 0xdfff)) ? Character.toString(cp) : null;
        boolean altGraph = (state & 0x80) != 0; // Mod5 / ISO_Level3_Shift
        return new HostKeyEvent(down ? HostKeyAction.DOWN : HostKeyAction.UP,
                vk == 0 ? evdev(scan) : vk, scan, text, mask, System.nanoTime(),
                0, logical, null, altGraph);
    }

    /// Applies Shift and Caps Lock only to printable keys.
    private static @Nullable String fallback(int code, int state) {
        int vk = evdev(code);
        if (vk >= 'A' && vk <= 'Z') {
            return Character.toString((state & 3) == 1 || (state & 3) == 2 ? vk : vk + 32);
        }
        if (vk == 32) return " ";
        int index = switch (code) {
            case 26, 27 -> code - 14;
            case 39, 40, 41 -> code - 25;
            case 43 -> 17;
            case 51, 52, 53 -> code - 33;
            default -> code >= 2 && code <= 13 ? code - 2 : -1;
        };
        return index < 0 ? null : Character.toString(((state & 1) == 0 ? PLAIN : UPPER).charAt(index));
    }
}
