package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.surface.*;
import java.awt.event.*;
import java.util.BitSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Converts component-local Swing input without crossing threads or rescaling logical positions.
@NotNullByDefault
final class SwingInputMapper extends MouseAdapter implements KeyListener, FocusListener {
    /// Destination for this component.
    private final SwingSurface surface;
    /// Held keyboard positions for repeat detection.
    private final BitSet pressed = new BitSet();
    /// Buttons pressed in this component.
    private int buttons;
    /// Most recent horizontal coordinate.
    private int x;
    /// Most recent vertical coordinate.
    private int y;
    /// First UTF-16 unit of a supplementary typed character.
    private char high;

    /// Installs all event sources on the same Swing component.
    SwingInputMapper(SwingSurface surface) {
        this.surface = surface;
        var panel = surface.panel();
        panel.addMouseListener(this);
        panel.addMouseMotionListener(this);
        panel.addMouseWheelListener(this);
        panel.addKeyListener(this);
        panel.addFocusListener(this);
    }

    /// Removes component listeners on retirement.
    void detach() {
        var panel = surface.panel();
        panel.removeMouseListener(this);
        panel.removeMouseMotionListener(this);
        panel.removeMouseWheelListener(this);
        panel.removeKeyListener(this);
        panel.removeFocusListener(this);
    }

    /// Normalizes secondary and auxiliary button numbering.
    private void pointer(MouseEvent event, HostPointerAction action) {
        @Nullable var listener = surface.listener();
        if (listener == null) return;
        x = event.getX();
        y = event.getY();
        int button = switch (event.getButton()) {
            case MouseEvent.BUTTON2 -> 3;
            case MouseEvent.BUTTON3 -> 2;
            case 1, 4, 5 -> event.getButton();
            default -> 0;
        };
        int bit = button == 0 ? 0 : 1 << (button - 1);
        if (action == HostPointerAction.DOWN) {
            if (button == 1 && surface.focusable()) surface.panel().requestFocusInWindow();
            buttons |= bit;
        } else if (action == HostPointerAction.UP) buttons &= ~bit;
        listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y, 0, 0,
                button, buttons, SwingKeyMapper.modifiers(event), System.nanoTime()));
    }

    /// Begins a button press.
    @Override public void mousePressed(MouseEvent event) { pointer(event, HostPointerAction.DOWN); }
    /// Releases a button.
    @Override public void mouseReleased(MouseEvent event) { pointer(event, HostPointerAction.UP); }
    /// Reports hover motion.
    @Override public void mouseMoved(MouseEvent event) { pointer(event, HostPointerAction.MOVE); }
    /// Maintains capture outside the component bounds.
    @Override public void mouseDragged(MouseEvent event) { pointer(event, HostPointerAction.MOVE); }
    /// Begins hover tracking.
    @Override public void mouseEntered(MouseEvent event) { pointer(event, HostPointerAction.ENTER); }
    /// Ends hover tracking without cancelling a drag.
    @Override public void mouseExited(MouseEvent event) { pointer(event, HostPointerAction.LEAVE); }

    /// Preserves fractional rotations and uses Shift for horizontal scrolling.
    @Override public void mouseWheelMoved(MouseWheelEvent event) {
        @Nullable var listener = surface.listener();
        if (listener == null) return;
        double turns = event.getPreciseWheelRotation();
        boolean precise = turns != Math.rint(turns);
        float delta = (float) (turns * 48);
        boolean horizontal = event.isShiftDown();
        listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                event.getX(), event.getY(), horizontal ? delta : 0, horizontal ? 0 : delta, 0, buttons,
                SwingKeyMapper.modifiers(event), System.nanoTime(),
                precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL, HostScrollPhase.NONE, precise, false));
        event.consume();
    }

    /// Sends a physical transition separately from committed text.
    private void key(KeyEvent event, boolean down) {
        @Nullable var listener = surface.listener();
        if (listener == null) return;
        int code = SwingKeyMapper.virtualKey(event.getKeyCode(), event.getKeyLocation());
        int position = code * 8 + event.getKeyLocation();
        var action = !down ? HostKeyAction.UP : pressed.get(position) ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        pressed.set(position, down);
        char ch = event.getKeyChar();
        @Nullable String logical = ch != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(ch)
                ? String.valueOf(ch) : null;
        int hid = SwingKeyMapper.hidUsage(event.getKeyCode(), event.getKeyLocation());
        listener.onKeyEvent(new HostKeyEvent(action, code, event.getKeyLocation(), null,
                SwingKeyMapper.modifiers(event), System.nanoTime(), hid, logical, null, event.isAltGraphDown()));
        if (code == KeyEvent.VK_TAB) event.consume();
    }

    /// Forwards an initial or repeated press.
    @Override public void keyPressed(KeyEvent event) { key(event, true); }
    /// Releases a physical key.
    @Override public void keyReleased(KeyEvent event) { key(event, false); }

    /// Joins surrogate pairs and ignores control characters already handled as physical keys.
    @Override public void keyTyped(KeyEvent event) {
        char c = event.getKeyChar();
        char pending = high;
        high = 0;
        if (Character.isHighSurrogate(c)) {
            high = c;
            return;
        }
        @Nullable var listener = surface.listener();
        if (listener == null || c == KeyEvent.CHAR_UNDEFINED || Character.isISOControl(c)
                || Character.isLowSurrogate(c) && pending == 0) return;
        String text = Character.isLowSurrogate(c) ? new String(new char[]{pending, c}) : String.valueOf(c);
        listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, text,
                SwingKeyMapper.modifiers(event), System.nanoTime(), 0, text, null, event.isAltGraphDown()));
    }

    /// Restores the Oruto focus scope.
    @Override public void focusGained(FocusEvent event) {
        @Nullable var listener = surface.listener();
        if (listener != null) listener.onFocusChanged(true);
    }

    /// Abandons contacts and composition before suspending the focus scope.
    @Override public void focusLost(FocusEvent event) {
        cancel();
        @Nullable var listener = surface.listener();
        if (listener != null) listener.onFocusChanged(false);
    }

    /// Drops transient state on hide or focus loss.
    void cancel() {
        pressed.clear();
        high = 0;
        surface.ime().cancelComposition();
        @Nullable var listener = surface.listener();
        if (buttons != 0) {
            buttons = 0;
            if (listener != null) listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE,
                    HostPointerAction.CANCEL, x, y, 0, 0, 0, 0, 0, System.nanoTime()));
        }
    }
}
