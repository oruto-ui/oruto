package org.glavo.oruto.tui;

import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostPointerKind;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Incremental streaming parser decoding raw UTF-8, VT/CSI/SS3, CSI-u, SGR 1006 mouse,
/// bracketed paste, and terminal focus sequences into Oruto host events.
@SuppressWarnings("exports")
@NotNullByDefault
public final class VtInputParser {
    /// Oruto Shift modifier bit matching {@code KeyEvent.SHIFT}.
    public static final int MOD_SHIFT = 1;
    /// Oruto Control modifier bit matching {@code KeyEvent.CTRL}.
    public static final int MOD_CTRL = 2;
    /// Oruto Alt modifier bit matching {@code KeyEvent.ALT}.
    public static final int MOD_ALT = 4;
    /// Oruto Meta/Super modifier bit matching {@code KeyEvent.META}.
    public static final int MOD_META = 8;

    /// Virtual key codes aligned with {@code WindowHostSession}.
    private static final int VK_BACKSPACE = 8;
    private static final int VK_TAB = 9;
    private static final int VK_ENTER = 13;
    private static final int VK_ESCAPE = 27;
    private static final int VK_SPACE = 32;
    private static final int VK_PAGE_UP = 33;
    private static final int VK_PAGE_DOWN = 34;
    private static final int VK_END = 35;
    private static final int VK_HOME = 36;
    private static final int VK_LEFT = 37;
    private static final int VK_UP = 38;
    private static final int VK_RIGHT = 39;
    private static final int VK_DOWN = 40;
    private static final int VK_INSERT = 45;
    private static final int VK_DELETE = 46;
    private static final int VK_F1 = 112;

    /// Mouse wheel logical delta per notch (negative scrolls up / increments sliders).
    private static final float WHEEL_STEP = 48f;

    /// Receiver for decoded host input callbacks.
    @NotNullByDefault
    public interface Listener {
        /// Delivers a decoded key press, navigation key, or committed character.
        void onKey(HostKeyEvent event);

        /// Delivers a decoded SGR 1006 pointer sample in logical pixel coordinates.
        void onPointer(HostPointerEvent event);

        /// Delivers a bracketed paste UTF-8 payload.
        void onPaste(String text, long timestampNanos);

        /// Delivers terminal focus gain (`ESC [ I`) or loss (`ESC [ O`).
        void onFocusChanged(boolean focused);
    }

    /// Finite parser states.
    private enum State {
        GROUND,
        ESC,
        CSI,
        SS3,
        PASTE
    }

    /// Output callback sink.
    private final Listener listener;
    /// Current state-machine position.
    private State state = State.GROUND;
    /// Reusable buffer collecting CSI parameter/intermediate bytes.
    private final StringBuilder seq = new StringBuilder(32);
    /// Incremental UTF-8 decoder buffer for multi-byte characters split across reads.
    private final byte[] utf8Buf = new byte[4];
    /// Number of UTF-8 bytes accumulated so far.
    private int utf8Len;
    /// Expected total length of the in-progress UTF-8 scalar.
    private int utf8Expected;
    /// Raw UTF-8 accumulator for bracketed paste payloads.
    private final ByteArrayOutputStream pasteBuf = new ByteArrayOutputStream(256);
    /// Tail matcher detecting `ESC [ 2 0 1 ~` inside bracketed paste.
    private int pasteEndMatch;
    /// Currently pressed mouse buttons bitmask (1=left, 2=right, 4=middle).
    private int buttonsMask;
    /// Last decoded paste end sentinel.
    private static final byte[] PASTE_END = "\u001b[201~".getBytes(StandardCharsets.US_ASCII);

    /// Creates a streaming parser bound to {@code listener}.
    public VtInputParser(Listener listener) {
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    /// Feeds a chunk of raw bytes from the terminal transport.
    public void feed(byte[] bytes, int offset, int length, long timestampNanos) {
        Objects.checkFromIndexSize(offset, length, bytes.length);
        int end = offset + length;
        for (int i = offset; i < end; i++) {
            feedByte(bytes[i] & 0xFF, timestampNanos);
        }
    }

    /// Returns whether the parser is holding an ambiguous lone ESC byte waiting for a timeout.
    public boolean hasPendingEscape() {
        return state == State.ESC;
    }

    /// Flushes a standalone Escape key press when no follow-up sequence byte arrives before timeout.
    public void flushPendingEscape(long timestampNanos) {
        if (state == State.ESC) {
            state = State.GROUND;
            emitKey(VK_ESCAPE, null, 0, timestampNanos);
        }
    }

    /// Advances the state machine by one unsigned byte.
    private void feedByte(int b, long ts) {
        switch (state) {
            case GROUND -> handleGround(b, ts);
            case ESC -> handleEsc(b, ts);
            case CSI -> handleCsi(b, ts);
            case SS3 -> handleSs3(b, ts);
            case PASTE -> handlePaste(b, ts);
        }
    }

    /// Decodes UTF-8 scalars and C0 control bytes in the normal ground state.
    private void handleGround(int b, long ts) {
        if (utf8Expected > 0) {
            if ((b & 0xC0) == 0x80) {
                utf8Buf[utf8Len++] = (byte) b;
                if (utf8Len == utf8Expected) {
                    String ch = new String(utf8Buf, 0, utf8Len, StandardCharsets.UTF_8);
                    utf8Len = 0;
                    utf8Expected = 0;
                    emitKey(0, ch, 0, ts);
                }
                return;
            }
            // Invalid continuation byte: discard partial UTF-8 sequence and process current byte normally.
            utf8Len = 0;
            utf8Expected = 0;
        }

        if (b == 0x1B) {
            state = State.ESC;
            return;
        }
        if (b < 0x80) {
            handleAscii(b, 0, ts);
            return;
        }
        if ((b & 0xE0) == 0xC0) {
            utf8Buf[0] = (byte) b;
            utf8Len = 1;
            utf8Expected = 2;
        } else if ((b & 0xF0) == 0xE0) {
            utf8Buf[0] = (byte) b;
            utf8Len = 1;
            utf8Expected = 3;
        } else if ((b & 0xF8) == 0xF0) {
            utf8Buf[0] = (byte) b;
            utf8Len = 1;
            utf8Expected = 4;
        }
    }

    /// Handles bytes immediately following ESC (`0x1B`).
    private void handleEsc(int b, long ts) {
        if (b == '[') {
            seq.setLength(0);
            state = State.CSI;
        } else if (b == 'O') {
            state = State.SS3;
        } else if (b == 0x1B) {
            // Double ESC emits one standalone Escape and remains in ESC state.
            emitKey(VK_ESCAPE, null, 0, ts);
        } else {
            state = State.GROUND;
            if (b < 0x80) {
                handleAscii(b, MOD_ALT, ts);
            }
        }
    }

    /// Collects CSI parameter bytes until a final byte in `0x40..0x7E` arrives.
    private void handleCsi(int b, long ts) {
        if (b >= 0x40 && b <= 0x7E) {
            String params = seq.toString();
            seq.setLength(0);
            state = State.GROUND;
            dispatchCsi(params, (char) b, ts);
            return;
        }
        if (b == 0x1B) {
            // Abort malformed CSI and begin new escape.
            seq.setLength(0);
            state = State.ESC;
            return;
        }
        if (seq.length() < 64) {
            seq.append((char) b);
        }
    }

    /// Handles single-character SS3 application-cursor and function-key sequences.
    private void handleSs3(int b, long ts) {
        state = State.GROUND;
        switch (b) {
            case 'A' -> emitKey(VK_UP, null, 0, ts);
            case 'B' -> emitKey(VK_DOWN, null, 0, ts);
            case 'C' -> emitKey(VK_RIGHT, null, 0, ts);
            case 'D' -> emitKey(VK_LEFT, null, 0, ts);
            case 'H' -> emitKey(VK_HOME, null, 0, ts);
            case 'F' -> emitKey(VK_END, null, 0, ts);
            case 'P' -> emitKey(VK_F1, null, 0, ts);
            case 'Q' -> emitKey(VK_F1 + 1, null, 0, ts);
            case 'R' -> emitKey(VK_F1 + 2, null, 0, ts);
            case 'S' -> emitKey(VK_F1 + 3, null, 0, ts);
            default -> {}
        }
    }

    /// Buffers raw bytes inside bracketed paste until `ESC [ 2 0 1 ~` is matched.
    private void handlePaste(int b, long ts) {
        if (b == (PASTE_END[pasteEndMatch] & 0xFF)) {
            pasteEndMatch++;
            if (pasteEndMatch == PASTE_END.length) {
                pasteEndMatch = 0;
                state = State.GROUND;
                String pasted = pasteBuf.toString(StandardCharsets.UTF_8);
                pasteBuf.reset();
                listener.onPaste(pasted, ts);
            }
            return;
        }
        if (pasteEndMatch > 0) {
            pasteBuf.write(PASTE_END, 0, pasteEndMatch);
            pasteEndMatch = 0;
            if (b == (PASTE_END[0] & 0xFF)) {
                pasteEndMatch = 1;
                return;
            }
        }
        pasteBuf.write(b);
    }

    /// Translates an ASCII byte with optional Alt modifier into an Oruto host key event.
    private void handleAscii(int b, int extraMods, long ts) {
        switch (b) {
            case '\r', '\n' -> emitKey(VK_ENTER, null, extraMods, ts);
            case '\t' -> emitKey(VK_TAB, null, extraMods, ts);
            case 0x7F, 0x08 -> emitKey(VK_BACKSPACE, null, extraMods, ts);
            case 0x00 -> emitKey(VK_SPACE, null, extraMods | MOD_CTRL, ts);
            default -> {
                if (b >= 1 && b <= 26) {
                    int vk = 'A' + (b - 1);
                    emitKey(vk, null, extraMods | MOD_CTRL, ts);
                } else if (b >= 0x20 && b < 0x7F) {
                    char ch = (char) b;
                    int vk = vkForAscii(ch);
                    int mods = extraMods;
                    if (ch >= 'A' && ch <= 'Z') {
                        mods |= MOD_SHIFT;
                    }
                    String text = (extraMods & (MOD_ALT | MOD_CTRL)) != 0 ? null : String.valueOf(ch);
                    emitKey(vk, text, mods, ts);
                }
            }
        }
    }

    /// Dispatches a completed CSI sequence.
    private void dispatchCsi(String params, char finalChar, long ts) {
        if (params.isEmpty() && finalChar == 'I') {
            listener.onFocusChanged(true);
            return;
        }
        if (params.isEmpty() && finalChar == 'O') {
            listener.onFocusChanged(false);
            return;
        }
        if (finalChar == 'Z') {
            emitKey(VK_TAB, null, MOD_SHIFT, ts);
            return;
        }
        if ((finalChar == 'M' || finalChar == 'm') && params.startsWith("<")) {
            dispatchSgrMouse(params.substring(1), finalChar == 'M', ts);
            return;
        }
        if (finalChar == 'u') {
            dispatchCsiU(params, ts);
            return;
        }
        if (finalChar == '~') {
            if (params.equals("200")) {
                pasteBuf.reset();
                pasteEndMatch = 0;
                state = State.PASTE;
                return;
            }
            dispatchTilde(params, ts);
            return;
        }

        int mods = parseXtermModifier(params);
        switch (finalChar) {
            case 'A' -> emitKey(VK_UP, null, mods, ts);
            case 'B' -> emitKey(VK_DOWN, null, mods, ts);
            case 'C' -> emitKey(VK_RIGHT, null, mods, ts);
            case 'D' -> emitKey(VK_LEFT, null, mods, ts);
            case 'H' -> emitKey(VK_HOME, null, mods, ts);
            case 'F' -> emitKey(VK_END, null, mods, ts);
            case 'P' -> emitKey(VK_F1, null, mods, ts);
            case 'Q' -> emitKey(VK_F1 + 1, null, mods, ts);
            case 'R' -> emitKey(VK_F1 + 2, null, mods, ts);
            case 'S' -> emitKey(VK_F1 + 3, null, mods, ts);
            default -> {}
        }
    }

    /// Dispatches CSI `n;m~` navigation and function keys.
    private void dispatchTilde(String params, long ts) {
        int[] parts = parseInts(params);
        int code = parts.length > 0 ? parts[0] : 0;
        int mods = parts.length > 1 ? decodeModifierParam(parts[1]) : 0;
        int vk = switch (code) {
            case 1, 7 -> VK_HOME;
            case 2 -> VK_INSERT;
            case 3 -> VK_DELETE;
            case 4, 8 -> VK_END;
            case 5 -> VK_PAGE_UP;
            case 6 -> VK_PAGE_DOWN;
            case 11 -> VK_F1;
            case 12 -> VK_F1 + 1;
            case 13 -> VK_F1 + 2;
            case 14 -> VK_F1 + 3;
            case 15 -> VK_F1 + 4;
            case 17 -> VK_F1 + 5;
            case 18 -> VK_F1 + 6;
            case 19 -> VK_F1 + 7;
            case 20 -> VK_F1 + 8;
            case 21 -> VK_F1 + 9;
            case 23 -> VK_F1 + 10;
            case 24 -> VK_F1 + 11;
            default -> 0;
        };
        if (vk != 0) {
            emitKey(vk, null, mods, ts);
        }
    }

    /// Dispatches modern CSI-u (Kitty / fixterms) keyboard events `\u001b[codepoint;modifiers u`.
    private void dispatchCsiU(String params, long ts) {
        int[] parts = parseInts(params);
        if (parts.length == 0) return;
        int cp = parts[0];
        int mods = parts.length > 1 ? decodeModifierParam(parts[1]) : 0;
        if (cp == 13) {
            emitKey(VK_ENTER, null, mods, ts);
        } else if (cp == 9) {
            emitKey(VK_TAB, null, mods, ts);
        } else if (cp == 27) {
            emitKey(VK_ESCAPE, null, mods, ts);
        } else if (cp == 127 || cp == 8) {
            emitKey(VK_BACKSPACE, null, mods, ts);
        } else if (Character.isValidCodePoint(cp)) {
            int vk = cp < 128 ? vkForAscii((char) cp) : 0;
            boolean printable = (mods & (MOD_CTRL | MOD_ALT | MOD_META)) == 0 && cp >= 0x20;
            @Nullable String text = printable ? new String(Character.toChars(cp)) : null;
            emitKey(vk, text, mods, ts);
        }
    }

    /// Decodes an SGR 1006 mouse sequence (`Cb;Cx;CyM` or `Cb;Cx;Cym`).
    private void dispatchSgrMouse(String body, boolean press, long ts) {
        int[] parts = parseInts(body);
        if (parts.length < 3) return;
        int cb = parts[0];
        int cx = Math.max(1, parts[1]);
        int cy = Math.max(1, parts[2]);

        int mods = 0;
        if ((cb & 4) != 0) mods |= MOD_SHIFT;
        if ((cb & 8) != 0) mods |= MOD_ALT;
        if ((cb & 16) != 0) mods |= MOD_CTRL;

        boolean motion = (cb & 32) != 0;
        boolean wheel = (cb & 64) != 0;
        int btnCode = cb & 3;

        float lx = TuiMetrics.vtColumnToLogicalX(cx);
        float ly = TuiMetrics.vtRowToLogicalY(cy);

        if (wheel) {
            float dy = btnCode == 0 ? -WHEEL_STEP : btnCode == 1 ? WHEEL_STEP : 0f;
            float dx = btnCode == 2 ? -WHEEL_STEP : btnCode == 3 ? WHEEL_STEP : 0f;
            listener.onPointer(new HostPointerEvent(0, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                    lx, ly, dx, dy, 0, buttonsMask, mods, ts, HostScrollSource.WHEEL, HostScrollPhase.NONE, false, false));
            return;
        }

        int button = switch (btnCode) {
            case 0 -> 1; // Left
            case 1 -> 2; // Middle
            case 2 -> 3; // Right
            default -> 0; // Release / no button
        };
        int maskBit = switch (button) {
            case 1 -> 1;
            case 2 -> 4;
            case 3 -> 2;
            default -> 0;
        };

        HostPointerAction action;
        if (motion) {
            action = HostPointerAction.MOVE;
        } else if (press) {
            action = HostPointerAction.DOWN;
            buttonsMask |= maskBit;
        } else {
            action = HostPointerAction.UP;
            buttonsMask &= ~maskBit;
        }
        listener.onPointer(new HostPointerEvent(0, HostPointerKind.MOUSE, action,
                lx, ly, 0f, 0f, action == HostPointerAction.MOVE ? 0 : button, buttonsMask, mods, ts));
    }

    /// Emits a key-down event to the registered listener.
    private void emitKey(int vk, @Nullable String text, int mods, long ts) {
        listener.onKey(new HostKeyEvent(HostKeyAction.DOWN, vk, 0, text, mods, ts));
    }

    /// Parses the optional xterm modifier parameter from CSI sequences such as `1;5`.
    private static int parseXtermModifier(String params) {
        int semi = params.indexOf(';');
        if (semi < 0) return 0;
        int[] parts = parseInts(params);
        return parts.length > 1 ? decodeModifierParam(parts[1]) : 0;
    }

    /// Converts an xterm 1-based modifier mask (`1 + shift + 2*alt + 4*ctrl + 8*meta`) into Oruto flags.
    private static int decodeModifierParam(int param) {
        int bits = Math.max(0, param - 1);
        int mods = 0;
        if ((bits & 1) != 0) mods |= MOD_SHIFT;
        if ((bits & 2) != 0) mods |= MOD_ALT;
        if ((bits & 4) != 0) mods |= MOD_CTRL;
        if ((bits & 8) != 0) mods |= MOD_META;
        return mods;
    }

    /// Parses semicolon-delimited non-negative decimal integers, ignoring malformed tokens safely.
    private static int[] parseInts(String s) {
        if (s.isEmpty()) return new int[0];
        int count = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ';') count++;
        }
        int[] out = new int[count];
        int idx = 0;
        int value = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ';') {
                out[idx++] = value;
                value = 0;
            } else if (c >= '0' && c <= '9') {
                value = value * 10 + (c - '0');
            }
        }
        out[idx] = value;
        return out;
    }

    /// Maps ASCII alphanumerics and space to Oruto virtual key codes.
    private static int vkForAscii(char ch) {
        if (ch == ' ') return VK_SPACE;
        if (ch >= 'a' && ch <= 'z') return Character.toUpperCase(ch);
        if (ch >= 'A' && ch <= 'Z') return ch;
        if (ch >= '0' && ch <= '9') return ch;
        return 0;
    }
}
