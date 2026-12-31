package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Translates evdev scan codes using the default XKB keymap when present.
@NotNullByDefault
final class KMSKeyboard implements AutoCloseable {
    /// XKB context.
    private MemorySegment context = NULL;
    /// Compiled layout.
    private MemorySegment keymap = NULL;
    /// Modifier and group state.
    private MemorySegment state = NULL;
    /// UTF-8 scratch storage.
    private final MemorySegment text;
    /// Modifier names in host bit order.
    private final @Unmodifiable List<MemorySegment> names;
    /// Key status for the layout-independent fallback.
    private final BitSet pressed = new BitSet();
    /// Current host modifiers.
    int mods;

    /// Initializes the default evdev layout.
    KMSKeyboard(Arena arena) {
        text = arena.allocate(128);
        names = List.of("Shift", "Control", "Mod1", "Mod4").stream().map(arena::allocateFrom).toList();
        if (!Library.XKB.available()) return;
        context = xkb_context_new.pointer(0);
        if (context.address() == 0) return;
        keymap = xkb_keymap_new_from_names.pointer(context, NULL, 0);
        reset();
    }

    /// Clears stuck modifiers after a seat switch.
    void reset() {
        pressed.clear();
        mods = 0;
        if (state.address() != 0) xkb_state_unref.run(state);
        if (keymap.address() != 0) state = xkb_state_new.pointer(keymap);
    }

    /// Derives physical key identity independently of the current text layout.
    HostKeyEvent key(int scan, boolean down) {
        int vk = evdev(scan);
        @Nullable String value = null;
        if (state.address() != 0) {
            int code = scan + 8;
            xkb_state_update_key.result(state, code, down ? 1 : 0);
            int sym = xkb_state_key_get_one_sym.result(state, code);
            if (vk == 0 && sym >= 'a' && sym <= 'z') vk = sym - 32;
            mods = 0;
            for (int i = 0; i < names.size(); i++)
                if (xkb_state_mod_name_is_active.result(state, names.get(i), 8) > 0) mods |= 1 << i;
            if (down && (mods & 14) == 0) {
                int n = xkb_state_key_get_utf8.result(state, code, text, text.byteSize());
                if (n > 0 && n < text.byteSize()) {
                    String utf8 = text.getString(0);
                    if (!Character.isISOControl(utf8.codePointAt(0))) value = utf8;
                }
            }
        } else {
            pressed.set(scan, down);
            mods = (pressed.get(42) || pressed.get(54) ? 1 : 0) | (pressed.get(29) || pressed.get(97) ? 2 : 0)
                    | (pressed.get(56) || pressed.get(100) ? 4 : 0) | (pressed.get(125) || pressed.get(126) ? 8 : 0);
            if (down && (mods & 14) == 0 && (vk == 32 || vk >= 48 && vk <= 57 || vk >= 65 && vk <= 90))
                value = Character.toString((mods & 1) == 0 ? Character.toLowerCase(vk) : vk);
        }
        return new HostKeyEvent(down ? HostKeyAction.DOWN : HostKeyAction.UP, vk, scan, value, mods,
                System.nanoTime(), 0, value, null, false);
    }

    /// Evdev scan code to the host virtual key namespace.
    private static int evdev(int code) {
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

    /// Releases the keymap after its state.
    @Override public void close() {
        if (state.address() != 0) xkb_state_unref.run(state);
        if (keymap.address() != 0) xkb_keymap_unref.run(keymap);
        if (context.address() != 0) xkb_context_unref.run(context);
    }
}
