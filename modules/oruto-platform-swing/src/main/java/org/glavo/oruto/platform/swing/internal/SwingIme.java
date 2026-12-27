package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.ime.*;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.font.TextHitInfo;
import java.awt.im.InputMethodRequests;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JComponent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Translates Swing composition events and exposes a bounded, non-password editor snapshot.
@NotNullByDefault
public final class SwingIme implements ImeInputCapability, InputMethodRequests, InputMethodListener {
    /// Component supplying the logical screen origin.
    private final JComponent panel;
    /// Current insertion bounds in panel coordinates.
    private Rect caret = Rect.EMPTY;
    /// Active editor's notification sink.
    private @Nullable Consumer<ImeEvent> listener;
    /// Whether provisional edits are enabled.
    private boolean active;
    /// Current provisional text.
    private String preedit = "";
    /// Last surrounding text supplied by the editor.
    private String surrounding = "";
    /// Document offset of the surrounding text.
    private int offset;
    /// Slice-relative selection start.
    private int start;
    /// Slice-relative selection end.
    private int end;

    /// Binds candidate positioning to one component.
    SwingIme(JComponent panel) { this.panel = panel; }

    /// Excludes passwords from OS composition and context requests.
    @Override public void setActive(boolean enabled, ImeInputMode mode) {
        active = enabled && mode != ImeInputMode.PASSWORD;
        panel.enableInputMethods(!enabled || mode != ImeInputMode.PASSWORD);
        if (!active) {
            cancelComposition();
            surrounding = "";
            offset = start = end = 0;
        }
    }

    /// Only active editors need a context snapshot.
    @Override public boolean needsSurroundingText() { return active; }

    /// Remembers the selection without requesting more document data.
    @Override public void updateSurroundingText(String text, int documentOffset, int start, int end) {
        if (!active) return;
        surrounding = text;
        offset = documentOffset;
        this.start = start;
        this.end = end;
    }

    /// Updates the OS insertion location.
    @Override public void updateAnchor(ImeAnchor anchor) { caret = anchor.caretLogical(); }

    /// Replaces the editor session.
    @Override public void setListener(@Nullable Consumer<ImeEvent> sink) { listener = sink; }

    /// Dispatches an edit targeting the current selection.
    private void emit(ImeEventKind kind, String text, int cursor) {
        if (listener != null) listener.accept(new ImeEvent(kind, text, -1, -1, List.of(), cursor, cursor));
    }

    /// Abandons the provisional text exactly once.
    @Override public void cancelComposition() {
        if (!preedit.isEmpty()) {
            preedit = "";
            emit(ImeEventKind.CANCEL, "", 0);
        }
    }

    /// Swing can confirm a prefix and start another provisional edit in the same event.
    @Override public void inputMethodTextChanged(InputMethodEvent event) {
        if (!active) return;
        event.consume();
        @Nullable var iterator = event.getText();
        var text = new StringBuilder();
        if (iterator != null) {
            for (char c = iterator.first(); c != AttributedCharacterIterator.DONE; c = iterator.next()) text.append(c);
        }
        int committed = event.getCommittedCharacterCount();
        if (committed > 0) {
            preedit = "";
            emit(ImeEventKind.COMMIT, text.substring(0, committed), committed);
        }
        if (committed == text.length()) {
            cancelComposition();
        } else {
            if (preedit.isEmpty()) emit(ImeEventKind.START_COMPOSITION, "", 0);
            preedit = text.substring(committed);
            caretPositionChanged(event);
        }
    }

    /// Preserves UTF-16 insertion positions within a composition.
    @Override public void caretPositionChanged(InputMethodEvent event) {
        if (preedit.isEmpty()) return;
        event.consume();
        @Nullable var hit = event.getCaret();
        int cursor = hit == null ? preedit.length() : Math.clamp(hit.getInsertionIndex(), 0, preedit.length());
        emit(ImeEventKind.UPDATE_PREEDIT, preedit, cursor);
    }

    /// Returns logical screen coordinates even on a scaled monitor.
    @Override public Rectangle getTextLocation(@Nullable TextHitInfo hit) {
        var origin = panel.isShowing() ? panel.getLocationOnScreen() : new Point();
        return new Rectangle(origin.x + Math.round(caret.x()), origin.y + Math.round(caret.y()),
                Math.max(1, Math.round(caret.width())), Math.max(1, Math.round(caret.height())));
    }

    /// The host does not know individual preedit glyph positions.
    @Override public @Nullable TextHitInfo getLocationOffset(int x, int y) { return null; }

    /// Document-relative insertion index.
    @Override public int getInsertPositionOffset() { return offset + end; }

    /// Restricts OS queries to the supplied document slice.
    @Override public AttributedCharacterIterator getCommittedText(int begin, int limit,
            AttributedCharacterIterator.Attribute @Nullable [] attributes) {
        int from = Math.clamp(begin - offset, 0, surrounding.length());
        int to = Math.clamp(limit - offset, from, surrounding.length());
        return new AttributedString(surrounding.substring(from, to)).getIterator();
    }

    /// Document extent known to this adapter.
    @Override public int getCommittedTextLength() { return offset + surrounding.length(); }

    /// Undo is handled by the Oruto editor.
    @Override public @Nullable AttributedCharacterIterator cancelLatestCommittedText(
            AttributedCharacterIterator.Attribute @Nullable [] attributes) { return null; }

    /// Returns the current committed selection.
    @Override public AttributedCharacterIterator getSelectedText(AttributedCharacterIterator.Attribute @Nullable [] attributes) {
        return new AttributedString(surrounding.substring(Math.min(start, end), Math.max(start, end))).getIterator();
    }
}
