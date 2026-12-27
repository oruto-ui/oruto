package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.ValueLayout.*;

/// Per-window mouse tracking and UTF-16 keyboard translation.
@NotNullByDefault
public final class WindowInput {
    /// Target client area.
    private final Win32Surface window;
    /// Outstanding TrackMouseEvent request.
    private boolean tracking;
    /// MK_LBUTTON, MK_RBUTTON, MK_MBUTTON, MK_XBUTTON1 and MK_XBUTTON2 in mouse wParam.
    private static final int MOUSE_BUTTONS = 0x73;

    /// Buttons currently held during capture.
    private int buttons;
    /// Last logical mouse abscissa for leave and cancel events.
    private float x;
    /// Last logical mouse ordinate for leave and cancel events.
    private float y;
    /// Buffered high surrogate from WM_CHAR.
    private char high;

    /// Maintains state for one HWND.
    WindowInput(Win32Surface window) {
        this.window = window;
    }

    /// Returns whether a message was consumed.
    boolean dispatch(int message, long wParam, long lParam, SurfaceEventListener listener) {
        switch (message) {
            case 0x0100, 0x0101, 0x0104, 0x0105 -> {
                // Forward Alt combinations and F10/sys-key releases except OS-owned Alt shortcuts.
                int mask = modifiers();
                if (message >= 0x0104) {
                    boolean isSysUp = message == 0x0105;
                    boolean isF10 = wParam == 0x79;
                    boolean osOwned = (mask & 4) != 0 && (wParam == 0x73 || wParam == 0x20
                            || wParam == 0x09 || wParam == 0x1B);
                    if (osOwned || (!isSysUp && !isF10 && (mask & 4) == 0)) return false;
                }
                var action = (message & 1) != 0 ? HostKeyAction.UP
                        : (lParam & 0x40000000L) != 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
                listener.onKeyEvent(new HostKeyEvent(action, (int) wParam, (int) (lParam >>> 16) & 0x1ff,
                        null, mask, System.nanoTime()));
            }
            case 0x0106 -> {
                // TranslateMessage posts WM_SYSCHAR with KF_ALTDOWN set; keep Alt+Space for system menu.
                return (lParam & 0x20000000L) != 0 && wParam != 0x20;
            }
            case 0x0102 -> character((char) wParam, (int) (lParam >>> 16) & 0x1ff, listener);
            case 0x0200, 0x0201, 0x0202, 0x0204, 0x0205, 0x0207, 0x0208, 0x020A, 0x020B, 0x020C, 0x020E ->
                    mouse(message, wParam, lParam, listener);
            case 0x02A3 -> {
                tracking = false;
                emit(HostPointerAction.LEAVE, 0, 0, 0, listener);
            }
            case 0x0215 -> { // WM_CAPTURECHANGED
                if (buttons != 0) {
                    buttons = 0;
                    emit(HostPointerAction.CANCEL, 0, 0, 0, listener);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /// Delivers printable text once per scalar, preserving supplementary characters.
    private void character(char ch, int scanCode, SurfaceEventListener listener) {
        if (Character.isHighSurrogate(ch)) {
            high = ch;
            return;
        }
        char first = high;
        high = 0;
        if (Character.isISOControl(ch) || Character.isLowSurrogate(ch) && first == 0) return;
        String text = Character.isLowSurrogate(ch) ? new String(new char[]{first, ch}) : String.valueOf(ch);
        // AltGr may be reported as Ctrl+Alt, but WM_CHAR already contains committed printable text.
        int mask = modifiers();
        if ((mask & 6) == 6) mask &= ~6;
        listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, scanCode, text, mask, System.nanoTime()));
    }

    /// Converts signed client or wheel screen coordinates to device-independent units.
    private void mouse(int message, long wParam, long lParam, SurfaceEventListener listener) {
        int px = (short) lParam;
        int py = (short) (lParam >>> 16);
        if (message == 0x020A || message == 0x020E) {
            try (var temp = Arena.ofConfined()) {
                var point = temp.allocate(8, 4);
                point.set(JAVA_INT, 0, px);
                point.set(JAVA_INT, 4, py);
                ScreenToClient.exactCheck(window.hwnd, point);
                px = point.get(JAVA_INT, 0);
                py = point.get(JAVA_INT, 4);
            }
        }
        x = px / window.metrics().scaleFactor();
        y = py / window.metrics().scaleFactor();
        int button = switch (message) {
            case 0x0201, 0x0202 -> 1;
            case 0x0204, 0x0205 -> 2;
            case 0x0207, 0x0208 -> 3;
            case 0x020B, 0x020C -> ((short) (wParam >>> 16)) == 1 ? 4 : 5;
            default -> 0;
        };
        int buttonBit = button > 0 ? 1 << (button - 1) : 0;
        switch (message) {
            case 0x0200 -> {
                // Recover if a modal loop consumed the release. Ignore MK_SHIFT and MK_CONTROL.
                if (buttons != 0 && (wParam & MOUSE_BUTTONS) == 0) cancel(listener);
                if (!tracking) {
                    try (var temp = Arena.ofConfined()) {
                        var request = temp.allocate(Win32Abi.CURRENT.track);
                        request.set(JAVA_INT, 0, (int) request.byteSize());
                        request.set(JAVA_INT, 4, 2);
                        request.set(ADDRESS, 8, window.hwnd);
                        tracking = TrackMouseEvent.number(request) != 0;
                    }
                    emit(HostPointerAction.ENTER, 0, 0, 0, listener);
                }
                emit(HostPointerAction.MOVE, 0, 0, 0, listener);
            }
            case 0x0201, 0x0204, 0x0207, 0x020B -> {
                buttons |= buttonBit;
                if (IsWindowVisible.number(window.hwnd) != 0) SetCapture.pointer(window.hwnd);
                try {
                    emit(HostPointerAction.DOWN, buttonBit, 0, 0, listener);
                } catch (RuntimeException | Error failure) {
                    cancel(listener);
                    throw failure;
                }
            }
            case 0x0202, 0x0205, 0x0208, 0x020C -> {
                boolean held = buttons != 0;
                // A previous UP may have been consumed outside our window procedure.
                buttons = (wParam & MOUSE_BUTTONS) == 0 ? 0 : buttons & ~buttonBit;
                // Release before activation can start rendering or enter a nested message loop.
                if (held && buttons == 0) releaseCapture();
                emit(HostPointerAction.UP, buttonBit, 0, 0, listener);
            }
            case 0x020A, 0x020E -> listener.onPointerEvent(wheel(message == 0x020E, wParam, x, y, buttons, modifiers()));
            default -> throw new IllegalArgumentException("Unexpected mouse message");
        }
    }

    /// Converts the signed wheel high word, preserving fractions of a 120-unit detent.
    public static HostPointerEvent wheel(boolean horizontal, long wParam, float x, float y, int buttons, int modifiers) {
        short raw = (short) (wParam >>> 16);
        boolean precise = raw % 120 != 0;
        float delta = raw / 120f * 48f;
        return new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                x, y, horizontal ? delta : 0, horizontal ? 0 : -delta, 0, buttons, modifiers, System.nanoTime(),
                precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL, HostScrollPhase.NONE, precise, false);
    }

    /// Ends an interrupted gesture without releasing another window's capture.
    void cancel(@Nullable SurfaceEventListener listener) {
        if (buttons == 0) return;
        // ReleaseCapture synchronously sends WM_CAPTURECHANGED.
        buttons = 0;
        releaseCapture();
        if (listener != null) {
            try {
                emit(HostPointerAction.CANCEL, 0, 0, 0, listener);
            } catch (RuntimeException | Error failure) {
                window.loop.report(failure);
            }
        }
    }

    /// Only the capturing HWND may finish this drag.
    private void releaseCapture() {
        if (GetCapture.pointer().address() == window.hwnd.address()) ReleaseCapture.number();
    }

    /// Emits one logical mouse transition.
    private void emit(HostPointerAction action, int button, float dx, float dy, SurfaceEventListener listener) {
        listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y, dx, dy,
                button, buttons, modifiers(), System.nanoTime()));
    }

    /// Reads queue-synchronized shift, control, alternate and Windows modifiers.
    int modifiers() {
        // Hidden windows receive synthetic input independently of the foreground keyboard.
        if (IsWindowVisible.number(window.hwnd) == 0) return 0;
        return (GetKeyState.number(0x10) < 0 ? 1 : 0) | (GetKeyState.number(0x11) < 0 ? 2 : 0)
                | (GetKeyState.number(0x12) < 0 ? 4 : 0)
                | (GetKeyState.number(0x5B) < 0 || GetKeyState.number(0x5C) < 0 ? 8 : 0);
    }
}
