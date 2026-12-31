package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.MemorySegment;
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
    /// Tracks whether the right Alt (AltGr, extended Set-1 scancode 0x138) is currently held.
    private boolean rightAltDown;

    /// Maintains state for one HWND.
    WindowInput(Win32Surface window) {
        this.window = window;
    }

    /// Returns whether a message was consumed.
    boolean dispatch(int message, long wParam, long lParam, SurfaceEventListener listener) {
        if (message == 0x245 || message == 0x246 || message == 0x247) {
            return pen(message, (int) wParam & 0xffff, listener);
        }
        if (pointer.isPointerLocked()) {
            if (message == 0xff) {
                raw(lParam, listener);
                return false; // DefWindowProc performs foreground input cleanup.
            }
            if (message == 0x200) return true;
            if (message == 0x100 && wParam == 27) unlock();
        }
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
                int scan = (int) (lParam >>> 16) & 0x1ff;
                if (scan == 0x138) {
                    rightAltDown = (message & 1) == 0;
                } else if ((mask & 4) == 0) {
                    rightAltDown = false;
                }
                int hid = Win32Keymap.hidUsageFromSet1(scan);
                boolean altGraph = (mask & 6) == 6 && (rightAltDown || scan == 0x138);
                @Nullable String logical = resolveLogicalCharacter((int) wParam);
                listener.onKeyEvent(new HostKeyEvent(action, (int) wParam, scan,
                        null, mask, System.nanoTime(), hid, logical, null, altGraph));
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
        int rawModifiers = modifiers();
        int mask = rawModifiers;
        if ((mask & 6) == 6) mask &= ~6;
        int hid = Win32Keymap.hidUsageFromSet1(scanCode);
        boolean altGraph = (rawModifiers & 6) == 6 && (rightAltDown || scanCode == 0x138);
        listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, scanCode, text, mask, System.nanoTime(),
                hid, text, null, altGraph));
    }

    /// Resolves an unshifted layout-aware logical character without mutating Win32 dead-key state.
    private static @Nullable String resolveLogicalCharacter(int virtualKey) {
        if (virtualKey <= 0 || !MapVirtualKeyW.available()) return null;
        int mapped = MapVirtualKeyW.number(virtualKey, 2); // MAPVK_VK_TO_CHAR
        if (mapped == 0 || (mapped & 0x80000000) != 0) return null; // Ignore unmapped and dead keys.
        int cp = mapped & 0xFFFF;
        if (Character.isISOControl(cp) || !Character.isValidCodePoint(cp)) return null;
        return Character.toString(Character.toLowerCase(cp));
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
                        var request = temp.allocate(Win32ABI.CURRENT.track);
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

    /// Lock ownership is confined to this HWND.
    final PointerLockTracker pointer = new PointerLockTracker(this::lock);

    /// Enables or removes mouse raw input without disturbing gamepad registrations.
    private boolean register(boolean active) {
        var layout = Win32ABI.CURRENT.rawDevice;
        try (var a = Arena.ofConfined()) {
            var d = a.allocate(layout);
            d.set(JAVA_SHORT, 0, (short) 1);
            d.set(JAVA_SHORT, 2, (short) 2);
            d.set(JAVA_INT, 4, active ? 0 : 1);
            d.set(ADDRESS, Win32ABI.offset(layout, "hwndTarget"), active ? window.hwnd : MemorySegment.NULL);
            return RegisterRawInputDevices.number(d, 1, (int) layout.byteSize()) != 0;
        }
    }

    /// Acquires raw input, a single-pixel clip and one balanced visibility decrement.
    private boolean lock(boolean enabled) {
        window.loop.checkOwner();
        if (!enabled) { unlock(); return true; }
        if (pointer.isPointerLocked()) return true;
        if (GetFocus.pointer().address() != window.hwnd.address()) return false;
        try (var a = Arena.ofConfined()) {
            var r = a.allocate(16, 4);
            if (GetClientRect.number(window.hwnd, r) == 0) return false;
            r.set(JAVA_INT, 0, r.get(JAVA_INT, 8) / 2);
            r.set(JAVA_INT, 4, r.get(JAVA_INT, 12) / 2);
            if (ClientToScreen.number(window.hwnd, r) == 0 || !register(true)) return false;
            r.set(JAVA_INT, 8, r.get(JAVA_INT, 0) + 1);
            r.set(JAVA_INT, 12, r.get(JAVA_INT, 4) + 1);
            if (ClipCursor.number(r) == 0) {
                register(false);
                return false;
            }
            ShowCursor.number(0);
            return pointer.update(true);
        }
    }

    /// Drops all native ownership before notifying the client.
    void unlock() {
        if (!pointer.isPointerLocked()) return;
        ClipCursor.number(MemorySegment.NULL);
        ShowCursor.number(1);
        register(false);
        pointer.update(false);
    }

    /// Converts relative raw counts to the current logical scale.
    public static float delta(int count, float scale) { return count / scale; }

    /// Ignores absolute devices and synthetic warp moves.
    private void raw(long handle, SurfaceEventListener target) {
        var abi = Win32ABI.CURRENT;
        int header = (int) abi.rawHeader.byteSize();
        int size = header + (int) abi.rawMouse.byteSize();
        try (var a = Arena.ofConfined()) {
            var data = a.allocate(size, 8);
            var bytes = a.allocateFrom(JAVA_INT, size);
            if (GetRawInputData.number(MemorySegment.ofAddress(handle), 0x10000003, data, bytes, header) != size
                    || data.get(JAVA_INT, 0) != 0 || (data.get(JAVA_SHORT, header) & 1) != 0) return;
            float scale = window.metrics().scaleFactor();
            float dx = delta(data.get(JAVA_INT, header + 12), scale);
            float dy = delta(data.get(JAVA_INT, header + 16), scale);
            if (dx != 0 || dy != 0) {
                target.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                        x, y, 0, 0, 0, buttons, modifiers(), System.nanoTime()).withRelativeDelta(dx, dy));
            }
        }
    }

    /// Converts optional SDK pen measurements, preserving contact pressure when unavailable.
    public static HostPointerEvent axes(HostPointerEvent sample, MemorySegment info, Win32ABI abi) {
        long at = abi.pointerInfo.byteSize();
        int flags = info.get(JAVA_INT, at), mask = info.get(JAVA_INT, at + 4);
        return sample.withStylusAxes((flags & 4) != 0 ? HostStylusTool.ERASER : HostStylusTool.TIP,
                (mask & 1) == 0 ? sample.pressure() : Math.clamp(info.get(JAVA_INT, at + 8) / 1024f, 0f, 1f),
                (mask & 4) == 0 ? 0 : (float) Math.toRadians(Math.clamp(info.get(JAVA_INT, at + 16), -90, 90)),
                (mask & 8) == 0 ? 0 : (float) Math.toRadians(Math.clamp(info.get(JAVA_INT, at + 20), -90, 90)),
                (mask & 2) == 0 ? 0 : (float) Math.toRadians(info.get(JAVA_INT, at + 12)));
    }

    /// Handles only PT_PEN. Other messages retain normal OS promotion.
    private boolean pen(int message, int id, SurfaceEventListener target) {
        if (!GetPointerType.available() || !GetPointerPenInfo.available()) return false;
        var abi = Win32ABI.CURRENT;
        try (var a = Arena.ofConfined()) {
            var type = a.allocate(JAVA_INT);
            if (GetPointerType.number(id, type) == 0 || type.get(JAVA_INT, 0) != 3) return false;
            var info = a.allocate(abi.penInfo);
            if (GetPointerPenInfo.number(id, info) == 0) return false;
            var point = info.asSlice(Win32ABI.offset(abi.pointerInfo, "ptPixelLocation"), 8);
            if (ScreenToClient.number(window.hwnd, point) == 0) return false;
            float scale = window.metrics().scaleFactor();
            var action = message == 0x246 ? HostPointerAction.DOWN
                    : message == 0x247 ? HostPointerAction.UP : HostPointerAction.MOVE;
            int held = (info.get(JAVA_INT, 12) & 4) == 0 ? 0 : 1;
            var sample = new HostPointerEvent(0x10000 + id, HostPointerKind.PEN, action,
                    point.get(JAVA_INT, 0) / scale, point.get(JAVA_INT, 4) / scale, 0, 0,
                    action == HostPointerAction.MOVE ? 0 : 1, held, modifiers(), System.nanoTime());
            target.onPointerEvent(axes(sample, info, abi));
            return true;
        }
    }
}
