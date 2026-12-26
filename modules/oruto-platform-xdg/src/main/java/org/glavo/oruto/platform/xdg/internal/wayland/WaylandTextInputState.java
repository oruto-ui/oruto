package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.spi.ime.*;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pending text-input-v3 edits. Only done publishes changes to the focused editor.
@NotNullByDefault
public final class WaylandTextInputState {
    /// Document slice excluding provisional characters.
    @NotNullByDefault
    public record Context(String text, int base, int start, int end) {
        /// Limits the UTF-8 payload to the protocol maximum without splitting code points.
        public static Context slice(String text, int base, int start, int end) {
            if (end - start > 4000 || bytes(text, start, end) > 4000) return new Context("", base + start, 0, 0);
            int available = 4000 - bytes(text, start, end);
            int left = advance(text, start, available / 2, false);
            int right = advance(text, end, available - bytes(text, left, start), true);
            left = advance(text, start, available - bytes(text, end, right), false);
            return new Context(text.substring(left, right), base + left, start - left, end - left);
        }

        /// Wire offset of the selection anchor.
        public int anchorBytes() { return bytes(text, 0, start); }
        /// Wire offset of the cursor.
        public int cursorBytes() { return bytes(text, 0, end); }
    }

    /// Context associated with the current activation.
    private Context context = new Context("", 0, 0, 0);
    /// Composition visible to the editor.
    private boolean composing;
    /// Buffered replacement and provisional strings.
    private @Nullable String committed, preedit;
    /// Pending wire offsets in bytes.
    private int begin, end, before, after;
    /// Receiver of complete operations.
    private final Consumer<ImeEvent> sink;

    /// Starts with no pending composition.
    public WaylandTextInputState(Consumer<ImeEvent> sink) { this.sink = sink; }

    /// Sets the committed document window.
    public void context(Context value) { context = value; }

    /// Counts bytes for a Unicode scalar.
    private static int width(int cp) { return cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4; }

    /// UTF-8 length between two UTF-16 boundaries.
    private static int bytes(String s, int a, int b) {
        int total = 0;
        while (a < b) {
            int cp = s.codePointAt(a);
            total += width(cp);
            a += Character.charCount(cp);
        }
        return total;
    }

    /// Clamps a byte count to the last complete scalar in the requested direction.
    private static int advance(String s, int pos, int remaining, boolean forward) {
        while (forward ? pos < s.length() : pos > 0) {
            int cp = forward ? s.codePointAt(pos) : s.codePointBefore(pos);
            if (remaining < width(cp)) break;
            remaining -= width(cp);
            pos += (forward ? 1 : -1) * Character.charCount(cp);
        }
        return pos;
    }

    /// Stages a nullable preedit and its selection.
    public void preeditString(@Nullable String text, int startBytes, int endBytes) {
        preedit = text == null ? "" : text;
        begin = advance(preedit, 0, startBytes, true);
        end = advance(preedit, 0, endBytes, true);
    }

    /// Stages committed text.
    public void commitString(@Nullable String text) { committed = text == null ? "" : text; }

    /// Stages deletion around the committed selection.
    public void deleteSurroundingText(int beforeBytes, int afterBytes) {
        before = beforeBytes;
        after = afterBytes;
    }

    /// Clears unreported edits.
    private void clear() {
        committed = preedit = null;
        before = after = begin = end = 0;
    }

    /// Discards staged events from a stale serial without disturbing active composition.
    public void discardPending() {
        clear();
    }

    /// Publishes deletion and insertion as one replacement before any new preedit.
    public void done(int serial) {
        @Nullable String next = preedit;
        @Nullable String value = committed;
        int a = Math.min(begin, end), b = Math.max(begin, end);
        int first = -1, last = -1;
        if ((before | after) != 0 && before >= 0 && after >= 0 && !context.text.isEmpty()) {
            first = context.base + advance(context.text, context.start, before, false);
            last = context.base + advance(context.text, context.end, after, true);
            if (value == null) value = "";
        }
        clear();
        if (value != null) {
            composing = false;
            sink.accept(new ImeEvent(ImeEventKind.COMMIT, value, first, last, List.of(), value.length(), value.length()));
        }
        if (next != null && !next.isEmpty()) {
            if (!composing) signal(ImeEventKind.START_COMPOSITION);
            composing = true;
            sink.accept(new ImeEvent(ImeEventKind.UPDATE_PREEDIT, next, -1, -1,
                    a == b ? List.of() : List.of(new ImeCompositionClause(a, b, true)), a, b));
        } else if (composing) {
            cancelComposition();
        }
    }

    /// Sends a textless lifecycle event.
    private void signal(ImeEventKind kind) { sink.accept(new ImeEvent(kind, "", -1, -1, List.of(), 0, 0)); }

    /// Discards buffered edits and retires a visible composition once.
    public void cancelComposition() {
        clear();
        boolean active = composing;
        composing = false;
        if (active) signal(ImeEventKind.CANCEL);
    }

    /// Forgets all editor data on focus loss.
    public void leave() {
        context = new Context("", 0, 0, 0);
        cancelComposition();
    }

    /// HIDDEN_TEXT and SENSITIVE_DATA forbid displaying or learning secret text.
    public static int hints(ImeInputMode mode) { return mode == ImeInputMode.PASSWORD ? 0xc0 : 0; }
    /// Wayland content purpose.
    public static int purpose(ImeInputMode mode) {
        return switch (mode) {
            case NUMERIC -> 3;
            case URL -> 5;
            case EMAIL -> 6;
            case PASSWORD -> 8;
            default -> 0;
        };
    }

    /// Wire content hints. Secure input suppresses all learning and layout hints.
    public static int hints(ImeInputOptions options) {
        if (options.mode() == ImeInputMode.PASSWORD) return 0xc0;
        return (options.autocorrect() ? 2 : 0) | (options.autocapitalize() ? 4 : 0)
                | (options.multiline() ? 0x200 : 0)
                | (options.mode() == ImeInputMode.URL || options.mode() == ImeInputMode.EMAIL ? 0x100 : 0);
    }
}
