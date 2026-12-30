package org.glavo.oruto.platform.sdl3.internal;

import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;

/// SDL 3.2 event identifiers, flags and endian-dependent pixel aliases.
@NotNullByDefault
public final class SDL3Constants {
    /// Static constants only.
    private SDL3Constants() {}

    /// SDL_INIT_VIDEO.
    public static final int INIT_VIDEO = 0x20;
    /// SDL_INIT_EVENTS.
    public static final int INIT_EVENTS = 0x4000;
    /// SDL_INIT_GAMEPAD.
    public static final int INIT_GAMEPAD = 0x2000;
    /// SDL_TEXTUREACCESS_STREAMING.
    public static final int TEXTUREACCESS_STREAMING = 0x1;
    /// SDL_MOUSEWHEEL_NORMAL.
    public static final int MOUSEWHEEL_NORMAL = 0x0;
    /// SDL_MOUSEWHEEL_FLIPPED.
    public static final int MOUSEWHEEL_FLIPPED = 0x1;
    /// SDL_KMOD_LSHIFT.
    public static final int KMOD_LSHIFT = 0x1;
    /// SDL_KMOD_RSHIFT.
    public static final int KMOD_RSHIFT = 0x2;
    /// SDL_KMOD_LCTRL.
    public static final int KMOD_LCTRL = 0x40;
    /// SDL_KMOD_RCTRL.
    public static final int KMOD_RCTRL = 0x80;
    /// SDL_KMOD_LALT.
    public static final int KMOD_LALT = 0x100;
    /// SDL_KMOD_RALT.
    public static final int KMOD_RALT = 0x200;
    /// SDL_KMOD_LGUI.
    public static final int KMOD_LGUI = 0x400;
    /// SDL_KMOD_RGUI.
    public static final int KMOD_RGUI = 0x800;
    /// SDL_SCANCODE_A.
    public static final int SCANCODE_A = 0x4;
    /// SDL_SCANCODE_Z.
    public static final int SCANCODE_Z = 0x1d;
    /// SDL_SCANCODE_1.
    public static final int SCANCODE_1 = 0x1e;
    /// SDL_SCANCODE_0.
    public static final int SCANCODE_0 = 0x27;
    /// SDL_SCANCODE_F1.
    public static final int SCANCODE_F1 = 0x3a;
    /// SDL_SCANCODE_F12.
    public static final int SCANCODE_F12 = 0x45;
    /// SDL_SCANCODE_KP_1.
    public static final int SCANCODE_KP_1 = 0x59;
    /// SDL_SCANCODE_KP_9.
    public static final int SCANCODE_KP_9 = 0x61;
    /// SDL_EVENT_QUIT.
    public static final int EVENT_QUIT = 0x100;
    /// SDL_EVENT_SYSTEM_THEME_CHANGED.
    public static final int EVENT_SYSTEM_THEME_CHANGED = 0x108;
    /// SDL_EVENT_DISPLAY_ORIENTATION.
    public static final int EVENT_DISPLAY_ORIENTATION = 0x151;
    /// SDL_EVENT_DISPLAY_ADDED.
    public static final int EVENT_DISPLAY_ADDED = 0x152;
    /// SDL_EVENT_DISPLAY_REMOVED.
    public static final int EVENT_DISPLAY_REMOVED = 0x153;
    /// SDL_EVENT_DISPLAY_MOVED.
    public static final int EVENT_DISPLAY_MOVED = 0x154;
    /// SDL_EVENT_DISPLAY_DESKTOP_MODE_CHANGED.
    public static final int EVENT_DISPLAY_DESKTOP_MODE_CHANGED = 0x155;
    /// SDL_EVENT_DISPLAY_CURRENT_MODE_CHANGED.
    public static final int EVENT_DISPLAY_CURRENT_MODE_CHANGED = 0x156;
    /// SDL_EVENT_DISPLAY_CONTENT_SCALE_CHANGED.
    public static final int EVENT_DISPLAY_CONTENT_SCALE_CHANGED = 0x157;
    /// SDL_EVENT_DISPLAY_FIRST.
    public static final int EVENT_DISPLAY_FIRST = 0x151;
    /// SDL_EVENT_DISPLAY_LAST.
    public static final int EVENT_DISPLAY_LAST = 0x157;
    /// SDL_EVENT_WINDOW_SHOWN.
    public static final int EVENT_WINDOW_SHOWN = 0x202;
    /// SDL_EVENT_WINDOW_HIDDEN.
    public static final int EVENT_WINDOW_HIDDEN = 0x203;
    /// SDL_EVENT_WINDOW_EXPOSED.
    public static final int EVENT_WINDOW_EXPOSED = 0x204;
    /// SDL_EVENT_WINDOW_MOVED.
    public static final int EVENT_WINDOW_MOVED = 0x205;
    /// SDL_EVENT_WINDOW_RESIZED.
    public static final int EVENT_WINDOW_RESIZED = 0x206;
    /// SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED.
    public static final int EVENT_WINDOW_PIXEL_SIZE_CHANGED = 0x207;
    /// SDL_EVENT_WINDOW_METAL_VIEW_RESIZED.
    public static final int EVENT_WINDOW_METAL_VIEW_RESIZED = 0x208;
    /// SDL_EVENT_WINDOW_MINIMIZED.
    public static final int EVENT_WINDOW_MINIMIZED = 0x209;
    /// SDL_EVENT_WINDOW_MAXIMIZED.
    public static final int EVENT_WINDOW_MAXIMIZED = 0x20a;
    /// SDL_EVENT_WINDOW_RESTORED.
    public static final int EVENT_WINDOW_RESTORED = 0x20b;
    /// SDL_EVENT_WINDOW_MOUSE_ENTER.
    public static final int EVENT_WINDOW_MOUSE_ENTER = 0x20c;
    /// SDL_EVENT_WINDOW_MOUSE_LEAVE.
    public static final int EVENT_WINDOW_MOUSE_LEAVE = 0x20d;
    /// SDL_EVENT_WINDOW_FOCUS_GAINED.
    public static final int EVENT_WINDOW_FOCUS_GAINED = 0x20e;
    /// SDL_EVENT_WINDOW_FOCUS_LOST.
    public static final int EVENT_WINDOW_FOCUS_LOST = 0x20f;
    /// SDL_EVENT_WINDOW_CLOSE_REQUESTED.
    public static final int EVENT_WINDOW_CLOSE_REQUESTED = 0x210;
    /// SDL_EVENT_WINDOW_HIT_TEST.
    public static final int EVENT_WINDOW_HIT_TEST = 0x211;
    /// SDL_EVENT_WINDOW_ICCPROF_CHANGED.
    public static final int EVENT_WINDOW_ICCPROF_CHANGED = 0x212;
    /// SDL_EVENT_WINDOW_DISPLAY_CHANGED.
    public static final int EVENT_WINDOW_DISPLAY_CHANGED = 0x213;
    /// SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED.
    public static final int EVENT_WINDOW_DISPLAY_SCALE_CHANGED = 0x214;
    /// SDL_EVENT_WINDOW_SAFE_AREA_CHANGED.
    public static final int EVENT_WINDOW_SAFE_AREA_CHANGED = 0x215;
    /// SDL_EVENT_WINDOW_OCCLUDED.
    public static final int EVENT_WINDOW_OCCLUDED = 0x216;
    /// SDL_EVENT_WINDOW_ENTER_FULLSCREEN.
    public static final int EVENT_WINDOW_ENTER_FULLSCREEN = 0x217;
    /// SDL_EVENT_WINDOW_LEAVE_FULLSCREEN.
    public static final int EVENT_WINDOW_LEAVE_FULLSCREEN = 0x218;
    /// SDL_EVENT_WINDOW_DESTROYED.
    public static final int EVENT_WINDOW_DESTROYED = 0x219;
    /// SDL_EVENT_WINDOW_HDR_STATE_CHANGED.
    public static final int EVENT_WINDOW_HDR_STATE_CHANGED = 0x21a;
    /// SDL_EVENT_WINDOW_FIRST.
    public static final int EVENT_WINDOW_FIRST = 0x202;
    /// SDL_EVENT_WINDOW_LAST.
    public static final int EVENT_WINDOW_LAST = 0x21a;
    /// SDL_EVENT_KEY_DOWN.
    public static final int EVENT_KEY_DOWN = 0x300;
    /// SDL_EVENT_KEY_UP.
    public static final int EVENT_KEY_UP = 0x301;
    /// SDL_EVENT_TEXT_EDITING.
    public static final int EVENT_TEXT_EDITING = 0x302;
    /// SDL_EVENT_TEXT_INPUT.
    public static final int EVENT_TEXT_INPUT = 0x303;
    /// SDL_EVENT_MOUSE_MOTION.
    public static final int EVENT_MOUSE_MOTION = 0x400;
    /// SDL_EVENT_MOUSE_BUTTON_DOWN.
    public static final int EVENT_MOUSE_BUTTON_DOWN = 0x401;
    /// SDL_EVENT_MOUSE_BUTTON_UP.
    public static final int EVENT_MOUSE_BUTTON_UP = 0x402;
    /// SDL_EVENT_MOUSE_WHEEL.
    public static final int EVENT_MOUSE_WHEEL = 0x403;
    /// SDL_EVENT_GAMEPAD_AXIS_MOTION.
    public static final int EVENT_GAMEPAD_AXIS_MOTION = 0x650;
    /// SDL_EVENT_GAMEPAD_BUTTON_DOWN.
    public static final int EVENT_GAMEPAD_BUTTON_DOWN = 0x651;
    /// SDL_EVENT_GAMEPAD_BUTTON_UP.
    public static final int EVENT_GAMEPAD_BUTTON_UP = 0x652;
    /// SDL_EVENT_GAMEPAD_ADDED.
    public static final int EVENT_GAMEPAD_ADDED = 0x653;
    /// SDL_EVENT_GAMEPAD_REMOVED.
    public static final int EVENT_GAMEPAD_REMOVED = 0x654;
    /// SDL_EVENT_FINGER_DOWN.
    public static final int EVENT_FINGER_DOWN = 0x700;
    /// SDL_EVENT_FINGER_UP.
    public static final int EVENT_FINGER_UP = 0x701;
    /// SDL_EVENT_FINGER_MOTION.
    public static final int EVENT_FINGER_MOTION = 0x702;
    /// SDL_EVENT_FINGER_CANCELED.
    public static final int EVENT_FINGER_CANCELED = 0x703;
    /// SDL_EVENT_CLIPBOARD_UPDATE.
    public static final int EVENT_CLIPBOARD_UPDATE = 0x900;
    /// SDL_EVENT_DROP_FILE.
    public static final int EVENT_DROP_FILE = 0x1000;
    /// SDL_EVENT_DROP_TEXT.
    public static final int EVENT_DROP_TEXT = 0x1001;
    /// SDL_EVENT_DROP_BEGIN.
    public static final int EVENT_DROP_BEGIN = 0x1002;
    /// SDL_EVENT_DROP_COMPLETE.
    public static final int EVENT_DROP_COMPLETE = 0x1003;
    /// SDL_EVENT_DROP_POSITION.
    public static final int EVENT_DROP_POSITION = 0x1004;
    /// SDL_EVENT_PEN_PROXIMITY_IN.
    public static final int EVENT_PEN_PROXIMITY_IN = 0x1300;
    /// SDL_EVENT_PEN_PROXIMITY_OUT.
    public static final int EVENT_PEN_PROXIMITY_OUT = 0x1301;
    /// SDL_EVENT_PEN_DOWN.
    public static final int EVENT_PEN_DOWN = 0x1302;
    /// SDL_EVENT_PEN_UP.
    public static final int EVENT_PEN_UP = 0x1303;
    /// SDL_EVENT_PEN_BUTTON_DOWN.
    public static final int EVENT_PEN_BUTTON_DOWN = 0x1304;
    /// SDL_EVENT_PEN_BUTTON_UP.
    public static final int EVENT_PEN_BUTTON_UP = 0x1305;
    /// SDL_EVENT_PEN_MOTION.
    public static final int EVENT_PEN_MOTION = 0x1306;
    /// SDL_EVENT_PEN_AXIS.
    public static final int EVENT_PEN_AXIS = 0x1307;
    /// SDL_EVENT_RENDER_TARGETS_RESET.
    public static final int EVENT_RENDER_TARGETS_RESET = 0x2000;
    /// SDL_EVENT_RENDER_DEVICE_RESET.
    public static final int EVENT_RENDER_DEVICE_RESET = 0x2001;
    /// SDL_EVENT_RENDER_DEVICE_LOST.
    public static final int EVENT_RENDER_DEVICE_LOST = 0x2002;
    /// SDL_EVENT_USER.
    public static final int EVENT_USER = 0x8000;
    /// SDL_WINDOW_FULLSCREEN.
    public static final long WINDOW_FULLSCREEN = 0x0000000000000001L;
    /// SDL_WINDOW_HIDDEN.
    public static final long WINDOW_HIDDEN = 0x0000000000000008L;
    /// SDL_WINDOW_BORDERLESS.
    public static final long WINDOW_BORDERLESS = 0x0000000000000010L;
    /// SDL_WINDOW_RESIZABLE.
    public static final long WINDOW_RESIZABLE = 0x0000000000000020L;
    /// SDL_WINDOW_MINIMIZED.
    public static final long WINDOW_MINIMIZED = 0x0000000000000040L;
    /// SDL_WINDOW_MAXIMIZED.
    public static final long WINDOW_MAXIMIZED = 0x0000000000000080L;
    /// SDL_WINDOW_HIGH_PIXEL_DENSITY.
    public static final long WINDOW_HIGH_PIXEL_DENSITY = 0x0000000000002000L;
    /// SDL_WINDOW_ALWAYS_ON_TOP.
    public static final long WINDOW_ALWAYS_ON_TOP = 0x0000000000010000L;
    /// SDL_WINDOW_UTILITY.
    public static final long WINDOW_UTILITY = 0x0000000000020000L;
    /// SDL_WINDOW_TOOLTIP.
    public static final long WINDOW_TOOLTIP = 0x0000000000040000L;
    /// SDL_WINDOW_POPUP_MENU.
    public static final long WINDOW_POPUP_MENU = 0x0000000000080000L;
    /// SDL_WINDOW_TRANSPARENT.
    public static final long WINDOW_TRANSPARENT = 0x0000000040000000L;
    /// SDL_SYSTEM_CURSOR_DEFAULT.
    public static final int SYSTEM_CURSOR_DEFAULT = 0;
    /// SDL_SYSTEM_CURSOR_TEXT.
    public static final int SYSTEM_CURSOR_TEXT = 1;
    /// SDL_SYSTEM_CURSOR_WAIT.
    public static final int SYSTEM_CURSOR_WAIT = 2;
    /// SDL_SYSTEM_CURSOR_CROSSHAIR.
    public static final int SYSTEM_CURSOR_CROSSHAIR = 3;
    /// SDL_SYSTEM_CURSOR_PROGRESS.
    public static final int SYSTEM_CURSOR_PROGRESS = 4;
    /// SDL_SYSTEM_CURSOR_NWSE_RESIZE.
    public static final int SYSTEM_CURSOR_NWSE_RESIZE = 5;
    /// SDL_SYSTEM_CURSOR_NESW_RESIZE.
    public static final int SYSTEM_CURSOR_NESW_RESIZE = 6;
    /// SDL_SYSTEM_CURSOR_EW_RESIZE.
    public static final int SYSTEM_CURSOR_EW_RESIZE = 7;
    /// SDL_SYSTEM_CURSOR_NS_RESIZE.
    public static final int SYSTEM_CURSOR_NS_RESIZE = 8;
    /// SDL_SYSTEM_CURSOR_MOVE.
    public static final int SYSTEM_CURSOR_MOVE = 9;
    /// SDL_SYSTEM_CURSOR_NOT_ALLOWED.
    public static final int SYSTEM_CURSOR_NOT_ALLOWED = 10;
    /// SDL_SYSTEM_CURSOR_POINTER.
    public static final int SYSTEM_CURSOR_POINTER = 11;
    /// SDL_SYSTEM_CURSOR_NW_RESIZE.
    public static final int SYSTEM_CURSOR_NW_RESIZE = 12;
    /// SDL_SYSTEM_CURSOR_N_RESIZE.
    public static final int SYSTEM_CURSOR_N_RESIZE = 13;
    /// SDL_SYSTEM_CURSOR_NE_RESIZE.
    public static final int SYSTEM_CURSOR_NE_RESIZE = 14;
    /// SDL_SYSTEM_CURSOR_E_RESIZE.
    public static final int SYSTEM_CURSOR_E_RESIZE = 15;
    /// SDL_SYSTEM_CURSOR_SE_RESIZE.
    public static final int SYSTEM_CURSOR_SE_RESIZE = 16;
    /// SDL_SYSTEM_CURSOR_S_RESIZE.
    public static final int SYSTEM_CURSOR_S_RESIZE = 17;
    /// SDL_SYSTEM_CURSOR_SW_RESIZE.
    public static final int SYSTEM_CURSOR_SW_RESIZE = 18;
    /// SDL_SYSTEM_CURSOR_W_RESIZE.
    public static final int SYSTEM_CURSOR_W_RESIZE = 19;
    /// SDL_PIXELFORMAT_BGRA32.
    public static final int PIXELFORMAT_BGRA32 = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x16362004 : 0x16862004;
    /// SDL_PIXELFORMAT_RGBA32.
    public static final int PIXELFORMAT_RGBA32 = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x16762004 : 0x16462004;

    /// Encodes a display-specific centered placement.
    static int centered(int display) { return 0x2fff0000 | display; }

    /// Leaves placement to the window manager.
    static int undefined(int display) { return 0x1fff0000 | display; }
}
