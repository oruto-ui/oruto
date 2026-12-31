package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;
import static org.glavo.oruto.spi.surface.HostPointerAction.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Pointer, keyboard and touch streams on the default seat.
@NotNullByDefault
final class WaylandSeat implements AutoCloseable {
    /// Native display.
    private final WaylandHost host;
    /// Keyboard layout and modifier state.
    final XDGKeyboard keyboard = new XDGKeyboard();
    /// Pointer proxy.
    private MemorySegment pointer = NULL;
    /// Frames are available since wl_pointer version five.
    private int pointerVersion;
    /// Axes belonging to the current pointer frame.
    private final WaylandScrollFrame scroll = new WaylandScrollFrame();
    /// Keyboard proxy.
    private MemorySegment keys = NULL;
    /// Touch proxy.
    private MemorySegment touch = NULL;
    /// Cursor theme extension.
    private MemorySegment shape = NULL;
    /// Last pointer focus and keyboard focus.
    private @Nullable WaylandSurface hover, focus;
    /// Last pointer location.
    private float x, y;
    /// Button state and enter serial.
    private int buttons, enter;
    /// Most recent user interaction serial.
    int serial;
    /// One contact per touch id.
    private final Map<Integer, Contact> contacts = new HashMap<>();

    /// Last touch location and target.
    @NotNullByDefault
    private record Contact(WaylandSurface surface, float x, float y) {}

    /// Listens for advertised seat capabilities.
    WaylandSeat(WaylandHost host) {
        this.host = host;
        var seat = host.global("wl_seat");
        if (seat.address() != 0) host.listen(seat, (op, a) -> {
            if (op != 0) return;
            int mask = number(a, 0);
            if ((mask & 1) != 0 && pointer.address() == 0) {
                pointer = host.create(seat, 0, "wl_pointer");
                pointerVersion = host.version(pointer);
                host.listen(pointer, this::pointer);
                var manager = host.global("wp_cursor_shape_manager_v1");
                if (manager.address() != 0) shape = host.create(manager, 1, "wp_cursor_shape_device_v1", pointer);
            }
            if ((mask & 2) != 0 && keys.address() == 0) {
                keys = host.create(seat, 1, "wl_keyboard");
                host.listen(keys, this::keyboard);
            }
            if ((mask & 4) != 0 && touch.address() == 0) {
                touch = host.create(seat, 2, "wl_touch");
                host.listen(touch, this::touch);
            }
            if (host.version(seat) < 3) return;
            if ((mask & 1) == 0 && pointer.address() != 0) {
                unlock();
                host.destroy(shape, 0);
                host.destroy(pointer, 1);
                pointer = shape = NULL;
                scroll.reset();
                hover = null;
                buttons = 0;
            }
            if ((mask & 2) == 0 && keys.address() != 0) {
                unlock();
                host.destroy(keys, 0);
                keys = NULL;
                focus = null;
            }
            if ((mask & 4) == 0 && touch.address() != 0) {
                host.destroy(touch, 0);
                touch = NULL;
                contacts.clear();
            }
        });
    }

    /// Only the serial of the most recent pointer enter authorizes cursor changes.
    void cursor(WaylandSurface target, CursorShape cursor) {
        if (target != hover || owner != null && owner.lock.isPointerLocked()) return;
        if (cursor == CursorShape.NONE) host.request(pointer, 0, enter, NULL, 0, 0);
        else if (shape.address() != 0) host.request(shape, 1, enter, XDGCursorMapper.wayland(cursor));
    }

    /// Converts 24.8 fixed-point coordinates to logical pixels.
    private static float fixed(MemorySegment args, int n) { return number(args, n) / 256f; }

    /// Dispatches pointer focus, motion, buttons and continuous axes.
    private void pointer(int op, MemorySegment a) {
        if (op == 0) {
            scroll.reset();
            enter = number(a, 0);
            hover = host.surfaces.get(object(a, 1).address());
            x = fixed(a, 2);
            y = fixed(a, 3);
            if (hover != null) cursor(hover, hover.cursor());
        }
        if (hover == null || hover.isClosed()) return;
        int button = 0;
        HostPointerAction action;
        switch (op) {
            case 0 -> action = ENTER;
            case 1 -> { unlock(); action = LEAVE; }
            case 2 -> {
                x = fixed(a, 1);
                y = fixed(a, 2);
                action = MOVE;
            }
            case 3 -> {
                serial = number(a, 0);
                button = XDGKeymap.evdevButton(number(a, 2));
                action = number(a, 3) == 1 ? DOWN : UP;
                if (action == DOWN && hover instanceof WaylandWindowSurface w && w.caption(serial, x, y, button)) return;
                buttons = action == DOWN ? buttons | button : buttons & ~button;
            }
            case 4 -> {
                scroll.axis(number(a, 1), fixed(a, 2));
                if (pointerVersion < 5) flushScroll();
                return;
            }
            case 5 -> {
                flushScroll();
                return;
            }
            case 6 -> {
                scroll.source(number(a, 0));
                return;
            }
            case 7 -> {
                scroll.stop();
                return;
            }
            default -> { return; }
        }
        hover.events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y, 0, 0,
                button, buttons, keyboard.modifiers(), System.nanoTime()));
        if (op == 1) {
            scroll.reset();
            hover = null;
        }
    }

    /// Publishes a combined sample on frame boundaries or immediately on older seats.
    private void flushScroll() {
        @Nullable var event = scroll.finish(x, y, buttons, keyboard.modifiers());
        if (event != null && hover != null) hover.events().onPointerEvent(event);
    }

    /// Resolves keycodes with the compositor's keymap.
    private void keyboard(int op, MemorySegment a) {
        switch (op) {
            case 0 -> keyboard.keymap(number(a, 0), number(a, 1), number(a, 2));
            case 1 -> {
                focus = host.surfaces.get(object(a, 1).address());
                if (focus != null) focus.events().onFocusChanged(true);
            }
            case 2 -> {
                unlock();
                if (focus != null && !focus.isClosed()) focus.events().onFocusChanged(false);
                focus = null;
            }
            case 3 -> {
                serial = number(a, 0);
                if (number(a, 2) == 1 && number(a, 3) != 0) unlock();
                var event = keyboard.key(number(a, 2), number(a, 3) != 0);
                if (focus != null && !focus.isClosed()) focus.events().onKeyEvent(event);
            }
            case 4 -> keyboard.updateMask(number(a, 1), number(a, 2), number(a, 3), number(a, 4));
            case 5 -> host.onKeyboardRepeatInfo(number(a, 0), number(a, 1));
        }
    }

    /// Captures each contact until its up or cancellation.
    private void touch(int op, MemorySegment a) {
        if (op == 4) {
            contacts.forEach((id, c) -> contact(id, c, CANCEL));
            contacts.clear();
        } else if (op <= 2) {
            int id = number(a, 3 - op);
            @Nullable var c = contacts.get(id);
            if (op == 0) {
                serial = number(a, 0);
                @Nullable var target = host.surfaces.get(object(a, 2).address());
                if (target == null) return;
                c = new Contact(target, fixed(a, 4), fixed(a, 5));
            }
            if (c == null) return;
            if (op == 2) c = new Contact(c.surface(), fixed(a, 2), fixed(a, 3));
            if (op == 1) contacts.remove(id);
            else contacts.put(id, c);
            contact(id, c, op == 0 ? DOWN : op == 1 ? UP : MOVE);
        }
    }

    /// Delivers a touch sample.
    private void contact(int id, Contact c, HostPointerAction action) {
        if (!c.surface().isClosed()) c.surface().events().onPointerEvent(new HostPointerEvent(id + 2,
                HostPointerKind.TOUCH, action, c.x(), c.y(), 0, 0, 1, action == DOWN || action == MOVE ? 1 : 0,
                keyboard.modifiers(), System.nanoTime()));
    }

    /// Releases the optional keymap.
    @Override public void close() { unlock(); keyboard.close(); }

    /// Pending or confirmed one-shot constraint.
    private @Nullable WaylandWindowSurface owner;
    /// Constraint proxy.
    private MemorySegment constraint = NULL;
    /// Relative motion subscription.
    private MemorySegment relative = NULL;

    /// Only one surface may constrain this seat at a time.
    boolean lock(WaylandWindowSurface target, boolean enabled) {
        if (!enabled) {
            if (owner == target) unlock();
            return true;
        }
        if (owner != null) return owner == target;
        var manager = host.global("zwp_pointer_constraints_v1");
        var motion = host.global("zwp_relative_pointer_manager_v1");
        if (target != hover || target != focus || pointer.address() == 0 || target.isClosed()
                || manager.address() == 0 || motion.address() == 0) return false;
        owner = target;
        try {
            constraint = host.create(manager, 1, "zwp_locked_pointer_v1", target.surface, pointer, NULL, 1);
            relative = host.create(motion, 1, "zwp_relative_pointer_v1", pointer);
            host.listen(constraint, (op, _) -> {
                if (owner != target) return;
                if (op == 0) {
                    cursor(target, CursorShape.NONE);
                    target.lock.update(true);
                } else unlock();
            });
            host.listen(relative, (_, a) -> {
                if (owner != target || !target.lock.isPointerLocked()) return;
                target.events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, MOVE, x, y, 0, 0,
                        0, buttons, keyboard.modifiers(), System.nanoTime()).withRelativeDelta(fixed(a, 4), fixed(a, 5)));
            });
            return true;
        } catch (RuntimeException failure) {
            unlock();
            throw failure;
        }
    }

    /// Cancels both pending and active constraints.
    private void unlock() {
        var target = owner;
        if (target == null) return;
        owner = null;
        host.destroy(relative, 0);
        host.destroy(constraint, 0);
        relative = constraint = NULL;
        cursor(target, target.cursor());
        target.lock.update(false);
    }
}
