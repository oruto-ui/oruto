package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.shortcut.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.xcb.XCBBindings.*;

/// One XCB display and its platform-thread event stream.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class XCBHost implements XDGDisplay, GlobalShortcutCapability {
    /// Passive key grabs by keycode and modifier mask.
    private final Map<Integer,Grab> grabs = new HashMap<>();
    /// Host lifetime.
    private boolean closed;

    /// Grabs all lock combinations atomically with rollback on BadAccess.
    @Override public CompletableFuture<@Nullable GlobalShortcutHandle> registerShortcut(GlobalShortcut s,Runnable action) {
        loop.check();
        if (closed) return CompletableFuture.completedFuture(null);
        int sym = XDGShortcutMapper.symbol(s.key());
        int code = Math.max(8, api.minKeycode);
        while (code<=api.maxKeycode && symbol(code,0)!=sym) code++;
        int mask = XDGShortcutMapper.modifiers(s.modifiersMask());
        if (code>api.maxKeycode || grabs.containsKey(code<<8|mask)) return CompletableFuture.completedFuture(null);
        var grab = new Grab(s,code,mask,Objects.requireNonNull(action));
        grabs.put(code<<8|mask,grab);
        for (int locks : LOCKS) {
            int cookie = api.request("grab_key_checked",0,api.root,mask|locks,code,1,1);
            var error = api.x.p("xcb_request_check",api.connection,cookie);
            if (error.address()!=0) {
                api.free(error);
                grab.close();
                return CompletableFuture.completedFuture(null);
            }
        }
        return CompletableFuture.completedFuture(grab);
    }

    /// Caps Lock and Num Lock permutations.
    private static final int @Unmodifiable [] LOCKS = {0,2,16,18};

    /// One passive chord on the root window.
    @NotNullByDefault
    private final class Grab implements GlobalShortcutHandle {
        /// Original request.
        final GlobalShortcut spec;
        /// X keycode and unlocked state.
        final int code, mask;
        /// Platform-thread callback.
        final Runnable action;
        /// Captures the matched hardware keycode.
        Grab(GlobalShortcut spec,int code,int mask,Runnable action) {
            this.spec=spec; this.code=code; this.mask=mask; this.action=action;
        }
        /// Requested chord.
        @Override public GlobalShortcut shortcut() { return spec; }
        /// Whether the root still owns this grab.
        @Override public boolean isActive() { return grabs.get(code<<8|mask)==this; }
        /// Releases all permutations.
        @Override public void close() {
            if (!grabs.remove(code<<8|mask,this)) return;
            for (int locks : LOCKS) api.request("ungrab_key",code,api.root,mask|locks);
            api.request("flush");
        }
    }

    /// Published desktop geometry.
    private final org.glavo.oruto.platform.xdg.internal.XDGDisplays topology = new org.glavo.oruto.platform.xdg.internal.XDGDisplays();

    /// Current output snapshot.
    @Override public org.glavo.oruto.platform.xdg.internal.XDGDisplays topology() { return topology; }

    /// SPI scheduling owner.
    final XDGEventLoop loop;
    /// Native connection.
    final XCBBindings api = new XCBBindings();
    /// Physical pixels per logical unit.
    final float scale;
    /// Live windows and popups.
    final Map<Integer, XCBSurface> windows = new HashMap<>();
    /// Selection owner independent of visible windows.
    final XCBSelection selection;
    /// Optional X11 PRIMARY selection owner for middle-click paste.
    private final XCBPrimarySelection primarySelection;

    /// Returns the X11 `XA_PRIMARY` selection handler.
    public XCBPrimarySelection primarySelection() {
        return primarySelection;
    }
    /// Cursor font shared across windows.
    private final int font;
    /// Allocated cursor handles.
    private final Map<CursorShape, Integer> cursors = new EnumMap<>(CursorShape.class);
    /// Keyboard mapping cache, invalidated by MappingNotify.
    private final Map<Integer, int[]> keymap = new HashMap<>();

    /// Exposes descriptors without opening DISPLAY.
    public static @Unmodifiable Map<String, String> signatures() {
        var map = new HashMap<>(CALLS);
        map.put("free", "vp");
        return Map.copyOf(map);
    }

    /// Connects and acquires display-local resources.
    public XCBHost(XDGEventLoop loop) {
        this.loop = loop;
        try {
            scale = scaleFactor();
            resizeRoot(u16(api.screen,20),u16(api.screen,22));
            api.request("change_window_attributes", api.root, 1 << 11, api.arena.allocateFrom(JAVA_INT,1 << 17));
            selection = new XCBSelection(this);
            primarySelection = new XCBPrimarySelection(this);
            font = api.id();
            api.request("open_font", font, 6, api.arena.allocateFrom("cursor"));
        } catch (Throwable t) {
            api.close();
            throw t;
        }
    }

    /// The X screen is one virtual drawable, including all connected heads.
    private void resizeRoot(int w, int h) {
        var bounds = new org.glavo.oruto.base.geometry.Rect(0,0,w/scale,h/scale);
        topology.update(List.of(new org.glavo.oruto.spi.host.DisplayInfo(Integer.toUnsignedLong(api.root),
                "X11", true, bounds, bounds, new org.glavo.oruto.base.geometry.IntRect(0, 0, w, h), scale,
                org.glavo.oruto.spi.host.DisplayCapabilities.DEFAULT)));
    }

    /// Prefers configured font DPI over physical screen size.
    private float scaleFactor() {
        var resources = new String(api.property(api.root, 23, 31, false), StandardCharsets.ISO_8859_1);
        for (String line : resources.split("\n")) {
            if (!line.startsWith("Xft.dpi:")) continue;
            try {
                float dpi = Float.parseFloat(line.substring(8).trim());
                if (dpi >= 48 && dpi <= 768) return dpi / 96;
            } catch (NumberFormatException ignored) { /* Use screen geometry. */ }
        }
        int mm = u16(api.screen, 24);
        return mm > 0 ? Math.clamp(u16(api.screen, 20) * 25.4f / mm / 96f, 1f, 4f) : 1f;
    }

    /// Builds a glyph cursor or an invisible one with a zero mask.
    int cursor(CursorShape shape) {
        return cursors.computeIfAbsent(shape, key -> {
            int glyph = XDGCursorMapper.x11(key);
            int id = api.id();
            if (glyph >= 0) {
                api.request("create_glyph_cursor", id, font, font, glyph, glyph + 1, 0, 0, 0, 65535, 65535, 65535);
            } else {
                int pixmap = api.id(), gc = api.id();
                api.request("create_pixmap", 1, pixmap, api.root, 1, 1);
                api.request("create_gc", gc, pixmap, 0, MemorySegment.NULL);
                api.request("put_image", 2, pixmap, gc, 1, 1, 0, 0, 0, 1, 4, api.arena.allocate(4));
                api.request("create_cursor", id, pixmap, pixmap, 0, 0, 0, 0, 0, 0, 0, 0);
                api.request("free_gc", gc);
                api.request("free_pixmap", pixmap);
            }
            return id;
        });
    }

    /// Reads the active keyboard group from the server keymap.
    private int symbol(int code, int state) {
        int[] symbols = keymap.computeIfAbsent(code, k -> {
            var r = api.reply("get_keyboard_mapping", api.request("get_keyboard_mapping", k, 1));
            try {
                int count = Math.min(u8(r, 1), r.get(JAVA_INT, 4));
                return r.reinterpret(32 + 4L * count).asSlice(32).toArray(JAVA_INT);
            } finally { api.free(r); }
        });
        if (symbols.length == 0) return 0;
        int group = ((state >> 13) & 3) * 2;
        if (group >= symbols.length || symbols[group] == 0) group = 0;
        int first = symbols[group];
        boolean shift = (state & 1) != 0;
        boolean unicode = (first >>> 24) == 1;
        boolean latinOrUnicode = first > 0 && (first < 0x100 || unicode);
        int cp = unicode ? first & 0xffffff : first;
        if (latinOrUnicode && Character.isLetter(cp) && (state & 2) != 0) shift = !shift;
        if (!shift) return first;
        if (group + 1 < symbols.length && symbols[group + 1] != 0) return symbols[group + 1];
        if (!latinOrUnicode) return first;
        int upper = Character.toUpperCase(cp);
        return unicode ? 0x01000000 | upper : upper;
    }

    /// Creates an initially unmapped top-level window.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        return new XCBWindowSurface(this, descriptor);
    }

    /// Socket polled alongside the wake pipe.
    @Override public int fd() { return api.request("get_file_descriptor"); }

    /// Delivers queued events and flushes outgoing requests before blocking.
    @Override public boolean prepare() {
        drain();
        api.request("flush");
        api.check();
        return false;
    }

    /// Dispatches newly readable packets.
    @Override public void dispatch(boolean readable, boolean writable) { if (readable) drain(); }

    /// Owns each event until dispatch finishes.
    private void drain() {
        for (;;) {
            var event = api.x.p("xcb_poll_for_event", api.connection);
            if (event.equals(MemorySegment.NULL)) break;
            try { route(event.reinterpret(32)); }
            catch (Throwable t) { loop.report(t); }
            finally { api.free(event); }
        }
        api.check();
    }

    /// Routes by the event-specific destination field.
    private void route(MemorySegment event) {
        int type = u8(event, 0) & 127;
        if (type == 0) {
            loop.report(new IllegalStateException("X11 error " + u8(event, 1) + " for request " + u8(event, 10)));
            return;
        }
        if (type == 22 && event.get(JAVA_INT,8) == api.root) {
            resizeRoot(u16(event,20),u16(event,22));
            return;
        }
        if (type == 2 && event.get(JAVA_INT,12)==api.root) {
            @Nullable var grab=grabs.get(u8(event,1)<<8 | (u16(event,28)&0xed));
            if (grab!=null) grab.action.run();
            return;
        }
        if (selection.notification(type, event)) return;
        if (type == 28) selection.propertyChanged(event);
        if (type == 34) { keymap.clear(); return; }
        if (type >= 29 && type <= 31) {
            if (!primarySelection.event(type, event)) {
                selection.event(type, event);
            }
            return;
        }
        int offset = type >= 2 && type <= 8 ? 12 : type == 22 || type == 18 || type == 19 ? 8 : 4;
        @Nullable var window = windows.get(event.get(JAVA_INT, offset));
        if (window == null) return;
        if (type == 2 || type == 3) {
            int code = u8(event, 1), state = u16(event, 28);
            int key = symbol(code, state);
            if (type == 2 && key == 0xff1b) window.lock.setPointerLocked(false);
            window.events().onKeyEvent(XDGKeymap.x11Key(code, key, state, type == 2));
        } else window.event(type, event);
    }

    /// Claims CLIPBOARD.
    @Override public void write(DataTransfer data) { selection.write(data); }
    /// Requests UTF-8 text asynchronously.
    @Override public CompletableFuture<DataTransfer> readAsync() { return selection.readAsync(); }
    /// Queries selection items asynchronously for per-format reads.
    @Override public CompletableFuture<org.glavo.oruto.spi.clipboard.AsyncDataTransfer> readItemsAsync() { return selection.readItemsAsync(); }
    /// Checks for an X selection owner.
    @Override public boolean hasFormat(String mime) { return selection.hasFormat(mime); }

    /// Disconnecting releases all server-side resources for this client.
    @Override public void close() {
        @Nullable RuntimeException first = null;
        try {
            for (var window : List.copyOf(windows.values())) {
                try {
                    window.close();
                } catch (RuntimeException failure) {
                    if (first == null) first = failure;
                    else first.addSuppressed(failure);
                }
            }
            closed = true;
            for (var grab : List.copyOf(grabs.values())) {
                try {
                    grab.close();
                } catch (RuntimeException failure) {
                    if (first == null) first = failure;
                    else first.addSuppressed(failure);
                }
            }
            primarySelection.close();
            selection.close();
        } finally {
            api.close();
        }
        if (first != null) throw first;
    }

    /// Observes changes from the native selection owner.
    @Override public void setChangeListener(@Nullable Runnable listener) { selection.setChangeListener(listener); }
}
