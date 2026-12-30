package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.base.geometry.Rect;
import java.util.List;
import java.util.function.Consumer;

/// NSTextInputClient ranges are document-relative UTF-16 indices.
@NotNullByDefault
public final class MacOSIMEState implements IMEInputCapability {
    /// Callback clearing native marked text on cancellation or deactivation.
    private final Runnable discard;
    /// Guards against reentrant unmarkText callbacks while discarding marked text.
    private boolean cancelling;
    /// Composition event sink.
    private @Nullable Consumer<IMEEvent> listener;
    /// Composition allowed for this editor.
    public boolean enabled;
    /// Candidate placement in flipped view coordinates.
    public Rect caret = Rect.EMPTY;
    /// Marked text and its document origin.
    public String marked = "";
    /// Start of the currently marked range.
    public int origin;
    /// Document-relative selection.
    public int start, end;
    /// True if AppKit handled the current keystroke.
    public boolean consumed;

    /// Creates a detached state without a native discard hook.
    public MacOSIMEState() { this(() -> {}); }

    /// Creates state wired to a native discardMarkedText callback.
    public MacOSIMEState(Runnable discard) { this.discard = discard; }

    /// Configures the focused editor.
    @Override public void setActive(boolean active, IMEInputMode mode) {
        setActive(active, IMEInputOptions.of(mode));
    }

    /// Current platform editing hints.
    private IMEInputOptions options = IMEInputOptions.of(IMEInputMode.TEXT);

    /// Password input bypasses marked text.
    @Override public void setActive(boolean active, IMEInputOptions options) {
        this.options = options;
        var mode = options.mode();
        enabled = active && mode != IMEInputMode.PASSWORD;
        if (!enabled) { cancel(true); start = end = 0; }
    }
    /// Requires document selection for the marked range.
    @Override public boolean needsSurroundingText() { return enabled; }
    /// Updates committed selection outside preedit.
    @Override public void updateSurroundingText(String text, int offset, int left, int right) {
        if (enabled && marked.isEmpty()) { start = offset+left; end = offset+right; }
    }
    /// Tracks the editor insertion point.
    @Override public void updateAnchor(IMEAnchor anchor) { caret = anchor.caretLogical(); }
    /// Selects the event destination.
    @Override public void setListener(@Nullable Consumer<IMEEvent> value) { listener = value; }
    /// Converts a replacement span to half-open indices.
    private void emit(IMEEventKind kind, String text, int from, int length, int left, int right) {
        consumed = true;
        if (listener != null) listener.accept(new IMEEvent(kind,text,from,from<0 ? -1 : from+length,List.of(),left,right));
    }
    /// Applies a marked string with a relative selection.
    public void setMarkedText(String text, int selected, int count, int from, int length) {
        if (!enabled) return;
        if (text.isEmpty()) { cancelComposition(); return; }
        boolean first = marked.isEmpty();
        if (from >= 0 || first) origin = from >= 0 ? from : start;
        marked = text;
        int left = Math.clamp(selected,0,text.length());
        int right = Math.clamp((long)left+count,left,text.length());
        start = origin+left;
        end = origin+right;
        if (first) emit(IMEEventKind.START_COMPOSITION,"",-1,0,0,0);
        emit(IMEEventKind.UPDATE_PREEDIT,text,from,length,left,right);
    }
    /// Commits a replacement or the active composition.
    public void insertText(String text, int from, int length) {
        if (!enabled) return;
        marked = "";
        emit(IMEEventKind.COMMIT,text,from,length,text.length(),text.length());
    }
    /// Cancels an existing composition and asks AppKit to discard marked text.
    @Override public void cancelComposition() {
        cancel(true);
    }

    /// Cancels composition initiated by AppKit unmarkText without calling discardMarkedText again.
    public void unmarkFromNative() {
        cancel(false);
    }

    /// Retires active marked text once, optionally notifying the native input context.
    private void cancel(boolean notifyNative) {
        if (cancelling) return;
        cancelling = true;
        try {
            boolean hadMarked = !marked.isEmpty();
            marked = "";
            if (notifyNative) discard.run();
            if (hadMarked) emit(IMEEventKind.CANCEL,"",-1,0,0,0);
        } finally {
            cancelling = false;
        }
    }

    /// Hints associated with the current editor.
    public IMEInputOptions options() { return options; }
}
