package cloud.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.ime.*;
import cloud.oruto.base.geometry.Rect;
import java.util.List;
import java.util.function.Consumer;

/// NSTextInputClient ranges are document-relative UTF-16 indices.
@NotNullByDefault
public final class MacosImeState implements ImeInputCapability {
    /// Composition event sink.
    private @Nullable Consumer<ImeEvent> listener;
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

    /// Configures the focused editor.
    @Override public void setActive(boolean active, ImeInputMode mode) {
        setActive(active, ImeInputOptions.of(mode));
    }

    /// Current platform editing hints.
    private ImeInputOptions options = ImeInputOptions.of(ImeInputMode.TEXT);

    /// Password input bypasses marked text.
    @Override public void setActive(boolean active, ImeInputOptions options) {
        this.options = options;
        var mode = options.mode();
        enabled = active && mode != ImeInputMode.PASSWORD;
        if (!enabled) { cancelComposition(); start = end = 0; }
    }
    /// Requires document selection for the marked range.
    @Override public boolean needsSurroundingText() { return enabled; }
    /// Updates committed selection outside preedit.
    @Override public void updateSurroundingText(String text, int offset, int left, int right) {
        if (enabled && marked.isEmpty()) { start = offset+left; end = offset+right; }
    }
    /// Tracks the editor insertion point.
    @Override public void updateAnchor(ImeAnchor anchor) { caret = anchor.caretLogical(); }
    /// Selects the event destination.
    @Override public void setListener(@Nullable Consumer<ImeEvent> value) { listener = value; }
    /// Converts a replacement span to half-open indices.
    private void emit(ImeEventKind kind, String text, int from, int length, int left, int right) {
        consumed = true;
        if (listener != null) listener.accept(new ImeEvent(kind,text,from,from<0 ? -1 : from+length,List.of(),left,right));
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
        if (first) emit(ImeEventKind.START_COMPOSITION,"",-1,0,0,0);
        emit(ImeEventKind.UPDATE_PREEDIT,text,from,length,left,right);
    }
    /// Commits a replacement or the active composition.
    public void insertText(String text, int from, int length) {
        if (!enabled) return;
        marked = "";
        emit(ImeEventKind.COMMIT,text,from,length,text.length(),text.length());
    }
    /// Cancels an existing composition exactly once.
    @Override public void cancelComposition() {
        if (marked.isEmpty()) return;
        marked = "";
        emit(ImeEventKind.CANCEL,"",-1,0,0,0);
    }

    /// Hints associated with the current editor.
    public ImeInputOptions options() { return options; }
}
