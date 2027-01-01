package org.glavo.oruto.terminal.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.terminal.*;
import org.glavo.oruto.terminal.spi.TerminalExtensionHandler;
import org.jetbrains.annotations.Nullable;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Incremental VT parser. The UTF-8 decoder and control-string framing persist across transport reads.
@NotNullByDefault
public final class VTParser {
    /// VT500 parser states plus application command framing.
    @NotNullByDefault
    private enum State {
        /// Printable text and C0 controls.
        GROUND,
        /// Escape introducer.
        ESCAPE,
        /// Escape intermediate bytes.
        ESCAPE_INTERMEDIATE,
        /// Control sequence introducer.
        CSI_ENTRY,
        /// Numeric or private parameters.
        CSI_PARAM,
        /// Intermediate bytes before the CSI final.
        CSI_INTERMEDIATE,
        /// Invalid sequence up to its final byte.
        CSI_IGNORE,
        /// Operating system command.
        OSC_STRING,
        /// Device control introducer.
        DCS_ENTRY,
        /// Device parameters.
        DCS_PARAM,
        /// Device intermediates.
        DCS_INTERMEDIATE,
        /// Device payload.
        DCS_PASSTHROUGH,
        /// Invalid device string up to ST.
        DCS_IGNORE,
        /// Application program command.
        APC_STRING,
        /// Ignored start-of-string or privacy message.
        SOS_PM_STRING
    }

    /// Screen and terminal modes.
    private final TerminalBuffer b;
    /// Responses to device queries.
    private final Consumer<String> reply;
    /// Clipboard requests delegated to the owner thread.
    private final Consumer<@Nullable String> clipboard;
    /// Unknown protocol receiver.
    public TerminalExtensionHandler extensions = new TerminalExtensionHandler() {};
    /// Palette for color queries.
    public TerminalColorScheme scheme = TerminalColorScheme.DARK;
    /// Current parser state.
    private State state = State.GROUND;
    /// Parameters and intermediate bytes.
    private final StringBuilder header = new StringBuilder();
    /// Reusable payload bounded to 64 KiB.
    private final ByteArrayOutputStream data = new ByteArrayOutputStream();
    /// Partial string terminator and discarded oversize payload.
    private boolean escaped, overflow;
    /// Pending UTF-8 scalar, continuation count and minimum valid scalar.
    private int scalar, remaining, minimum;
    /// Reusable numeric parameter space.
    private final int[] params = new int[256];
    /// Whether the separator before each parameter is a colon.
    private final boolean[] sub = new boolean[256];
    /// Number of decoded parameters.
    private int count;
    /// Private introducer, or zero.
    private char prefix;

    /// Creates a parser for one session.
    public VTParser(TerminalBuffer buffer, Consumer<String> reply, Consumer<@Nullable String> clipboard) {
        b = buffer;
        this.reply = reply;
        this.clipboard = clipboard;
    }

    /// Consumes a transport batch without retaining the supplied bytes.
    public void feed(byte[] bytes, int offset, int length) {
        for (int i = offset; i < offset + length; i++) accept(bytes[i] & 255);
    }

    /// Flushes a truncated UTF-8 scalar at EOF.
    public void finish() {
        if (remaining != 0) b.print(0xfffd);
        remaining = 0;
        b.sync = false;
    }

    /// Separates text decoding from byte-oriented VT commands.
    private void accept(int c) {
        if (remaining > 0) {
            if ((c & 0xc0) == 0x80) {
                scalar = (scalar << 6) | (c & 63);
                if (--remaining == 0) {
                    b.print(scalar < minimum || scalar > 0x10ffff || scalar >= 0xd800 && scalar <= 0xdfff
                            ? 0xfffd : scalar);
                }
                return;
            }
            finishScalar();
        }
        if (c == 24 || c == 26) {
            state = State.GROUND;
            escaped = false;
            return;
        }
        if (state == State.OSC_STRING || state == State.DCS_PASSTHROUGH || state == State.DCS_IGNORE
                || state == State.APC_STRING || state == State.SOS_PM_STRING) {
            if (escaped && c == '\\' || c == 7 && state == State.OSC_STRING) {
                escaped = false;
                finishString();
                return;
            }
            if (escaped) {
                escaped = false;
                state = State.ESCAPE;
                header.setLength(0);
            } else {
                if (c == 27) escaped = true;
                else if (state != State.DCS_IGNORE && state != State.SOS_PM_STRING) {
                    if (data.size() == 65536) overflow = true;
                    else data.write(c);
                }
                return;
            }
        }
        if (c == 27) {
            state = State.ESCAPE;
            header.setLength(0);
        } else if (c < 32) control(c);
        else if (c == 127) return;
        else if (state == State.GROUND) {
            if (c < 128) b.print(c);
            else if (c >= 194 && c <= 244) {
                remaining = c < 224 ? 1 : c < 240 ? 2 : 3;
                scalar = c & (63 >> remaining);
                minimum = remaining == 1 ? 128 : remaining == 2 ? 2048 : 65536;
            } else b.print(0xfffd);
        } else if (state == State.ESCAPE || state == State.ESCAPE_INTERMEDIATE) escape(c);
        else sequence(c);
    }

    /// Emits a replacement and reprocesses the non-continuation separately.
    private void finishScalar() {
        remaining = 0;
        b.print(0xfffd);
    }

    /// Executes control characters independently of the surrounding CSI.
    private void control(int c) {
        var s = b.screen;
        switch (c) {
            case 8 -> s.move(s.x - 1, s.y);
            case 9 -> {
                int tab = s.tabs.nextSetBit(s.x + 1);
                s.move(tab < 0 ? s.columns - 1 : tab, s.y);
            }
            case 10, 11, 12 -> s.index(false);
            case 13 -> s.move(0, s.y);
        }
    }

    /// Enters a length-limited string state.
    private void string(State next) {
        data.reset();
        overflow = false;
        state = next;
    }

    /// Implements ESC dispatch and consumes unsupported intermediate forms.
    private void escape(int c) {
        if (c >= 32 && c < 48) {
            state = State.ESCAPE_INTERMEDIATE;
            return;
        }
        boolean plain = state == State.ESCAPE;
        state = State.GROUND;
        if (!plain) return;
        var s = b.screen;
        switch (c) {
            case '[' -> state = State.CSI_ENTRY;
            case ']' -> string(State.OSC_STRING);
            case 'P' -> state = State.DCS_ENTRY;
            case '_' -> string(State.APC_STRING);
            case 'X', '^' -> string(State.SOS_PM_STRING);
            case 'D' -> s.index(false);
            case 'E' -> { s.x = 0; s.index(false); }
            case 'M' -> s.index(true);
            case 'H' -> s.tabs.set(s.x);
            case '7' -> s.save();
            case '8' -> s.restore();
            case 'c' -> b.reset();
        }
    }

    /// Validates byte classes and discards invalid headers without leaking payload into text.
    private void sequence(int c) {
        boolean dcs = state == State.DCS_ENTRY || state == State.DCS_PARAM || state == State.DCS_INTERMEDIATE;
        if (c >= 64 && c <= 126) {
            if (dcs) {
                header.append((char) c);
                string(State.DCS_PASSTHROUGH);
            } else {
                if (state != State.CSI_IGNORE) csi((char) c);
                state = State.GROUND;
            }
            return;
        }
        boolean intermediate = state == State.CSI_INTERMEDIATE || state == State.DCS_INTERMEDIATE;
        if (state == State.CSI_IGNORE) return;
        if (header.length() >= 240 || c > 63 || c >= 48 && intermediate || c >= 60 && !header.isEmpty()) {
            state = dcs ? State.DCS_IGNORE : State.CSI_IGNORE;
            return;
        }
        if (c < 48) state = dcs ? State.DCS_INTERMEDIATE : State.CSI_INTERMEDIATE;
        else state = dcs ? State.DCS_PARAM : State.CSI_PARAM;
        header.append((char) c);
    }

    /// Dispatches a complete string only. Binary extensions receive an independent payload.
    private void finishString() {
        var kind = state;
        state = State.GROUND;
        if (overflow) return;
        switch (kind) {
            case OSC_STRING -> {
                String value = data.toString(UTF_8);
                int sep = value.indexOf(';');
                if (sep > 0) osc(number(value.substring(0, sep), -1), value.substring(sep + 1));
            }
            case APC_STRING -> extensions.onApc(data.toByteArray());
            case DCS_PASSTHROUGH -> extensions.onDcs(header.toString(), data.toByteArray());
            default -> { }
        }
    }

    /// Safely parses an optional OSC integer.
    private static int number(String value, int fallback) {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    /// Handles window metadata, links, command boundaries and safe clipboard requests.
    private void osc(int code, String value) {
        var s = b.screen;
        switch (code) {
            case 0, 2 -> b.title = value;
            case 7 -> b.cwd = value;
            case 8 -> {
                int sep = value.indexOf(';');
                if (sep >= 0) b.link(value.substring(0, sep), value.substring(sep + 1));
            }
            case 9 -> {
                var parts = value.split(";", 3);
                if (parts.length < 2 || !parts[0].equals("4")) {
                    extensions.onOsc(code, value);
                    return;
                }
                int state = number(parts[1], -1);
                if (state >= 0 && state <= 4) b.progress = new TerminalProgress(TerminalProgress.State.values()[state],
                        parts.length > 2 ? number(parts[2], 0) : 0);
            }
            case 10, 11, 12 -> {
                if (!value.equals("?")) return;
                Color c = (code == 10 ? scheme.foreground() : code == 11 ? scheme.background() : scheme.cursor()).toSRGB();
                reply.accept("\033]" + code + ";rgb:" + hex(c.c0()) + "/" + hex(c.c1()) + "/" + hex(c.c2()) + "\033\\");
            }
            case 52 -> {
                int sep = value.indexOf(';');
                if (sep < 0) return;
                String content = value.substring(sep + 1);
                if (content.equals("?")) clipboard.accept(null);
                else {
                    try { clipboard.accept(new String(Base64.getDecoder().decode(content), UTF_8)); }
                    catch (IllegalArgumentException ignored) { /* Invalid base64. */ }
                }
            }
            case 133 -> {
                if (value.isEmpty()) return;
                int index = value.charAt(0) - 'A';
                if (index < 0 || index > 3) return;
                @Nullable Integer exit = index == 3 && value.startsWith("D;") ? number(value.substring(2), 0) : null;
                if (s.markers.size() == 4096) s.markers.removeFirst();
                s.markers.add(new TerminalCommandMarker(s.first() + s.y, TerminalCommandMarker.State.values()[index], exit));
            }
            default -> extensions.onOsc(code, value);
        }
    }

    /// Four-digit xterm color response component.
    private static String hex(float channel) {
        return Integer.toHexString(65536 + Math.clamp(Math.round(channel * 65535), 0, 65535)).substring(1);
    }

    /// Reports the active scheme using the terminal's background luminance.
    public void reportScheme() {
        var c = scheme.background().toSRGB();
        reply.accept(c.c0() * .2126 + c.c1() * .7152 + c.c2() * .0722 < .5 ? "\033[?997;1n" : "\033[?997;2n");
    }

    /// Decodes numeric parameters without per-command arrays or strings.
    private void csi(char command) {
        count = 1;
        params[0] = -1;
        sub[0] = false;
        prefix = 0;
        boolean space = false;
        for (int i = 0; i < header.length(); i++) {
            char c = header.charAt(i);
            if (i == 0 && c >= '<') prefix = c;
            else if (c == ';' || c == ':') {
                sub[count] = c == ':';
                params[count++] = -1;
            } else if (c >= '0' && c <= '9') {
                params[count - 1] = Math.min(999999, Math.max(0, params[count - 1]) * 10 + c - '0');
            } else if (c == ' ' && command == 'q' && i + 1 == header.length()) space = true;
            else return;
        }
        var s = b.screen;
        int p = Math.max(0, params[0]), n = Math.max(1, p);
        if (command == 'u' && prefix != 0) {
            switch (prefix) {
                case '>' -> {
                    if (s.stack.size() >= 32) s.stack.removeLast();
                    s.stack.push(s.kitty);
                    s.kitty = p & 31;
                }
                case '<' -> {
                    for (int i = 0; i < n && !s.stack.isEmpty(); i++) s.kitty = s.stack.pop();
                }
                case '=' -> s.kitty = switch (count > 1 ? params[1] : 1) {
                    case 2 -> s.kitty | (p & 31);
                    case 3 -> s.kitty & ~p;
                    default -> p & 31;
                };
                case '?' -> reply.accept("\033[?" + s.kitty + "u");
            }
            return;
        }
        if (command == 'h' || command == 'l') {
            for (int i = 0; i < count; i++) mode(params[i], command == 'h');
            return;
        }
        if (command == 'c' && p == 0) {
            if (prefix == '>') reply.accept("\033[>0;1;0c");
            else if (prefix == 0) reply.accept("\033[?62;22c");
            return;
        }
        if (prefix != 0) {
            if (prefix == '?' && command == 'n' && p == 996) reportScheme();
            return;
        }
        int origin = b.originMode ? s.top : 0;
        int end = b.originMode ? s.bottom : s.rows - 1;
        switch (command) {
            case 'A', 'F' -> s.move(command == 'F' ? 0 : s.x, Math.max(s.y >= s.top ? s.top : 0, s.y - n));
            case 'B', 'E', 'e' -> s.move(command == 'E' ? 0 : s.x, Math.min(s.y <= s.bottom ? s.bottom : end, s.y + n));
            case 'C', 'a' -> s.move(s.x + n, s.y);
            case 'D' -> s.move(s.x - n, s.y);
            case 'G', '\u0060' -> s.move(n - 1, s.y);
            case 'd' -> s.move(s.x, Math.min(end, origin + n - 1));
            case 'H', 'f' -> s.move(count > 1 ? params[1] - 1 : 0, Math.min(end, origin + n - 1));
            case 'J', 'K' -> s.erase(p, command == 'J');
            case 'X' -> s.row(s.y).erase(s.x, Math.min(s.columns, s.x + n), s.attrs, s.bg);
            case 'L', 'M' -> {
                if (s.y >= s.top && s.y <= s.bottom) {
                    s.scroll(s.y, command == 'L' ? -n : n, false);
                    s.move(0, s.y);
                }
            }
            case '@', 'P' -> s.shift(n, command == '@');
            case 'S', 'T' -> s.scroll(s.top, command == 'S' ? n : -n, true);
            case 's' -> s.save();
            case 'u' -> s.restore();
            case 'r' -> {
                int bottom = count > 1 && params[1] > 0 ? params[1] : s.rows;
                if (n < bottom && bottom <= s.rows) {
                    s.top = n - 1;
                    s.bottom = bottom - 1;
                    s.move(0, b.originMode ? s.top : 0);
                }
            }
            case 'g' -> {
                if (p == 0) s.tabs.clear(s.x);
                else if (p == 3) s.tabs.clear();
            }
            case 'n' -> {
                if (p == 5) reply.accept("\033[0n");
                if (p == 6) reply.accept("\033[" + (s.y + 1 - origin) + ";" + (s.x + 1) + "R");
            }
            case 'q' -> {
                if (space && n <= 6) b.cursorStyle = TerminalCursorStyle.values()[n - 1];
            }
            case 'm' -> rendition(s);
        }
    }

    /// Changes a private DEC or ANSI mode.
    private void mode(int p, boolean set) {
        if (prefix == 0 && p == 4) b.insert = set;
        if (prefix != '?') return;
        switch (p) {
            case 1 -> b.applicationCursor = set;
            case 6 -> {
                b.originMode = set;
                b.screen.move(0, set ? b.screen.top : 0);
            }
            case 7 -> b.wrap = set;
            case 25 -> b.cursorVisible = set;
            case 47, 1047, 1049 -> b.alternate(set);
            case 1000 -> b.mousePress = set;
            case 1002 -> b.mouseDrag = set;
            case 1003 -> b.mouseMotion = set;
            case 1004 -> b.focusReporting = set;
            case 1006 -> b.sgrMouse = set;
            case 2004 -> b.bracketedPaste = set;
            case 2026 -> b.sync = set;
            case 2031 -> b.reportScheme = set;
        }
    }

    /// Packs SGR flags and color encodings independently of the OSC 8 identity.
    private void rendition(TerminalBuffer.Screen s) {
        for (int i = 0; i < count; i++) {
            if (sub[i]) continue;
            int code = Math.max(0, params[i]);
            switch (code) {
                case 0 -> {
                    s.attrs &= ~65535L;
                    s.fg = s.bg = s.ul = 0;
                }
                case 1, 2, 3 -> s.attrs |= 1 << (code - 1);
                case 4, 21, 24 -> {
                    int style = code == 24 ? 0 : code == 21 ? 2 : 1;
                    if (code == 4 && i + 1 < count && sub[i + 1]) style = Math.clamp(params[++i], 0, 5);
                    s.attrs = (s.attrs & ~(7L << 7)) | (style << 7);
                }
                case 5, 6 -> s.attrs |= 8;
                case 7, 8, 9 -> s.attrs |= 1 << (code - 3);
                case 22 -> s.attrs &= ~3L;
                case 23 -> s.attrs &= ~4L;
                case 25 -> s.attrs &= ~8L;
                case 27, 28, 29 -> s.attrs &= ~(1L << (code - 23));
                case 39, 49, 59 -> color(s, code, 0, 0);
                case 38, 48, 58 -> {
                    if (++i >= count) return;
                    if (params[i] == 5 && i + 1 < count) {
                        color(s, code, 1, Math.clamp(params[++i], 0, 255));
                    } else if (params[i] == 2) {
                        if (i + 4 < count && sub[i + 4]) i++;
                        if (i + 3 >= count) return;
                        int rgb = 0;
                        for (int j = 0; j < 3; j++) rgb = (rgb << 8) | Math.clamp(params[++i], 0, 255);
                        color(s, code, 2, rgb);
                    }
                }
                default -> {
                    int base = code >= 90 ? code - 60 : code;
                    if (base >= 30 && base <= 37 || base >= 40 && base <= 47) {
                        color(s, base, 1, base % 10 + (code >= 90 ? 8 : 0));
                    }
                }
            }
        }
    }

    /// Updates one color tag and its primitive payload.
    private static void color(TerminalBuffer.Screen s, int code, int tag, int value) {
        int shift = code < 40 ? 10 : code < 50 ? 12 : 14;
        s.attrs = (s.attrs & ~(3L << shift)) | (long) tag << shift;
        if (shift == 10) s.fg = value;
        else if (shift == 12) s.bg = value;
        else s.ul = value;
    }
}
