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
    /// Modifier names in host bit order (plus Mod5 for AltGr).
    private final @Unmodifiable List<MemorySegment> names;
    /// Key status for the layout-independent fallback.
    private final BitSet pressed = new BitSet();
    /// Current host modifiers.
    int mods;

    /// Initializes the default evdev layout.
    KMSKeyboard(Arena arena) {
        text = arena.allocate(128);
        names = List.of("Shift", "Control", "Mod1", "Mod4", "Mod5").stream().map(arena::allocateFrom).toList();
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
        int vk = LinuxEvdevKeymap.virtualKey(scan);
        int hid = LinuxEvdevKeymap.hidUsage(scan);
        @Nullable String value = null;
        @Nullable String logical = null;
        @Nullable String shifted = null;
        boolean altGraph = false;
        if (state.address() != 0) {
            int code = scan + 8;
            xkb_state_update_key.result(state, code, down ? 1 : 0);
            int sym = xkb_state_key_get_one_sym.result(state, code);
            if (vk == 0 && sym >= 'a' && sym <= 'z') vk = sym - 32;
            mods = 0;
            for (int i = 0; i < 4; i++) {
                if (xkb_state_mod_name_is_active.result(state, names.get(i), 8) > 0) mods |= 1 << i;
            }
            altGraph = xkb_state_mod_name_is_active.result(state, names.get(4), 8) > 0;
            int cp = (sym >>> 24) == 1 ? sym & 0xffffff : sym <= 255 ? sym : 0;
            if (cp > 0 && Character.isValidCodePoint(cp) && !Character.isISOControl(cp)
                    && (cp < 0xd800 || cp > 0xdfff)) {
                logical = Character.toString(cp);
                if ((mods & 1) != 0) shifted = logical;
            }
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
            altGraph = pressed.get(100);
            if (vk == 32 || vk >= 48 && vk <= 57 || vk >= 65 && vk <= 90) {
                logical = Character.toString((mods & 1) == 0 ? Character.toLowerCase(vk) : vk);
                if (vk >= 65 && vk <= 90) shifted = Character.toString(vk);
                if (down && (mods & 14) == 0) value = logical;
            } else if (vk == 188) {
                logical = (mods & 1) == 0 ? "," : "<";
                shifted = "<";
                if (down && (mods & 14) == 0) value = logical;
            } else if (vk == 190) {
                logical = (mods & 1) == 0 ? "." : ">";
                shifted = ">";
                if (down && (mods & 14) == 0) value = logical;
            }
        }
        return new HostKeyEvent(down ? HostKeyAction.DOWN : HostKeyAction.UP, vk, scan, value, mods,
                System.nanoTime(), hid, logical, shifted, altGraph);
    }

    /// Releases the keymap after its state.
    @Override public void close() {
        if (state.address() != 0) xkb_state_unref.run(state);
        if (keymap.address() != 0) xkb_keymap_unref.run(keymap);
        if (context.address() != 0) xkb_context_unref.run(context);
    }
}
