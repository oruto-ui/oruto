package org.glavo.oruto.platform.swing.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.swing.SwingPlatformHost;
import org.glavo.oruto.platform.swing.internal.SwingKeyMapper;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.surface.*;
import java.awt.Cursor;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.*;
import java.awt.font.TextHitInfo;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.Objects;
import javax.swing.SwingUtilities;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.awt.event.KeyEvent.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the normalized host input vocabulary independently of the OS keyboard layout.
@NotNullByDefault
class SwingKeyAndCursorMapperTest {
    /// Navigation, modifiers and punctuation retain distinct common key codes.
    @Test void physicalKeys() {
        for (int code : new int[]{VK_BACK_SPACE, VK_TAB,
                VK_LEFT, VK_RIGHT, VK_UP, VK_DOWN, VK_A, VK_Z, VK_0, VK_9, VK_SPACE}) {
            assertEquals(code, SwingKeyMapper.virtualKey(code, KEY_LOCATION_STANDARD));
        }
        for (int code = VK_F1; code <= VK_F12; code++) {
            assertEquals(code, SwingKeyMapper.virtualKey(code, KEY_LOCATION_STANDARD));
        }
        assertEquals(160, SwingKeyMapper.virtualKey(VK_SHIFT, KEY_LOCATION_LEFT));
        assertEquals(161, SwingKeyMapper.virtualKey(VK_SHIFT, KEY_LOCATION_RIGHT));
        assertEquals(160, SwingKeyMapper.virtualKey(VK_SHIFT, KEY_LOCATION_STANDARD));
        assertEquals(162, SwingKeyMapper.virtualKey(VK_CONTROL, KEY_LOCATION_LEFT));
        assertEquals(163, SwingKeyMapper.virtualKey(VK_CONTROL, KEY_LOCATION_RIGHT));
        assertEquals(162, SwingKeyMapper.virtualKey(VK_CONTROL, KEY_LOCATION_STANDARD));
        assertEquals(164, SwingKeyMapper.virtualKey(VK_ALT, KEY_LOCATION_LEFT));
        assertEquals(165, SwingKeyMapper.virtualKey(VK_ALT, KEY_LOCATION_RIGHT));
        assertEquals(164, SwingKeyMapper.virtualKey(VK_ALT, KEY_LOCATION_STANDARD));
        assertEquals(165, SwingKeyMapper.virtualKey(VK_ALT_GRAPH, KEY_LOCATION_STANDARD));
        assertEquals(91, SwingKeyMapper.virtualKey(VK_META, KEY_LOCATION_LEFT));
        assertEquals(92, SwingKeyMapper.virtualKey(VK_META, KEY_LOCATION_RIGHT));
        assertEquals(13, SwingKeyMapper.virtualKey(VK_ENTER, KEY_LOCATION_NUMPAD));
        assertEquals(46, SwingKeyMapper.virtualKey(VK_DELETE, KEY_LOCATION_STANDARD));
        assertEquals(190, SwingKeyMapper.virtualKey(VK_PERIOD, KEY_LOCATION_STANDARD));
        assertEquals(188, SwingKeyMapper.virtualKey(VK_COMMA, KEY_LOCATION_STANDARD));
        assertEquals(102, SwingKeyMapper.virtualKey(VK_NUMPAD6, KEY_LOCATION_NUMPAD));
        assertEquals(0, SwingKeyMapper.virtualKey(VK_UNDEFINED, KEY_LOCATION_UNKNOWN));
        assertEquals(0xE1, SwingKeyMapper.hidUsage(VK_SHIFT, KEY_LOCATION_LEFT));
        assertEquals(0xE5, SwingKeyMapper.hidUsage(VK_SHIFT, KEY_LOCATION_RIGHT));
        assertEquals(0xE0, SwingKeyMapper.hidUsage(VK_CONTROL, KEY_LOCATION_LEFT));
        assertEquals(0xE4, SwingKeyMapper.hidUsage(VK_CONTROL, KEY_LOCATION_RIGHT));
        assertEquals(0x58, SwingKeyMapper.hidUsage(VK_ENTER, KEY_LOCATION_NUMPAD));
        assertEquals(0x28, SwingKeyMapper.hidUsage(VK_ENTER, KEY_LOCATION_STANDARD));
        assertEquals(0x68, SwingKeyMapper.hidUsage(VK_F13, KEY_LOCATION_STANDARD));
        assertEquals(0x73, SwingKeyMapper.hidUsage(VK_F24, KEY_LOCATION_STANDARD));
    }

    /// Each host cursor has a valid predefined fallback even without a display.
    @Test void cursors() {
        for (var shape : CursorShape.values()) {
            int expected = switch (shape) {
                case DEFAULT, NOT_ALLOWED, NONE -> Cursor.DEFAULT_CURSOR;
                case POINTER, GRAB -> Cursor.HAND_CURSOR;
                case TEXT -> Cursor.TEXT_CURSOR;
                case MOVE, GRABBING -> Cursor.MOVE_CURSOR;
                case CROSSHAIR -> Cursor.CROSSHAIR_CURSOR;
                case WAIT, PROGRESS -> Cursor.WAIT_CURSOR;
                case RESIZE_EW -> Cursor.E_RESIZE_CURSOR;
                case RESIZE_NS -> Cursor.N_RESIZE_CURSOR;
                case RESIZE_NESW -> Cursor.NE_RESIZE_CURSOR;
                case RESIZE_NWSE -> Cursor.NW_RESIZE_CURSOR;
            };
            assertEquals(expected, Cursor.getPredefinedCursor(SwingKeyMapper.cursor(shape)).getType());
        }
    }

    /// A focus transition abandons both an in-flight mouse press and the outstanding composition.
    @Test void input() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var host = SwingPlatformHost.attach();
                 var window = host.createWindow(new org.glavo.oruto.spi.host.WindowDescriptor("Test", new org.glavo.oruto.base.geometry.Size(320, 240), true, true))) {
                var displays = Objects.requireNonNull(host.queryCapability(DisplayTopologyCapability.class));
                assertFalse(displays.displays().isEmpty());
                if (GraphicsEnvironment.isHeadless()) {
                    assertEquals(1, displays.displays().size());
                    var clipboard = Objects.requireNonNull(host.queryCapability(ClipboardCapability.class));
                    assertNull(clipboard.readAsync().join().getText());
                }
                var panel = host.panel(window);
                assertFalse(panel.getFocusTraversalKeysEnabled());
                var pointers = new ArrayList<HostPointerEvent>();
                var keys = new ArrayList<HostKeyEvent>();
                window.setEventListener(new SurfaceEventListener() {
                    /// Records normalized host mouse samples.
                    @Override public void onPointerEvent(HostPointerEvent event) { pointers.add(event); }
                    /// Records physical and committed input separately.
                    @Override public void onKeyEvent(HostKeyEvent event) { keys.add(event); }
                });
                panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, 1,
                        CTRL_DOWN_MASK | ALT_DOWN_MASK | SHIFT_DOWN_MASK | META_DOWN_MASK,
                        12, 13, 1, false, MouseEvent.BUTTON3));
                assertEquals(2, pointers.getFirst().button());
                assertEquals(15, pointers.getFirst().modifiersMask());
                panel.dispatchEvent(new MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL, 2, SHIFT_DOWN_MASK,
                        12, 13, 12, 13, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 0, 0.25));
                assertTrue(pointers.getLast().preciseScroll());
                assertEquals(12, pointers.getLast().scrollDeltaX());
                assertEquals(HostScrollSource.TRACKPAD, pointers.getLast().scrollSource());
                assertEquals(HostScrollPhase.NONE, pointers.getLast().scrollPhase());
                for (var listener : panel.getKeyListeners()) {
                    var down = new KeyEvent(panel, KEY_PRESSED, 1, 0, VK_ENTER, CHAR_UNDEFINED);
                    listener.keyPressed(down);
                    listener.keyPressed(down);
                    listener.keyReleased(new KeyEvent(panel, KEY_RELEASED, 2, 0, VK_ENTER, CHAR_UNDEFINED));
                    for (char c : "\ud83d\ude00".toCharArray()) {
                        listener.keyTyped(new KeyEvent(panel, KEY_TYPED, 3, 0, VK_UNDEFINED, c));
                    }
                }
                assertEquals(13, keys.getFirst().virtualKeyCode());
                assertEquals(HostKeyAction.REPEAT, keys.get(1).action());
                assertEquals(HostKeyAction.UP, keys.get(2).action());
                assertEquals("\ud83d\ude00", keys.getLast().text());
                var edits = new ArrayList<IMEEvent>();
                var ime = Objects.requireNonNull(window.queryCapability(IMEInputCapability.class));
                ime.setListener(edits::add);
                ime.setActive(true, IMEInputMode.TEXT);
                ime.updateAnchor(new IMEAnchor(Rect.EMPTY, new Rect(5, 7, 1, 12), IMETextOrientation.HORIZONTAL));
                assertEquals(new Rectangle(5, 7, 1, 12), panel.getInputMethodRequests().getTextLocation(null));
                panel.dispatchEvent(new InputMethodEvent(panel, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                        new AttributedString("abc").getIterator(), 1, TextHitInfo.leading(1), null));
                assertEquals(IMEEventKind.COMMIT, edits.getFirst().kind());
                assertEquals("a", edits.getFirst().text());
                assertEquals(IMEEventKind.UPDATE_PREEDIT, edits.getLast().kind());
                assertEquals("bc", edits.getLast().text());
                for (var listener : panel.getFocusListeners()) {
                    listener.focusLost(new FocusEvent(panel, FocusEvent.FOCUS_LOST));
                }
                assertEquals(HostPointerAction.CANCEL, pointers.getLast().action());
                assertEquals(IMEEventKind.CANCEL, edits.getLast().kind());
                ime.setActive(true, IMEInputMode.PASSWORD);
                assertFalse(ime.needsSurroundingText());
            }
        });
    }
}
