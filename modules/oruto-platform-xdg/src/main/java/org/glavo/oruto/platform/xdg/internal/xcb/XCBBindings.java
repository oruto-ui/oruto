package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.platform.xdg.internal.XDGCall;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.util.Map.entry;

/// XCB calls on the 64-bit XDG ABI. Request cookies are single unsigned words.
@SuppressWarnings("restricted")
@NotNullByDefault
final class XCBBindings implements AutoCloseable {
    /// Signatures shared by the loader and native-image metadata.
    static final @Unmodifiable Map<String, String> CALLS = Map.ofEntries(
            entry("xcb_connect", "ppp"), entry("xcb_disconnect", "vp"),
            entry("xcb_get_image","ipbissssi"), entry("xcb_get_image_reply","ppip"),
            entry("xcb_get_geometry","ipi"), entry("xcb_get_geometry_reply","ppip"),
            entry("xcb_get_setup", "pp"), entry("xcb_screen_sizeof", "ip"),
            entry("xcb_connection_has_error", "ip"), entry("xcb_generate_id", "ip"),
            entry("xcb_get_file_descriptor", "ip"), entry("xcb_get_maximum_request_length", "ip"),
            entry("xcb_flush", "ip"), entry("xcb_poll_for_event", "pp"),
            entry("xcb_create_window", "ipbiissssssiip"), entry("xcb_destroy_window", "ipi"), entry("xcb_set_input_focus", "ipbii"),
            entry("xcb_map_window", "ipi"), entry("xcb_unmap_window", "ipi"),
            entry("xcb_configure_window", "ipisp"), entry("xcb_change_window_attributes", "ipiip"),
            entry("xcb_intern_atom", "ipbsp"), entry("xcb_intern_atom_reply", "ppip"),
            entry("xcb_change_property", "ipbiiibip"), entry("xcb_get_property", "ipbiiiii"),
            entry("xcb_get_property_reply", "ppip"), entry("xcb_get_property_value_length", "ip"),
            entry("xcb_create_gc", "ipiiip"), entry("xcb_free_gc", "ipi"),
            entry("xcb_put_image", "ipbiissssbbip"), entry("xcb_create_pixmap", "ipbiiss"),
            entry("xcb_free_pixmap", "ipi"), entry("xcb_create_cursor", "ipiiissssssss"),
            entry("xcb_open_font", "ipisp"), entry("xcb_close_font", "ipi"),
            entry("xcb_create_glyph_cursor", "ipiiissssssss"), entry("xcb_free_cursor", "ipi"),
            entry("xcb_set_selection_owner", "ipiii"), entry("xcb_get_selection_owner", "ipi"),
            entry("xcb_get_selection_owner_reply", "ppip"), entry("xcb_convert_selection", "ipiiiii"),
            entry("xcb_send_event", "ipbiip"), entry("xcb_ungrab_pointer", "ipi"),
            entry("xcb_grab_pointer", "ipbisbbiii"), entry("xcb_grab_pointer_reply", "ppip"),
            entry("xcb_warp_pointer", "ipiissssss"),
            entry("xcb_translate_coordinates", "ipiiss"), entry("xcb_translate_coordinates_reply", "ppip"),
            entry("xcb_grab_key_checked","ipbisbbb"), entry("xcb_ungrab_key","ipbis"),
            entry("xcb_request_check","ppi"),
            entry("xcb_get_keyboard_mapping", "ipbb"), entry("xcb_get_keyboard_mapping_reply", "ppip"),
            entry("xcb_get_extension_data", "ppp"), entry("xcb_send_request", "ipipp"));
    /// Lifetime of native symbols.
    final Arena arena = Arena.ofConfined();
    /// Platform allocator for replies and events.
    private final XDGCall libc;
    /// Client library.
    final XDGCall x;
    /// Owned connection.
    final MemorySegment connection;
    /// Interned atom IDs.
    private final Map<String, Integer> atoms = new HashMap<>();
    /// Display's selected root screen.
    final MemorySegment screen;
    /// Root drawable.
    final int root;
    /// Minimum and maximum keycodes advertised in the X server setup reply.
    final int minKeycode, maxKeycode;
    /// Bytes available after the PutImage header.
    final int maxBytes;
    /// Reusable extension key.
    final MemorySegment shape;

    /// Connects to DISPLAY and locates the selected screen in the setup reply.
    XCBBindings() {
        try {
            x = XDGCall.loadAny(arena, java.util.List.of("libxcb.so.1", "libxcb.so"), CALLS);
            libc = XDGCall.libc(Map.of("free", "vp"));
            var index = arena.allocate(JAVA_INT);
            connection = x.p("xcb_connect", NULL, index);
            if (connection.equals(NULL)) throw new IllegalStateException("Cannot connect to DISPLAY");
            try {
                check();
                var setup = x.p("xcb_get_setup", connection).reinterpret(40);
                minKeycode = u8(setup, 34);
                maxKeycode = u8(setup, 35);
                int n = index.get(JAVA_INT, 0);
                if (n < 0 || n >= u8(setup, 28)) throw new IllegalStateException("Unknown X screen");
                int offset = 40 + ((u16(setup, 24) + 3) & ~3) + 8 * u8(setup, 29);
                var data = setup.reinterpret(8L + 4L * u16(setup, 6));
                for (int i = 0; i < n; i++) offset += x.i("xcb_screen_sizeof", data.asSlice(offset));
                screen = data.asSlice(offset, 40);
                root = screen.get(JAVA_INT, 0);
                maxBytes = (int) Math.min(16 << 20, Integer.toUnsignedLong(request("get_maximum_request_length")) * 4 - 32);
                if (maxBytes < 4) throw new IllegalStateException("Invalid XCB request limit");
                shape = arena.allocate(16, 8);
                shape.set(ADDRESS, 0, arena.allocateFrom("SHAPE"));
            } catch (Throwable t) {
                x.v("xcb_disconnect", connection);
                throw t;
            }
        } catch (Throwable t) {
            arena.close();
            throw t;
        }
    }

    /// Reads a protocol byte.
    static int u8(MemorySegment data, int offset) { return Byte.toUnsignedInt(data.get(JAVA_BYTE, offset)); }

    /// Reads a protocol half-word.
    static int u16(MemorySegment data, int offset) { return Short.toUnsignedInt(data.get(JAVA_SHORT, offset)); }

    /// Fails on fatal transport errors.
    void check() {
        int error = request("connection_has_error");
        if (error != 0) throw new IllegalStateException("XCB connection error " + error);
    }

    /// Prepends the connection and returns a cookie or scalar.
    int request(String name, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = connection;
        System.arraycopy(args, 0, all, 1, args.length);
        return x.i("xcb_" + name, all);
    }

    /// Waits for an owned reply.
    MemorySegment reply(String name, int cookie) {
        var result = x.p("xcb_" + name + "_reply", connection, cookie, NULL);
        if (result.equals(NULL)) throw new IllegalStateException("Missing XCB reply for " + name);
        return result.reinterpret(32);
    }

    /// Releases XCB-allocated memory.
    void free(MemorySegment data) { libc.v("free", data); }

    /// Allocates an X resource name.
    int id() { return request("generate_id"); }

    /// Interns a constant ASCII protocol name.
    int atom(String name) {
        return atoms.computeIfAbsent(name, key -> {
            var result = reply("intern_atom", request("intern_atom", 0, key.length(), arena.allocateFrom(key)));
            try { return result.get(JAVA_INT, 8); }
            finally { free(result); }
        });
    }

    /// Replaces a word property.
    void words(int window, String name, int type, int... values) {
        try (var a = Arena.ofConfined()) {
            request("change_property", 0, window, atom(name), type, 32, values.length, a.allocateFrom(JAVA_INT, values));
        }
    }

    /// Replaces a byte property.
    void bytes(int window, int property, int type, byte[] values) {
        try (var a = Arena.ofConfined()) {
            request("change_property", 0, window, property, type, 8, values.length,
                    values.length == 0 ? NULL : a.allocateFrom(JAVA_BYTE, values));
        }
    }

    /// Reads a bounded property, refusing partial replies.
    byte[] property(int window, int property, int type, boolean delete) {
        var r = reply("get_property", request("get_property", delete ? 1 : 0, window, property, type, 0, 1 << 22));
        try {
            if (r.get(JAVA_INT, 8) != type || r.get(JAVA_INT, 12) != 0) return new byte[0];
            int size = x.i("xcb_get_property_value_length", r);
            return r.reinterpret(32L + size).asSlice(32).toArray(JAVA_BYTE);
        } finally { free(r); }
    }

    /// Converts local coordinates to a different drawable.
    int translate(int from, int to, int px, int py) {
        var r = reply("translate_coordinates", request("translate_coordinates", from, to, px, py));
        try { return (r.get(JAVA_SHORT, 12) << 16) | u16(r, 14); }
        finally { free(r); }
    }

    /// Sends a client message to the WM or another X11 client.
    void message(int destination, int window, String name, int... values) {
        try (var a = Arena.ofConfined()) {
            var event = a.allocate(32, 4);
            event.set(JAVA_BYTE, 0, (byte) 33);
            event.set(JAVA_BYTE, 1, (byte) 32);
            event.set(JAVA_INT, 4, window);
            event.set(JAVA_INT, 8, atom(name));
            for (int i = 0; i < values.length; i++) event.set(JAVA_INT, 12 + i * 4L, values[i]);
            request("send_event", 0, destination, destination == root ? 0x180000 : 0, event);
        }
    }

    /// Releases the connection before unloading XCB.
    @Override public void close() {
        x.v("xcb_disconnect", connection);
        arena.close();
    }
}
