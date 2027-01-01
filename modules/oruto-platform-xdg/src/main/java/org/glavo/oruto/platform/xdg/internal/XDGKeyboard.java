package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.LinuxEvdevKeymap;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// A Wayland keyboard with an optional compositor-supplied XKB layout.
@NotNullByDefault
public final class XDGKeyboard implements AutoCloseable {
    /// Keymap file operations.
    private static final @Unmodifiable Map<String, String> LIBC = Map.of("pread", "lipll", "close", "ii");
    /// Functions used for XKB text and modifier state.
    private static final @Unmodifiable Map<String, String> XKB = Map.ofEntries(
            Map.entry("xkb_context_new", "pi"), Map.entry("xkb_context_unref", "vp"),
            Map.entry("xkb_keymap_new_from_string", "pppii"), Map.entry("xkb_keymap_unref", "vp"),
            Map.entry("xkb_state_new", "pp"), Map.entry("xkb_state_unref", "vp"),
            Map.entry("xkb_state_update_mask", "ipiiiiii"), Map.entry("xkb_state_mod_name_is_active", "ippi"),
            Map.entry("xkb_state_key_get_one_sym", "ipi"), Map.entry("xkb_state_key_get_utf8", "ipipl"));
    /// Lifetime of the library handles and reusable key text buffer.
    private final Arena arena = Arena.ofConfined();
    /// Owned keymap file descriptors must also be closed without XKB.
    private final XDGCall libc = XDGCall.libc(LIBC);
    /// Optional native keyboard operations.
    private final @Nullable XDGCall xkb;
    /// UTF-8 output including the terminator.
    private final MemorySegment buffer = arena.allocate(128);
    /// Modifier names in host mask order.
    private final MemorySegment @Unmodifiable [] names = {
            arena.allocateFrom("Shift"), arena.allocateFrom("Control"),
            arena.allocateFrom("Mod1"), arena.allocateFrom("Mod4")};
    /// Compiled state retains its keymap.
    private MemorySegment state = NULL;
    /// Last effective host modifiers.
    private int modifiers;
    /// Last compositor modifier bits for fallback text.
    private int rawMask;

    /// Descriptors for native image generation without loading libraries.
    public static @Unmodifiable Map<String, String> signatures() {
        var result = new HashMap<>(LIBC);
        result.putAll(XKB);
        return Map.copyOf(result);
    }

    /// Missing xkbcommon selects the evdev fallback.
    public XDGKeyboard() {
        @Nullable XDGCall library;
        try {
            library = XDGCall.loadAny(arena, java.util.List.of("libxkbcommon.so.0", "libxkbcommon.so"), XKB);
        } catch (IllegalArgumentException | UnsatisfiedLinkError missing) {
            library = null;
        }
        xkb = library;
    }

    /// Consumes a wl_keyboard.keymap descriptor, including unsupported formats.
    public void keymap(int format, int fd, int size) {
        try (var scratch = Arena.ofConfined()) {
            release();
            if (format != 1 || xkb == null || size < 1 || size > 16 * 1024 * 1024) return;
            var bytes = scratch.allocate(size);
            long at = 0;
            while (at < size) {
                long count = libc.l("pread", fd, bytes.asSlice(at), size - at, at);
                if (count <= 0) return;
                at += count;
            }
            if (bytes.get(JAVA_BYTE, size - 1) != 0) return;
            var context = xkb.p("xkb_context_new", 0);
            if (context.equals(NULL)) return;
            try {
                var map = xkb.p("xkb_keymap_new_from_string", context, bytes, 1, 0);
                if (map.equals(NULL)) return;
                try {
                    state = xkb.p("xkb_state_new", map);
                } finally {
                    xkb.v("xkb_keymap_unref", map);
                }
            } finally {
                xkb.v("xkb_context_unref", context);
            }
        } finally {
            libc.i("close", fd);
        }
    }

    /// Applies the compositor's authoritative modifier and layout masks.
    public void updateMask(int depressed, int latched, int locked, int group) {
        rawMask = depressed | latched | locked;
        if (xkb == null || state.equals(NULL)) {
            modifiers = XDGKeymap.modifiers(rawMask);
            return;
        }
        xkb.i("xkb_state_update_mask", state, depressed, latched, locked, 0, 0, group);
        modifiers = 0;
        for (int i = 0; i < names.length; i++) {
            if (xkb.i("xkb_state_mod_name_is_active", state, names[i], 8) > 0) modifiers |= 1 << i;
        }
    }

    /// Current host modifiers for keyboard and pointer input.
    public int modifiers() { return modifiers; }

    /// Resolves printable UTF-8 text on key down only.
    public HostKeyEvent key(int evdev, boolean down) {
        int code = evdev + 8;
        if (xkb == null || state.equals(NULL)) return XDGKeymap.x11Key(code, 0, rawMask, down);
        int sym = xkb.i("xkb_state_key_get_one_sym", state, code);
        int vk = XDGKeymap.keysym(sym);
        @Nullable String text = null;
        if (down && (modifiers & 14) == 0) {
            int count = xkb.i("xkb_state_key_get_utf8", state, code, buffer, buffer.byteSize());
            if (count > 0 && count < buffer.byteSize()) {
                String value = buffer.getString(0);
                if (!Character.isISOControl(value.codePointAt(0))) text = value;
            }
        }
        int cp = (sym >>> 24) == 1 ? sym & 0xffffff : sym <= 255 ? sym : 0;
        @Nullable String logical = Character.isValidCodePoint(cp) && !Character.isISOControl(cp)
                && cp > 0 && (cp < 0xd800 || cp > 0xdfff) ? Character.toString(cp) : null;
        @Nullable String shifted = (modifiers & 1) != 0 ? logical : null;
        boolean altGraph = (rawMask & 0x80) != 0; // Mod5 / ISO_Level3_Shift
        return new HostKeyEvent(down ? HostKeyAction.DOWN : HostKeyAction.UP,
                vk != 0 ? vk : LinuxEvdevKeymap.virtualKey(evdev), evdev, text, modifiers, System.nanoTime(),
                LinuxEvdevKeymap.hidUsage(evdev), logical, shifted, altGraph);
    }

    /// Retires a previous layout before a replacement.
    private void release() {
        if (xkb != null && !state.equals(NULL)) xkb.v("xkb_state_unref", state);
        state = NULL;
        rawMask = modifiers = 0;
    }

    /// Releases the layout and both library handles.
    @Override public void close() {
        if (!arena.scope().isAlive()) return;
        release();
        arena.close();
    }
}
