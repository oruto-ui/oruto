package org.glavo.oruto.platform.win32.internal;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import org.glavo.oruto.spi.ime.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// IMM32 composition bridge. A context is borrowed only while accessing the input method.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Win32Ime implements ImeInputCapability {
    /// Client window receiving composition messages.
    private final Win32Surface window;
    /// UI-thread consumer.
    private @Nullable Consumer<ImeEvent> listener;
    /// Whether the client currently accepts composition.
    private boolean enabled;
    /// Suppresses translated characters until WM_IME_ENDCOMPOSITION.
    private boolean composing;
    /// Tracks an outstanding preedit independently of the native message sequence.
    private boolean pending;

    /// Binds the client without changing its default input context.
    Win32Ime(Win32Surface window) {
        this.window = window;
    }

    /// Password and inactive sessions have no associated input method.
    @Override
    public void setActive(boolean active, ImeInputMode mode) {
        window.requireLive();
        boolean enable = active && mode != ImeInputMode.PASSWORD;
        if (!enable) cancelComposition();
        enabled = enable;
        ImmAssociateContextEx.number(window.hwnd, NULL, enable ? 0x10 : 0);
    }

    /// Positions both native windows using physical client coordinates.
    @Override
    public void updateAnchor(ImeAnchor anchor) {
        window.requireLive();
        if (!enabled) return;
        var context = ImmGetContext.pointer(window.hwnd);
        if (context.address() == 0) return;
        try (var arena = Arena.ofConfined()) {
            float scale = window.metrics().scaleFactor();
            var caret = anchor.caretLogical();
            var clause = anchor.targetClauseLogical();
            var form = arena.allocate(32, 4);
            form.set(JAVA_INT, 4, 0x80); // CFS_EXCLUDE
            form.set(JAVA_INT, 8, Math.round(scale * switch (anchor.orientation()) {
                case HORIZONTAL -> caret.x();
                case VERTICAL_LR -> clause.maxX();
                case VERTICAL_RL -> clause.x();
            }));
            form.set(JAVA_INT, 12, Math.round(scale * (anchor.orientation() == ImeTextOrientation.HORIZONTAL
                    ? clause.maxY() : caret.y())));
            form.set(JAVA_INT, 16, (int) Math.floor(scale * clause.x()));
            form.set(JAVA_INT, 20, (int) Math.floor(scale * clause.y()));
            form.set(JAVA_INT, 24, (int) Math.ceil(scale * clause.maxX()));
            form.set(JAVA_INT, 28, (int) Math.ceil(scale * clause.maxY()));
            ImmSetCandidateWindow.number(context, form);
            form.set(JAVA_INT, 4, 2); // CFS_POINT
            form.set(JAVA_INT, 8, Math.round(scale * caret.x()));
            form.set(JAVA_INT, 12, Math.round(scale * caret.y()));
            ImmSetCompositionWindow.number(context, form.asSlice(4));
        } finally {
            ImmReleaseContext.number(window.hwnd, context);
        }
    }

    /// Clears the native and local sessions even when no IME is installed.
    @Override
    public void cancelComposition() {
        window.requireLive();
        if (!composing && !pending) return;
        var context = ImmGetContext.pointer(window.hwnd);
        if (context.address() != 0) {
            try {
                ImmNotifyIME.number(context, 0x15, 4, 0);
            } finally {
                ImmReleaseContext.number(window.hwnd, context);
            }
        }
        end();
    }

    /// Changes the recipient of subsequent edits.
    @Override
    public void setListener(@Nullable Consumer<ImeEvent> listener) {
        window.requireLive();
        this.listener = listener;
    }

    /// Consumes IME-owned messages only for a registered client.
    boolean dispatch(int message, long flags) {
        if (listener == null) return false;
        switch (message) {
            case 0x10D -> {
                if (enabled) {
                    composing = true;
                    pending = true;
                    send(ImeEventKind.START_COMPOSITION, "", List.of(), 0);
                }
            }
            case 0x10F -> {
                if (enabled) read((int) flags);
            }
            case 0x10E -> end();
            case 0x102 -> { return composing; }
            case 0x286 -> { return true; } // WM_IME_CHAR would duplicate the result string.
            default -> { return false; }
        }
        return true;
    }

    /// Ends composition without cancelling a result that was already committed.
    private void end() {
        composing = false;
        if (pending) {
            pending = false;
            send(ImeEventKind.CANCEL, "", List.of(), 0);
        }
    }

    /// Reads the complete new state before invoking any potentially reentrant listeners.
    private void read(int flags) {
        // Standalone GCS_RESULTSTR commits (e.g. emoji picker) must not lock WM_CHAR delivery.
        boolean hasComposition = (flags & 0xB8) != 0 || flags == 0;
        var context = ImmGetContext.pointer(window.hwnd);
        if (context.address() == 0) return;
        if (hasComposition) composing = true;
        @Nullable String result = null;
        @Nullable String text = null;
        byte[] attributes = new byte[0];
        int cursor = 0;
        try (var arena = Arena.ofConfined()) {
            if ((flags & 0x800) != 0) result = new String(bytes(arena, context, 0x800), StandardCharsets.UTF_16LE);
            if (hasComposition) {
                text = new String(bytes(arena, context, 8), StandardCharsets.UTF_16LE);
                attributes = bytes(arena, context, 16);
                cursor = ImmGetCompositionStringW.number(context, 128, NULL, 0);
            }
        } finally {
            ImmReleaseContext.number(window.hwnd, context);
        }
        if (result != null) {
            pending = false;
            send(ImeEventKind.COMMIT, result, List.of(), result.length());
        }
        if (text != null && enabled && composing) updatePreedit(text, attributes, cursor);
    }

    /// Returns the exact bytes reported by IMM32, including non-terminated UTF-16 strings.
    private static byte[] bytes(Arena arena, MemorySegment context, int kind) {
        int count = ImmGetCompositionStringW.number(context, kind, NULL, 0);
        if (count <= 0) return new byte[0];
        var buffer = arena.allocate(count, 2);
        int length = ImmGetCompositionStringW.number(context, kind, buffer, count);
        return buffer.asSlice(0, Math.clamp(length, 0, count)).toArray(JAVA_BYTE);
    }

    /// Converts contiguous attribute runs to UTF-16 clauses, including both target attributes.
    public void updatePreedit(String text, byte[] attributes, int cursor) {
        window.requireLive();
        if (!enabled || !composing) return;
        var clauses = new ArrayList<ImeCompositionClause>();
        for (int start = 0; start < text.length();) {
            int attr = start < attributes.length ? attributes[start] : 0;
            int end = start + 1;
            while (end < text.length() && (end < attributes.length ? attributes[end] : 0) == attr) end++;
            clauses.add(new ImeCompositionClause(start, end, attr == 1 || attr == 3));
            start = end;
        }
        pending = !text.isEmpty();
        send(pending ? ImeEventKind.UPDATE_PREEDIT : ImeEventKind.CANCEL, text, clauses,
                Math.clamp(cursor, 0, text.length()));
    }

    /// Targets the selection captured by the receiving text session.
    private void send(ImeEventKind kind, String text, List<ImeCompositionClause> clauses, int cursor) {
        if (listener != null) listener.accept(new ImeEvent(kind, text, -1, -1, clauses, cursor, cursor));
    }

    /// Preserve sentence flags while requesting alphanumeric entry.
    @Override public void setActive(boolean active, ImeInputOptions options) {
        var mode = options.mode();
        setActive(active, mode);
        if (!active || (mode != ImeInputMode.EMAIL && mode != ImeInputMode.URL && mode != ImeInputMode.NUMERIC)) return;
        var context = ImmGetContext.pointer(window.hwnd);
        if (context.address() == 0) return;
        try (var arena = Arena.ofConfined()) {
            var conversion = arena.allocate(JAVA_INT);
            var sentence = arena.allocate(JAVA_INT);
            if (ImmGetConversionStatus.number(context, conversion, sentence) != 0)
                ImmSetConversionStatus.number(context, conversion.get(JAVA_INT, 0) & ~1, sentence.get(JAVA_INT, 0));
        } finally {
            ImmReleaseContext.number(window.hwnd, context);
        }
    }
}
