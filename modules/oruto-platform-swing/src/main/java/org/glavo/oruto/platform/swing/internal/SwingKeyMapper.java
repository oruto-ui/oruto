package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.surface.CursorShape;
import java.awt.Cursor;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import org.jetbrains.annotations.NotNullByDefault;

/// Maps AWT input to the common virtual key codes consumed by WindowHostSession.
@NotNullByDefault
public final class SwingKeyMapper {
    /// Static mappings only.
    private SwingKeyMapper() {}

    /// Normalizes navigation, punctuation, keypad digits, extended function keys, and platform modifiers.
    public static int virtualKey(int code, int location) {
        if (code >= KeyEvent.VK_A && code <= KeyEvent.VK_Z || code >= KeyEvent.VK_0 && code <= KeyEvent.VK_9
                || code >= KeyEvent.VK_F1 && code <= KeyEvent.VK_F12) return code;
        if (code >= KeyEvent.VK_F13 && code <= KeyEvent.VK_F24) return 124 + code - KeyEvent.VK_F13;
        if (code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9) return 96 + code - KeyEvent.VK_NUMPAD0;
        return switch (code) {
            case KeyEvent.VK_ENTER -> 13;
            case KeyEvent.VK_DELETE -> 46;
            case KeyEvent.VK_INSERT -> 45;
            case KeyEvent.VK_MINUS -> 189;
            case KeyEvent.VK_EQUALS -> 187;
            case KeyEvent.VK_OPEN_BRACKET -> 219;
            case KeyEvent.VK_CLOSE_BRACKET -> 221;
            case KeyEvent.VK_BACK_SLASH -> 220;
            case KeyEvent.VK_SEMICOLON -> 186;
            case KeyEvent.VK_QUOTE -> 222;
            case KeyEvent.VK_BACK_QUOTE -> 192;
            case KeyEvent.VK_COMMA -> 188;
            case KeyEvent.VK_PERIOD -> 190;
            case KeyEvent.VK_DECIMAL -> 110;
            case KeyEvent.VK_SLASH -> 191;
            case KeyEvent.VK_DIVIDE -> 111;
            case KeyEvent.VK_MULTIPLY -> 106;
            case KeyEvent.VK_ADD -> 107;
            case KeyEvent.VK_SUBTRACT -> 109;
            case KeyEvent.VK_CONTEXT_MENU -> 93;
            case KeyEvent.VK_PRINTSCREEN -> 44;
            case KeyEvent.VK_PAUSE -> 19;
            case KeyEvent.VK_CAPS_LOCK -> 20;
            case KeyEvent.VK_NUM_LOCK -> 144;
            case KeyEvent.VK_SCROLL_LOCK -> 145;
            case KeyEvent.VK_SHIFT -> location == KeyEvent.KEY_LOCATION_RIGHT ? 161 : 160;
            case KeyEvent.VK_CONTROL -> location == KeyEvent.KEY_LOCATION_RIGHT ? 163 : 162;
            case KeyEvent.VK_ALT -> location == KeyEvent.KEY_LOCATION_RIGHT ? 165 : 164;
            case KeyEvent.VK_ALT_GRAPH -> 165;
            case KeyEvent.VK_META, KeyEvent.VK_WINDOWS -> location == KeyEvent.KEY_LOCATION_RIGHT ? 92 : 91;
            case KeyEvent.VK_KP_LEFT -> 37;
            case KeyEvent.VK_KP_UP -> 38;
            case KeyEvent.VK_KP_RIGHT -> 39;
            case KeyEvent.VK_KP_DOWN -> 40;
            case KeyEvent.VK_BACK_SPACE, KeyEvent.VK_TAB, KeyEvent.VK_ESCAPE, KeyEvent.VK_SPACE,
                    KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_END, KeyEvent.VK_HOME,
                    KeyEvent.VK_LEFT, KeyEvent.VK_UP, KeyEvent.VK_RIGHT, KeyEvent.VK_DOWN -> code;
            default -> 0;
        };
    }

    /// Modifier mask used by both keyboard and pointer events.
    static int modifiers(InputEvent event) {
        return (event.isShiftDown() ? 1 : 0) | (event.isControlDown() ? 2 : 0)
                | (event.isAltDown() ? 4 : 0) | (event.isMetaDown() ? 8 : 0);
    }

    /// Chooses the nearest predefined shape. Invisible cursors require a display-specific image.
    public static int cursor(CursorShape shape) {
        return switch (shape) {
            case DEFAULT, NOT_ALLOWED, NONE -> Cursor.DEFAULT_CURSOR;
            case POINTER, GRAB -> Cursor.HAND_CURSOR;
            case TEXT -> Cursor.TEXT_CURSOR;
            case CROSSHAIR -> Cursor.CROSSHAIR_CURSOR;
            case MOVE, GRABBING -> Cursor.MOVE_CURSOR;
            case WAIT, PROGRESS -> Cursor.WAIT_CURSOR;
            case RESIZE_EW -> Cursor.E_RESIZE_CURSOR;
            case RESIZE_NS -> Cursor.N_RESIZE_CURSOR;
            case RESIZE_NESW -> Cursor.NE_RESIZE_CURSOR;
            case RESIZE_NWSE -> Cursor.NW_RESIZE_CURSOR;
        };
    }
}
