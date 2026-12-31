package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;
import static org.glavo.oruto.spi.surface.HostPointerAction.*;

/// Converts SDL events to Oruto's logical coordinates and virtual-key namespace.
@NotNullByDefault
public final class SDL3InputMapper {
    /// Touch devices may reuse finger IDs independently.
    @NotNullByDefault
    private record Contact(long device, long finger) {}

    /// Live touches for this window.
    private final Map<Contact, Integer> fingers = new HashMap<>();
    /// Proximate pens for this window.
    private final Map<Integer, Pen> pens = new HashMap<>();
    /// Next stable pen identity.
    private int nextPen = 1000;
    /// Currently depressed mouse buttons.
    private int buttons;
    /// Last known mouse coordinate for boundary events.
    private float mouseX;
    /// Last known mouse coordinate for boundary events.
    private float mouseY;

    /// Starts with no active contacts.
    public SDL3InputMapper() {}

    /// Layout-independent USB scancodes take precedence over key symbols.
    public static int virtualKey(int scan, int key) {
        if (scan >= SCANCODE_A && scan <= SCANCODE_Z) return 'A' + scan - SCANCODE_A;
        if (scan >= SCANCODE_1 && scan < SCANCODE_0) return '1' + scan - SCANCODE_1;
        if (scan >= SCANCODE_F1 && scan <= SCANCODE_F12) return 112 + scan - SCANCODE_F1;
        if (scan >= 104 && scan <= 115) return 124 + scan - 104; // F13-F24
        if (scan >= SCANCODE_KP_1 && scan <= SCANCODE_KP_9) return 97 + scan - SCANCODE_KP_1;
        return switch (scan) {
            case SCANCODE_0 -> '0';
            case 40, 88 -> 13;
            case 41 -> 27;
            case 42 -> 8;
            case 43 -> 9;
            case 44 -> 32;
            case 45 -> 189;
            case 46 -> 187;
            case 47 -> 219;
            case 48 -> 221;
            case 49, 50 -> 220;
            case 51 -> 186;
            case 52 -> 222;
            case 53 -> 192;
            case 54 -> 188;
            case 55 -> 190;
            case 56 -> 191;
            case 57 -> 20;
            case 70 -> 44;
            case 71 -> 145;
            case 72 -> 19;
            case 73 -> 45;
            case 74 -> 36;
            case 75 -> 33;
            case 76 -> 46;
            case 77 -> 35;
            case 78 -> 34;
            case 79 -> 39;
            case 80 -> 37;
            case 81 -> 40;
            case 82 -> 38;
            case 83 -> 144;
            case 84 -> 111;
            case 85 -> 106;
            case 86 -> 109;
            case 87 -> 107;
            case 98 -> 96;
            case 99 -> 110;
            case 100 -> 226;
            case 101 -> 93;
            case 224, 228 -> 17;
            case 225, 229 -> 16;
            case 226, 230 -> 18;
            case 227 -> 91;
            case 231 -> 92;
            default -> {
                if ((key & 0x40000000) != 0) yield virtualKey(key & 0x3fffffff, 0);
                if (key >= 'a' && key <= 'z') yield key - 32;
                if (key >= 'A' && key <= 'Z' || key >= '0' && key <= '9') yield key;
                yield switch (key) {
                    case 8, 9, 13, 27, 32 -> key;
                    case 127 -> 46;
                    case ',' -> 188;
                    case '.' -> 190;
                    default -> 0;
                };
            }
        };
    }

    /// Combines either side of Shift, Control, Alt and Meta.
    public static int modifiers(int bits) {
        return ((bits & (KMOD_LSHIFT | KMOD_RSHIFT)) != 0 ? 1 : 0)
                | ((bits & (KMOD_LCTRL | KMOD_RCTRL)) != 0 ? 2 : 0)
                | ((bits & (KMOD_LALT | KMOD_RALT)) != 0 ? 4 : 0)
                | ((bits & (KMOD_LGUI | KMOD_RGUI)) != 0 ? 8 : 0);
    }

    /// A transition carries the changed button bit, not the SDL ordinal.
    public static int button(int number) {
        return switch (number) {
            case 1 -> 1;
            case 2 -> 4;
            case 3 -> 2;
            case 4, 5 -> 1 << (number - 1);
            default -> 0;
        };
    }

    /// Printable text arrives separately from physical key events.
    public static HostKeyEvent key(MemorySegment event, long time) {
        int scan = event.get(JAVA_INT, 24);
        int sym = event.get(JAVA_INT, 28);
        short rawMods = event.get(JAVA_SHORT, 32);
        var action = event.get(JAVA_INT, 0) == EVENT_KEY_UP ? HostKeyAction.UP
                : event.get(JAVA_BYTE, 37) != 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        @Nullable String logical = (sym >= 0x20 && sym <= 0x7E) ? Character.toString((char) sym) : null;
        @Nullable String shifted = (sym >= 'a' && sym <= 'z') ? Character.toString((char) (sym - 32)) : null;
        boolean altGraph = (rawMods & 0x4000) != 0; // SDL_KMOD_MODE
        int hid = scan >= 4 && scan <= 0xFF ? scan : 0;
        return new HostKeyEvent(action, virtualKey(scan, sym), scan, null,
                modifiers(rawMods), time, hid, logical, shifted, altGraph);
    }

    /// Maps a pointer or boundary event, suppressing SDL's synthetic touch and pen mouse events.
    public @Nullable HostPointerEvent pointer(MemorySegment e, Size size, int mods, long time) {
        int type = e.get(JAVA_INT, 0);
        if (type >= EVENT_FINGER_DOWN && type <= EVENT_FINGER_CANCELED) {
            var contact = new Contact(e.get(JAVA_LONG, 16), e.get(JAVA_LONG, 24));
            if (type == EVENT_FINGER_DOWN && !fingers.containsKey(contact)) {
                int id = 100;
                while (fingers.containsValue(id)) id++;
                if (id >= 1000) return null;
                fingers.put(contact, id);
            }
            @Nullable Integer id = fingers.get(contact);
            if (id == null) return null;
            var action = switch (type) {
                case EVENT_FINGER_DOWN -> DOWN;
                case EVENT_FINGER_UP -> UP;
                case EVENT_FINGER_CANCELED -> CANCEL;
                default -> MOVE;
            };
            boolean ended = action == UP || action == CANCEL;
            if (ended) fingers.remove(contact);
            return new HostPointerEvent(id, HostPointerKind.TOUCH, action, e.get(JAVA_FLOAT, 32) * size.width(),
                    e.get(JAVA_FLOAT, 36) * size.height(), 0, 0, action == MOVE ? 0 : 1, ended ? 0 : 1, mods, time);
        }
        if (type >= EVENT_PEN_PROXIMITY_IN && type <= EVENT_PEN_AXIS) {
            int pen = e.get(JAVA_INT, 20);
            var axes = pens.computeIfAbsent(pen, ignored -> new Pen(nextPen++));
            int id = axes.id;
            if (type == EVENT_PEN_AXIS) axes.update(e.get(JAVA_INT, 36), e.get(JAVA_FLOAT, 40));
            var action = switch (type) {
                case EVENT_PEN_DOWN, EVENT_PEN_BUTTON_DOWN -> DOWN;
                case EVENT_PEN_UP, EVENT_PEN_BUTTON_UP -> UP;
                case EVENT_PEN_PROXIMITY_IN -> ENTER;
                case EVENT_PEN_PROXIMITY_OUT -> CANCEL;
                default -> MOVE;
            };
            if (action == CANCEL) pens.remove(pen);
            boolean proximity = action == CANCEL || action == ENTER;
            int changed = type == EVENT_PEN_BUTTON_DOWN || type == EVENT_PEN_BUTTON_UP
                    ? button(e.get(JAVA_BYTE, 36) + 1) : action == UP || action == DOWN ? 1 : 0;
            return new HostPointerEvent(id, HostPointerKind.PEN, action, proximity ? 0 : e.get(JAVA_FLOAT, 28),
                    proximity ? 0 : e.get(JAVA_FLOAT, 32), 0, 0, changed, proximity ? 0 : e.get(JAVA_INT, 24) & 31, mods, time)
                    .withStylusAxes(!proximity && (e.get(JAVA_INT, 24) & (1 << 30)) != 0
                            ? HostStylusTool.ERASER : HostStylusTool.TIP,
                            axes.pressure, axes.tiltX, axes.tiltY, axes.rotation);
        }
        if (type == EVENT_WINDOW_MOUSE_ENTER || type == EVENT_WINDOW_MOUSE_LEAVE) {
            return new HostPointerEvent(1, HostPointerKind.MOUSE, type == EVENT_WINDOW_MOUSE_ENTER ? ENTER : LEAVE,
                    mouseX, mouseY, 0, 0, 0, buttons, mods, time);
        }
        if (type < EVENT_MOUSE_MOTION || type > EVENT_MOUSE_WHEEL) return null;
        int device = e.get(JAVA_INT, 20);
        if (device == -1 || device == -2) return null;
        if (type == EVENT_MOUSE_WHEEL) {
            float dx = e.get(JAVA_FLOAT, 24), dy = e.get(JAVA_FLOAT, 28);
            float factor = e.get(JAVA_INT, 32) == MOUSEWHEEL_FLIPPED ? -48f : 48f;
            boolean precise = dx % 1 != 0 || dy % 1 != 0;
            return new HostPointerEvent(1, HostPointerKind.MOUSE, SCROLL, e.get(JAVA_FLOAT, 36), e.get(JAVA_FLOAT, 40),
                    dx * factor, -dy * factor, 0, buttons, mods, time,
                    precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL, HostScrollPhase.NONE, precise, false);
        }
        mouseX = e.get(JAVA_FLOAT, 28);
        mouseY = e.get(JAVA_FLOAT, 32);
        int changed = 0;
        var action = MOVE;
        if (type == EVENT_MOUSE_MOTION) {
            int mask = e.get(JAVA_INT, 24);
            buttons = (mask & 25) | ((mask & 2) << 1) | ((mask & 4) >> 1);
        } else {
            changed = button(e.get(JAVA_BYTE, 24));
            action = type == EVENT_MOUSE_BUTTON_DOWN ? DOWN : UP;
            buttons = action == DOWN ? buttons | changed : buttons & ~changed;
        }
        return new HostPointerEvent(1, HostPointerKind.MOUSE, action, mouseX, mouseY, 0, 0, changed, buttons,
                mods, time, HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false, 1, 0, HostStylusTool.NONE,
                buttons == 0 ? 0 : 1, 0, 0, 0, type == EVENT_MOUSE_MOTION ? e.get(JAVA_FLOAT, 36) : 0,
                type == EVENT_MOUSE_MOTION ? e.get(JAVA_FLOAT, 40) : 0);
    }

    /// SDL sends independent axis changes between pen motion events.
    @NotNullByDefault
    private static final class Pen {
        /// Stable pointer identity until proximity out.
        private final int id;
        /// Last normalized measurements.
        private float pressure, tiltX, tiltY, rotation;
        /// Starts a fresh proximity interval.
        Pen(int id) { this.id = id; }
        /// Converts signed degree axes to radians.
        void update(int axis, float value) {
            if (!Float.isFinite(value)) return;
            switch (axis) {
                case 0 -> pressure = Math.clamp(value, 0f, 1f);
                case 1 -> tiltX = (float) Math.toRadians(Math.clamp(value, -90f, 90f));
                case 2 -> tiltY = (float) Math.toRadians(Math.clamp(value, -90f, 90f));
                case 4 -> rotation = (float) Math.toRadians(value);
            }
        }
    }
}
