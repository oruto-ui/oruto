package org.glavo.oruto.widgets.document;

import java.util.Arrays;
import java.util.List;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.text.CaretAffinity;
import org.glavo.oruto.text.TextPosition;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Moves and extends selections across graphemes, blocks, pages, and table cells.
@NotNullByDefault
final class DocumentEditorNavigator {
    /// Scroll step used by PageUp/PageDown fallback.
    private static final float DEFAULT_PAGE_STEP = 420f;
    /// Editor whose viewport follows the active selection.
    private final RichDocumentEditorWidget editor;
    /// Document and directional selection being navigated.
    private final RichDocumentEditorController controller;
    /// Continuous layout used to locate neighboring lines.
    private final DocumentLayoutCache layoutCache;
    /// Shared pointer and caret geometry.
    private final DocumentHitTester hits;
    /// Scroll position adjusted before page navigation resolves the target.
    private final AxisScrollPosition verticalScroll;
    /// Preserved horizontal X coordinate across consecutive Up/Down navigation steps.
    private float preferredInlineX = Float.NaN;

    /// Shares the live geometry and selection of a retained editor.
    DocumentEditorNavigator(RichDocumentEditorWidget editor, DocumentLayoutCache layoutCache,
                            DocumentHitTester hits, AxisScrollPosition verticalScroll) {
        this.editor = editor;
        this.controller = editor.controller();
        this.layoutCache = layoutCache;
        this.hits = hits;
        this.verticalScroll = verticalScroll;
    }

    /// Starts a new run of vertical movements at the current caret.
    void resetPreferredInline() {
        preferredInlineX = Float.NaN;
    }

    /// Selects the word surrounding {@code pos}.
    void selectWordAt(DocumentPosition pos) {
        var doc = controller.document().peek();
        String text = RichDocument.blockPlainText(doc.blockAt(pos.blockPath()));
        int start = DocumentTransaction.previousWordBoundary(text, pos.inlineOffset());
        int end = DocumentTransaction.nextWordBoundary(text, pos.inlineOffset());
        controller.session().setSelection(DocumentSelection.range(
                new DocumentPosition(pos.blockPath(), start),
                new DocumentPosition(pos.blockPath(), end)));
    }

    /// Selects the entire leaf block addressed by {@code path}.
    void selectBlockAt(int[] path) {
        int len = controller.document().peek().blockInlineLength(path);
        controller.session().setSelection(DocumentSelection.range(
                new DocumentPosition(path, 0),
                new DocumentPosition(path, len)));
    }

    /// Moves caret horizontally by grapheme or word, crossing block boundaries naturally.
    void moveHorizontal(boolean forward, boolean word, boolean extend) {
        preferredInlineX = Float.NaN;
        var session = controller.session();
        var doc = session.document().peek();
        var sel = session.selection().peek().clampTo(doc);
        var focus = sel.focus();
        int[] path = focus.blockPath();
        String text = RichDocument.blockPlainText(doc.blockAt(path));
        int nextOffset;
        if (forward) {
            if (focus.inlineOffset() < text.length()) {
                nextOffset = word ? DocumentTransaction.nextWordBoundary(text, focus.inlineOffset())
                        : GraphemeBreaker.nextBoundary(text, focus.inlineOffset());
                setCaret(new DocumentPosition(path, nextOffset), extend);
            } else {
                var paths = doc.linearEditablePaths();
                int idx = doc.editablePathIndex(path);
                if (idx >= 0 && idx + 1 < paths.size()) {
                    setCaret(new DocumentPosition(paths.get(idx + 1), 0), extend);
                }
            }
        } else {
            if (focus.inlineOffset() > 0) {
                nextOffset = word ? DocumentTransaction.previousWordBoundary(text, focus.inlineOffset())
                        : GraphemeBreaker.previousBoundary(text, focus.inlineOffset());
                setCaret(new DocumentPosition(path, nextOffset), extend);
            } else {
                var paths = doc.linearEditablePaths();
                int idx = doc.editablePathIndex(path);
                if (idx > 0) {
                    int[] prevPath = paths.get(idx - 1);
                    setCaret(new DocumentPosition(prevPath, doc.blockInlineLength(prevPath)), extend);
                }
            }
        }
        editor.scrollToSelection();
    }

    /// Finds the previous or next editable line/position across page fragments preserving {@code targetX}.
    private @Nullable DocumentPosition findAdjacentPaginatedPosition(
            DocumentPosition current, boolean down, float targetX, PaginatedDocument paged
    ) {
        var setup = paged.setup();
        float zoom = controller.zoom().peek();
        float gap = RichDocumentEditorWidget.PAGE_GAP * zoom;
        float pageW = setup.pageWidthPx() * zoom;
        float pageX = Math.max(gap, (editor.viewportSize().width() - pageW) * 0.5f);
        float px = (targetX - pageX) / zoom;

        var doc = controller.document().peek();
        var paths = doc.linearEditablePaths();
        int idx = doc.editablePathIndex(current.blockPath());
        int targetIdx = down ? idx + 1 : idx - 1;
        if (targetIdx < 0 || targetIdx >= paths.size()) return null;
        int[] targetPath = paths.get(targetIdx);
        for (int p = 0; p < paged.pageCount(); p++) {
            var frags = paged.pages().get(p).bodyFragments();
            int start = down ? 0 : frags.size() - 1;
            int step = down ? 1 : -1;
            for (int i = start; i >= 0 && i < frags.size(); i += step) {
                var frag = frags.get(i);
                if (frag instanceof PageFragment.TextFragment tf
                        && Arrays.equals(tf.source().blockPath(), targetPath)) {
                    var layout = tf.source().layout();
                    var line = down ? layout.lines().get(tf.firstLine()) : layout.lines().get(tf.endLine() - 1);
                    float localX = px - (frag.bounds().x() + tf.source().contentX());
                    var hit = layout.hitTest(localX, line.bounds().centerY());
                    return new DocumentPosition(targetPath, hit.utf16Offset());
                }
            }
        }
        return new DocumentPosition(targetPath, down ? 0 : doc.blockInlineLength(targetPath));
    }

    /// Moves caret vertically across lines, blocks, and page boundaries preserving {@link #preferredInlineX}.
    void moveVertical(boolean down, boolean extend) {
        var doc = controller.document().peek();
        var sel = controller.selection().peek().clampTo(doc);
        var focus = sel.focus();
        var caretLocal = editor.computeCaretLocalRect();
        float targetX = Float.isNaN(preferredInlineX) ? caretLocal.x() : preferredInlineX;
        preferredInlineX = targetX;

        @Nullable var paginatedDoc = editor.paginatedLayout();
        if (paginatedDoc != null) {
            float probeY = down ? caretLocal.maxY() + 6f : caretLocal.y() - 6f;
            @Nullable var hit = hits.hitTestPaginated(targetX, probeY, paginatedDoc);
            if (hit != null && !hit.equals(focus)) {
                setCaret(hit, extend);
                editor.scrollToSelection();
                return;
            }
            // Cross page boundaries cleanly even across large blank margins or sparse pages.
            @Nullable var adjacent = findAdjacentPaginatedPosition(focus, down, targetX, paginatedDoc);
            if (adjacent != null) {
                setCaret(adjacent, extend);
                editor.scrollToSelection();
            }
            return;
        }

        @Nullable var located = layoutCache.locate(focus.blockPath());
        if (located == null) return;

        if (located.block() instanceof LaidOutBlock.LaidOutText text) {
            var layout = text.layout();
            var lines = layout.lines();
            int curLine = layout.caretFor(new TextPosition(Math.clamp(focus.inlineOffset(), 0,
                    lines.getLast().endUTF16()), CaretAffinity.DOWNSTREAM)).lineIndex();
            int nextLine = down ? curLine + 1 : curLine - 1;
            if (nextLine >= 0 && nextLine < lines.size()) {
                float localX = targetX - editor.columnOriginX() - located.originX() - text.contentX();
                var hit = layout.hitTest(localX, lines.get(nextLine).bounds().centerY());
                setCaret(new DocumentPosition(focus.blockPath(), hit.utf16Offset()), extend);
                editor.scrollToSelection();
                return;
            }
        }
        // Step across block boundary preserving preferredInlineX.
        var paths = doc.linearEditablePaths();
        int idx = doc.editablePathIndex(focus.blockPath());
        int targetIdx = down ? idx + 1 : idx - 1;
        if (targetIdx >= 0 && targetIdx < paths.size()) {
            int[] nextPath = paths.get(targetIdx);
            @Nullable var nextLoc = layoutCache.locate(nextPath);
            if (nextLoc != null && nextLoc.block() instanceof LaidOutBlock.LaidOutText nt) {
                var line = down ? nt.layout().lines().getFirst() : nt.layout().lines().getLast();
                float localX = targetX - editor.columnOriginX() - nextLoc.originX() - nt.contentX();
                var hit = nt.layout().hitTest(localX, line.bounds().centerY());
                setCaret(new DocumentPosition(nextPath, hit.utf16Offset()), extend);
            } else {
                setCaret(new DocumentPosition(nextPath, down ? 0 : doc.blockInlineLength(nextPath)), extend);
            }
        }
        editor.scrollToSelection();
    }

    /// Moves caret to start or end of the owning block.
    void moveBlockEdge(boolean end, boolean extend) {
        preferredInlineX = Float.NaN;
        var doc = controller.document().peek();
        var path = controller.selection().peek().focus().blockPath();
        setCaret(new DocumentPosition(path, end ? doc.blockInlineLength(path) : 0), extend);
        editor.scrollToSelection();
    }

    /// Moves caret to document start or end.
    void moveDocumentEdge(boolean end, boolean extend) {
        preferredInlineX = Float.NaN;
        var doc = controller.document().peek();
        var paths = doc.linearEditablePaths();
        if (paths.isEmpty()) return;
        int[] target = end ? paths.getLast() : paths.getFirst();
        setCaret(new DocumentPosition(target, end ? doc.blockInlineLength(target) : 0), extend);
        editor.scrollToSelection();
    }

    /// Moves caret by one approximate viewport height.
    void movePage(boolean down, boolean extend) {
        float step = Math.max(120f, editor.viewportSize().height() > 0f ? editor.viewportSize().height() - 48f : DEFAULT_PAGE_STEP);
        var caret = editor.computeCaretLocalRect();
        float x = Float.isNaN(preferredInlineX) ? caret.x() : preferredInlineX;
        float targetY = caret.centerY() + (down ? step : -step);
        verticalScroll.scrollBy(down ? step : -step);
        @Nullable var hit = hits.hitTestDocument(x, targetY);
        if (hit != null) setCaret(hit, extend);
    }

    /// Updates caret or selection range cleanly.
    private void setCaret(DocumentPosition next, boolean extend) {
        var session = controller.session();
        if (extend) {
            var anchor = session.selection().peek().anchor();
            session.setSelection(DocumentSelection.range(anchor, next));
        } else {
            session.setSelection(DocumentSelection.collapsed(next));
        }
    }

    /// Handles Tab / Shift+Tab for table cell stepping (auto-appending row at table end), list indentation, or literal tab.
    void handleTab(boolean shift) {
        if (editor.isReadOnly()) return;
        var session = controller.session();
        var doc = session.document().peek();
        var path = session.selection().peek().focus().blockPath();
        // Table cell navigation.
        if (path.length >= 4) {
            int[] tablePath = Arrays.copyOf(path, path.length - 3);
            if (DocumentTableOps.isTablePath(doc, tablePath)) {
                var table = (DocumentBlock.TableBlock) doc.blockAt(tablePath);
                int r = path[tablePath.length];
                int c = path[tablePath.length + 1];
                if (!shift) {
                    if (c + 1 < table.rows().get(r).cells().size()) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r, c + 1, 0), 0)));
                    } else if (r + 1 < table.rows().size()) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r + 1, 0, 0), 0)));
                    } else {
                        // Append a new row when tabbing past the final table cell.
                        session.apply(tx -> tx.insertRow(false));
                    }
                } else {
                    if (c > 0) {
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r, c - 1, 0), 0)));
                    } else if (r > 0) {
                        int prevCols = table.rows().get(r - 1).cells().size();
                        session.setSelection(DocumentSelection.collapsed(
                                new DocumentPosition(RichDocument.append(tablePath, r - 1, prevCols - 1, 0), 0)));
                    }
                }
                editor.scrollToSelection();
                return;
            }
        }
        // List indentation.
        if (doc.blockAt(path) instanceof DocumentBlock.ListItemBlock) {
            session.apply(shift ? DocumentTransaction::outdentList : DocumentTransaction::indentList);
            return;
        }
        if (!shift) {
            session.insertText("\t");
        }
    }
}
