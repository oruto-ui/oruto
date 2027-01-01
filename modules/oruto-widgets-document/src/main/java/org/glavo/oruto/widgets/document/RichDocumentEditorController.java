package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.undo.UndoStack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Imperative controller coordinating a {@link DocumentSession} with one mounted {@link RichDocumentEditorWidget}.
///
/// Exposes reactive formatting, statistics, and find/replace state for composable toolbars,
/// and supports transactional handoff during {@code WidgetHost.replace()}.
@NotNullByDefault
public final class RichDocumentEditorController {
    /// Backing document editing session.
    private final DocumentSession session;
    /// Transactional widget attachment guard.
    private final ControllerAttachment<RichDocumentEditorWidget> attachment =
            new ControllerAttachment<>("RichDocumentEditorController");
    /// Live search query text.
    private final Signal<String> searchQuery = Signal.of("");
    /// Live search flags.
    private final Signal<DocumentSearch.SearchOptions> searchOptions = Signal.of(DocumentSearch.SearchOptions.DEFAULT);
    /// Active match list synchronized against document and query.
    private final ReadableSignal<List<DocumentSelection>> searchMatches;
    /// Zero-based index of the active search match (`-1` when none).
    private final IntSignal activeSearchMatchIndex = Signal.ofInt(-1);
    /// Total word count computed reactively from the document.
    private final ReadableIntSignal wordCount;
    /// Total character count computed reactively from the document.
    private final ReadableIntSignal characterCount;
    /// Whether the inline find bar is currently visible.
    private final org.glavo.oruto.base.reactive.BooleanSignal findOpen = Signal.ofBoolean(false);
    /// Active view mode (pageless stream vs print-layout paginated sheets).
    private final Signal<RichDocumentViewMode> viewMode = Signal.of(RichDocumentViewMode.PAGELESS);
    /// Physical page setup shared with pagination, ruler, and vector PDF export.
    private final Signal<PageSetup> pageSetup = Signal.of(PageSetup.DEFAULT);
    /// Zoom scale factor applied in paginated view mode (`0.25f..4.0f`).
    private final FloatSignal zoom = Signal.ofFloat(1.0f);
    /// Zero-based page index currently centered near the viewport top.
    private final IntSignal currentPageIndex = Signal.ofInt(0);
    /// Total number of paginated sheets in the latest layout pass.
    private final IntSignal totalPageCount = Signal.ofInt(1);

    /// Creates a controller wrapping a new session initialized from {@code initialDocument}.
    public RichDocumentEditorController(RichDocument initialDocument) {
        this(new DocumentSession(initialDocument));
    }

    /// Creates a controller wrapping caller-owned {@code session}.
    public RichDocumentEditorController(DocumentSession session) {
        this.session = Objects.requireNonNull(session, "session");
        this.searchMatches = Signal.computed(() ->
                DocumentSearch.findAll(session.document().get(), searchQuery.get(), searchOptions.get()));
        this.wordCount = Signal.computedInt(() -> countWords(session.document().get().toPlainText()));
        this.characterCount = Signal.computedInt(() -> session.document().get().toPlainText().length());
    }

    /// Counts whitespace-separated words in {@code text}.
    private static int countWords(String text) {
        int count = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            boolean ws = Character.isWhitespace(cp);
            if (!ws && !inWord) {
                count++;
                inWord = true;
            } else if (ws) {
                inWord = false;
            }
            i += Character.charCount(cp);
        }
        return count;
    }

    /// Returns the package-private widget attachment guard.
    ControllerAttachment<RichDocumentEditorWidget> attachment() {
        return attachment;
    }

    /// Underlying document editing session.
    public DocumentSession session() { return session; }

    /// Reactive immutable document snapshot.
    public ReadableSignal<RichDocument> document() { return session.document(); }

    /// Reactive selection snapshot.
    public ReadableSignal<DocumentSelection> selection() { return session.selection(); }

    /// Reactive active inline marks at caret.
    public ReadableSignal<TextMarkStyle> activeMarks() { return session.activeMarks(); }

    /// Reactive paragraph style of the active block.
    public ReadableSignal<ParagraphStyle> activeParagraphStyle() { return session.activeParagraphStyle(); }

    /// Reactive active leaf block containing the caret.
    public ReadableSignal<DocumentBlock> activeBlock() { return session.activeBlock(); }

    /// Returns the session's undo stack.
    public UndoStack undoStack() { return session.undoStack(); }

    /// Reactive word count.
    public ReadableIntSignal wordCount() { return wordCount; }

    /// Reactive plain-text character count.
    public ReadableIntSignal characterCount() { return characterCount; }

    /// Reactive search query signal.
    public Signal<String> searchQuery() { return searchQuery; }

    /// Reactive search options signal.
    public Signal<DocumentSearch.SearchOptions> searchOptions() { return searchOptions; }

    /// Reactive search match list.
    public ReadableSignal<List<DocumentSelection>> searchMatches() { return searchMatches; }

    /// Reactive active match index (`-1` when no matches).
    public ReadableIntSignal activeSearchMatchIndex() { return activeSearchMatchIndex; }

    /// Reactive find-bar visibility signal.
    public org.glavo.oruto.base.reactive.BooleanSignal findOpen() { return findOpen; }

    /// Reactive editor view mode (`PAGELESS` or `PAGINATED`).
    public Signal<RichDocumentViewMode> viewMode() { return viewMode; }

    /// Reactive physical page setup.
    public Signal<PageSetup> pageSetup() { return pageSetup; }

    /// Reactive zoom scale factor (`0.25f..4.0f`).
    public FloatSignal zoom() { return zoom; }

    /// Sets zoom clamped safely to `[0.25f, 4.0f]`.
    public void setZoom(float factor) {
        zoom.set(Math.clamp(factor, 0.25f, 4.0f));
    }

    /// Zero-based page index currently visible at the viewport top.
    public ReadableIntSignal currentPageIndex() { return currentPageIndex; }

    /// Total number of paginated sheets computed for the current document and setup.
    public ReadableIntSignal totalPageCount() { return totalPageCount; }

    /// Scrolls the mounted editor to zero-based {@code pageIndex} in paginated mode.
    public void scrollToPage(int pageIndex) {
        @Nullable var widget = attachment.target();
        if (widget != null) widget.scrollToPage(pageIndex);
    }

    /// Updates pagination telemetry published by {@link RichDocumentEditorWidget}.
    void setPaginationStats(int current, int total) {
        currentPageIndex.set(Math.max(0, current));
        totalPageCount.set(Math.max(1, total));
    }

    /// Opens the inline find bar.
    public void openFind() { findOpen.set(true); }

    /// Closes the inline find bar and returns keyboard focus to the editor.
    public void closeFind() {
        findOpen.set(false);
        focus();
    }

    /// Advances selection to the next search match.
    public void nextMatch() {
        var matches = searchMatches.peek();
        if (matches.isEmpty()) {
            activeSearchMatchIndex.set(-1);
            return;
        }
        int next = (activeSearchMatchIndex.peek() + 1) % matches.size();
        activeSearchMatchIndex.set(next);
        session.setSelection(matches.get(next));
        scrollToSelection();
    }

    /// Moves selection to the previous search match.
    public void previousMatch() {
        var matches = searchMatches.peek();
        if (matches.isEmpty()) {
            activeSearchMatchIndex.set(-1);
            return;
        }
        int prev = activeSearchMatchIndex.peek() <= 0 ? matches.size() - 1 : activeSearchMatchIndex.peek() - 1;
        activeSearchMatchIndex.set(prev);
        session.setSelection(matches.get(prev));
        scrollToSelection();
    }

    /// Replaces the currently highlighted search match and advances to the next.
    public boolean replaceCurrent(String replacement) {
        var matches = searchMatches.peek();
        int idx = activeSearchMatchIndex.peek();
        if (matches.isEmpty() || idx < 0 || idx >= matches.size()) return false;
        var match = matches.get(idx);
        session.apply(tx -> tx.setSelection(match).deleteSelection().insertText(replacement).label("Replace"));
        nextMatch();
        return true;
    }

    /// Replaces every match across the document inside a single atomic undo macro.
    public int replaceAll(String replacement) {
        int count = DocumentSearch.replaceAll(session, searchQuery.peek(), replacement, searchOptions.peek());
        activeSearchMatchIndex.set(count > 0 ? 0 : -1);
        return count;
    }

    /// Requests keyboard focus on the mounted editor widget.
    public void focus() {
        requestFocus();
    }

    /// Requests keyboard focus on the mounted editor widget (aligned with {@code TextInputController#requestFocus()}).
    public void requestFocus() {
        @Nullable var widget = attachment.target();
        if (widget != null) widget.requestFocus();
    }

    /// Scrolls the mounted editor so the active caret is visible.
    public void scrollToSelection() {
        @Nullable var widget = attachment.target();
        if (widget != null) widget.scrollToSelection();
    }

    /// Copies the active selection to the host clipboard as lazy HTML and plain text.
    public boolean copy() {
        @Nullable var widget = attachment.target();
        return widget != null && widget.copyToClipboard();
    }

    /// Cuts the active selection to the host clipboard.
    public boolean cut() {
        @Nullable var widget = attachment.target();
        return widget != null && widget.cutToClipboard();
    }

    /// Pastes from the host clipboard (rich HTML or optional PNG image when {@code plainTextOnly == false}).
    public boolean paste(boolean plainTextOnly) {
        @Nullable var widget = attachment.target();
        return widget != null && widget.pasteFromClipboard(plainTextOnly);
    }

    /// Selects the entire document.
    public void selectAll() {
        session.selectAll();
    }

    /// Clears inline formatting marks on the active selection or pending typing marks.
    public void clearFormatting() {
        session.apply(DocumentTransaction::clearMarks);
    }

    /// Inserts a uniform table at the cursor.
    public void insertTable(int rows, int cols) {
        session.insertTable(rows, cols);
    }

    /// Returns the attached editor widget when mounted, or {@code null}.
    @Nullable RichDocumentEditorWidget mountedWidget() {
        return attachment.target();
    }
}
