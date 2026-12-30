package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.xdg.internal.xcb.XCBBindings.*;

/// X drawable shared by top levels and override-redirect popups.
@SuppressWarnings("restricted")
@NotNullByDefault
abstract class XCBSurface extends XDGSurface {
    /// Display owning this drawable.
    final XCBHost host;
    /// Server connection.
    final XCBBindings api;
    /// Window resource ID.
    final int id;
    /// Drawing context.
    private final int gc;
    /// Per-window drop transaction.
    final XDNDHandler xdnd;
    /// Mouse buttons currently held.
    private int buttons;
    /// Logical input clipping reapplied after a resize.
    private @Nullable @Unmodifiable List<Rect> regions;

    /// Allocates an unmapped window with the root visual.
    XCBSurface(XCBHost host, Size size) {
        super(host.loop, size, host.scale);
        this.host = host;
        api = host.api;
        id = api.id();
        gc = api.id();
        var extent = metrics().physicalSize();
        try (var a = Arena.ofConfined()) {
            int events = 0x7f | 1 << 15 | 1 << 17 | 1 << 21 | 1 << 22;
            // Bypass WM redirection until the top level is ready to map. Popups keep this flag.
            api.request("create_window", 0, id, api.root, 0, 0, extent.width(), extent.height(), 0,
                    1, 0, 0xa00, a.allocateFrom(JAVA_INT, 1, events));
            api.request("create_gc", gc, id, 0, MemorySegment.NULL);
        }
        xdnd = new XDNDHandler(this);
        host.windows.put(id, this);
    }

    /// Unsigned XID used by Vulkan WSI.
    @Override public long nativeHandle() { return Integer.toUnsignedLong(id); }
    /// Borrowed connection pointer.
    @Override public long nativeDisplayHandle() { return api.connection.address(); }
    /// Native presentation family.
    @Override public NativeSurfaceKind nativeSurfaceKind() { return NativeSurfaceKind.XCB_WINDOW; }

    /// Packs damage into ZPixmap stripes bounded by the server's maximum request size.
    @Override protected long presentPixels(MemorySegment pixels, int width, int height, IntDamageRegion area) {
        if (area.isEmpty()) return 0;
        int depth = u8(api.screen, 38);
        if (depth != 24 && depth != 32) throw new UnsupportedOperationException("XCB needs a 32-bpp visual");
        int max = Math.min(api.maxBytes, 1 << 20);
        for (var damage : area.rects()) upload(pixels, width, damage, depth, max);
        api.request("flush");
        return 0;
    }

    /// Uploads a single rectangle within the server's maximum request length.
    private void upload(MemorySegment pixels, int width, IntRect damage, int depth, int max) {
        try (var a = Arena.ofConfined()) {
            boolean direct = pixels.isNative() && damage.width() == width && 4L * width <= max;
            var scratch = direct ? MemorySegment.NULL
                    : a.allocate(Math.min(max, 4L * damage.width() * damage.height()), 4);
            for (int x = damage.x(); x < damage.right();) {
                int w = Math.min(damage.right() - x, max / 4);
                int stride = w * 4;
                for (int y = damage.y(); y < damage.bottom();) {
                    int rows = Math.min(damage.bottom() - y, max / stride);
                    if (!direct) {
                        for (int i = 0; i < rows; i++) {
                            MemorySegment.copy(pixels, ((long) (y + i) * width + x) * 4,
                                    scratch, (long) i * stride, stride);
                        }
                    }
                    var bytes = direct ? pixels.asSlice((long) y * stride, (long) rows * stride) : scratch;
                    api.request("put_image", 2, id, gc, w, rows, x, y, 0, depth, rows * stride, bytes);
                    y += rows;
                }
                x += w;
            }
        }
    }

    /// Selects a display-cached cursor.
    @Override protected void cursorChanged(CursorShape shape) {
        try (var a = Arena.ofConfined()) {
            api.request("change_window_attributes", id, 1 << 14, a.allocateFrom(JAVA_INT, host.cursor(shape)));
        }
    }

    /// Disables WM decorations for merged titlebars.
    @Override protected void decorationChanged(TitlebarMode mode) {
        api.words(id, "_MOTIF_WM_HINTS", api.atom("_MOTIF_WM_HINTS"), 2, 0, mode == TitlebarMode.MERGED ? 0 : 1, 0, 0);
    }

    /// Requests the above-normal EWMH layer.
    @Override protected void stackingChanged(boolean top) {
        api.message(api.root, id, "_NET_WM_STATE", top ? 1 : 0, api.atom("_NET_WM_STATE_ABOVE"), 0, 1);
    }

    /// SHAPE Rectangles request sent through libxcb without an extension library.
    @Override protected void inputChanged(@Nullable @Unmodifiable List<Rect> rectangles) {
        regions = rectangles;
        var ext = api.x.p("xcb_get_extension_data", api.connection, api.shape);
        if (ext.equals(MemorySegment.NULL) || u8(ext.reinterpret(32), 8) == 0) return;
        var size = metrics().logicalSize();
        var bounds = new Rect(0, 0, size.width(), size.height());
        var list = rectangles == null ? List.of(bounds) : rectangles;
        try (var a = Arena.ofConfined()) {
            var bytes = a.allocate(16L + 8L * list.size(), 4);
            bytes.set(JAVA_BYTE, 5, (byte) 2);
            bytes.set(JAVA_INT, 8, id);
            long offset = 16;
            for (var item : list) {
                var r = bounds.intersect(item);
                int x = Math.round(r.x() * host.scale), y = Math.round(r.y() * host.scale);
                bytes.set(JAVA_SHORT, offset, (short) x);
                bytes.set(JAVA_SHORT, offset + 2, (short) y);
                bytes.set(JAVA_SHORT, offset + 4, (short) (Math.round(r.maxX() * host.scale) - x));
                bytes.set(JAVA_SHORT, offset + 6, (short) (Math.round(r.maxY() * host.scale) - y));
                offset += 8;
            }
            var request = a.allocate(24, 8);
            request.set(JAVA_LONG, 0, 1);
            request.set(ADDRESS, 8, api.shape);
            request.set(JAVA_BYTE, 16, (byte) 1);
            request.set(JAVA_BYTE, 17, (byte) 1);
            // XCB reserves the preceding two iovecs for request headers.
            var iov = a.allocate(48, 8).asSlice(32);
            iov.set(ADDRESS, 0, bytes);
            iov.set(JAVA_LONG, 8, bytes.byteSize());
            api.request("send_request", 0, iov, request);
        }
    }

    /// Keeps the input mask clipped to the client extent, including before the first map.
    final void resizeClient(Size size) {
        if (metrics().logicalSize().equals(size)) return;
        updateMetrics(size, host.scale);
        if (!isClosed() && regions != null) inputChanged(regions);
    }

    /// Reads the current client extent, including requests newer than a queued ConfigureNotify.
    final Size clientSize() {
        var reply = api.reply("get_geometry", api.request("get_geometry", id));
        try {
            return new Size(u16(reply, 16) / host.scale, u16(reply, 18) / host.scale);
        } finally {
            api.free(reply);
        }
    }

    /// Handles geometry, mapping, pointer, focus and protocol events.
    void event(int type, MemorySegment e) {
        switch (type) {
            case 4, 5, 6, 7, 8 -> pointer(type, e);
            case 9, 10 -> {
                int mode = u8(e, 8);
                if (mode == 1 || mode == 2) return; // Grab and ungrab notifications.
                focused = type == 9;
                if (!focused) lock.setPointerLocked(false);
                events().onFocusChanged(focused);
            }
            case 28 -> {
                if (this instanceof XCBWindowSurface window && e.get(JAVA_INT, 8) == api.atom("_NET_WM_STATE"))
                    window.stateChanged();
            }
            case 12 -> { if (u16(e, 16) == 0) repaint(); }
            case 18, 19 -> {
                if (type == 18) lock.setPointerLocked(false);
                visible(type == 19);
            }
            case 22 -> {
                var extent = metrics().physicalSize();
                if (u16(e, 20) == extent.width() && u16(e, 22) == extent.height()) return;
                resizeClient(clientSize());
            }
            case 33 -> {
                int atom = e.get(JAVA_INT, 8);
                if (atom == api.atom("WM_PROTOCOLS") && e.get(JAVA_INT, 12) == api.atom("WM_DELETE_WINDOW")) {
                    events().onCloseRequested();
                } else xdnd.message(atom, e);
            }
            default -> { /* Unselected events. */ }
        }
    }

    /// Converts physical X input to logical Oruto pointer events.
    private void pointer(int type, MemorySegment e) {
        if (type == 6 && lock.isPointerLocked()) {
            relative(e);
            return;
        }
        float x = e.get(JAVA_SHORT, 24) / host.scale, y = e.get(JAVA_SHORT, 26) / host.scale;
        int detail = u8(e, 1);
        boolean scroll = type <= 5 && detail >= 4 && detail <= 7;
        if (scroll && type == 5) return;
        int button = type <= 5 && !scroll ? XDGKeymap.x11Button(detail) : 0;
        if (type == 4 && button == 1 && titlebarMode() == TitlebarMode.MERGED) {
            switch (hit(x, y)) {
                case CLIENT -> {}
                case DRAG_AREA -> {
                    api.request("ungrab_pointer", 0);
                    api.message(api.root, id, "_NET_WM_MOVERESIZE", e.get(JAVA_SHORT, 20), e.get(JAVA_SHORT, 22), 8, 1, 1);
                    return;
                }
                case MINIMIZE_BUTTON -> { api.message(api.root, id, "WM_CHANGE_STATE", 3); return; }
                case MAXIMIZE_BUTTON -> {
                    api.message(api.root, id, "_NET_WM_STATE", 2, api.atom("_NET_WM_STATE_MAXIMIZED_VERT"),
                            api.atom("_NET_WM_STATE_MAXIMIZED_HORZ"), 1);
                    return;
                }
                case CLOSE_BUTTON -> { events().onCloseRequested(); return; }
            }
        }
        if (type == 4) buttons |= button;
        if (type == 5) buttons &= ~button;
        var action = switch (type) {
            case 4 -> scroll ? HostPointerAction.SCROLL : HostPointerAction.DOWN;
            case 5 -> HostPointerAction.UP;
            case 7 -> HostPointerAction.ENTER;
            case 8 -> HostPointerAction.LEAVE;
            default -> HostPointerAction.MOVE;
        };
        float delta = scroll ? (detail % 2 == 0 ? -48f : 48f) : 0;
        events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                detail >= 6 ? delta : 0, detail < 6 ? delta : 0, button, buttons,
                XDGKeymap.modifiers(u16(e, 28)), System.nanoTime(),
                scroll ? HostScrollSource.WHEEL : HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false));
    }

    /// Releases the drawable after the application has retired the swapchain.
    @Override protected void destroy() {
        lock.setPointerLocked(false);
        host.windows.remove(id);
        api.request("free_gc", gc);
        api.request("destroy_window", id);
        api.request("flush");
    }

    /// Only the focused window can start a grab.
    private boolean focused;
    /// Last physical position, including synthetic center motion.
    private int lastX, lastY;
    /// Confirmed pointer grab.
    final PointerLockTracker lock = new PointerLockTracker(this::grab);

    /// Uses asynchronous pointer and keyboard modes so input remains live.
    private boolean grab(boolean enabled) {
        if (lock.isPointerLocked() == enabled) return true;
        if (enabled) {
            if (!focused || isClosed()) return false;
            var reply = api.reply("grab_pointer", api.request("grab_pointer", 0, id, 0x4c, 1, 1, id,
                    host.cursor(CursorShape.NONE), 0));
            try {
                if (u8(reply, 1) != 0) return false;
            } finally { api.free(reply); }
            var size = metrics().physicalSize();
            lastX = size.width() / 2;
            lastY = size.height() / 2;
            warp(lastX, lastY);
        } else {
            api.request("ungrab_pointer", 0);
            api.request("flush");
        }
        return lock.update(enabled);
    }

    /// Returns the pointer to the center of the drawable.
    private void warp(int x, int y) {
        api.request("warp_pointer", 0, id, 0, 0, 0, 0, x, y);
        api.request("flush");
    }

    /// Suppresses center events while preserving motion queued before each warp.
    private void relative(MemorySegment event) {
        var size = metrics().physicalSize();
        int cx = size.width() / 2, cy = size.height() / 2;
        int x = event.get(JAVA_SHORT, 24), y = event.get(JAVA_SHORT, 26);
        float dx = (x - lastX) / host.scale, dy = (y - lastY) / host.scale;
        lastX = x;
        lastY = y;
        if (x == cx && y == cy || dx == 0 && dy == 0) return;
        warp(cx, cy);
        events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                cx / host.scale, cy / host.scale, 0, 0, 0, buttons, XDGKeymap.modifiers(u16(event, 28)),
                System.nanoTime()).withRelativeDelta(dx, dy));
    }
}
