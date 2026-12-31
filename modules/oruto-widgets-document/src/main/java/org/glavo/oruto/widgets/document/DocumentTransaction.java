package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.text.unicode.GraphemeBreaker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure functional builder executing atomic, normalized mutations over a {@link RichDocument} and {@link DocumentSelection}.
@NotNullByDefault
public final class DocumentTransaction {
    /// Merge identifier for coalescing consecutive plain typing insertions.
    public static final int MERGE_TYPING = 1;
    /// Merge identifier for coalescing consecutive backward deletions.
    public static final int MERGE_BACKSPACE = 2;
    /// Merge identifier for coalescing consecutive forward deletions.
    public static final int MERGE_DELETE = 3;

    /// Current working document snapshot.
    private RichDocument doc;
    /// Current working selection.
    private DocumentSelection sel;
    /// Accumulated IDs of modified or newly created blocks for incremental layout invalidation.
    private final Set<DocumentNodeId> dirtyIds = new LinkedHashSet<>();
    /// Whether the document content changed (distinct from selection-only moves).
    private boolean docChanged;
    /// Human-readable command label for undo/redo history.
    private String label = "Edit";
    /// Optional undo-stack merge ID (`-1` disables coalescing).
    private int mergeId = -1;

    /// Starts a new transaction against {@code document} and {@code selection}.
    public DocumentTransaction(RichDocument document, DocumentSelection selection) {
        this.doc = Objects.requireNonNull(document, "document");
        this.sel = Objects.requireNonNull(selection, "selection").clampTo(doc);
    }

    /// Assigns an explicit undo command label.
    public DocumentTransaction label(String nextLabel) {
        this.label = Objects.requireNonNull(nextLabel, "nextLabel");
        return this;
    }

    /// Assigns an explicit undo merge identifier (`-1` disables merging).
    public DocumentTransaction mergeId(int nextMergeId) {
        this.mergeId = nextMergeId;
        return this;
    }

    /// Returns the final immutable mutation result with normalized selection and revision tracking.
    public DocumentMutationResult build() {
        var finalSel = sel.clampTo(doc);
        return new DocumentMutationResult(doc, finalSel, dirtyIds, label, mergeId);
    }

    /// Returns whether any block mutation occurred in this transaction.
    public boolean hasDocumentChanges() {
        return docChanged;
    }

    /// Moves the selection without mutating document content.
    public DocumentTransaction setSelection(DocumentSelection nextSelection) {
        this.sel = Objects.requireNonNull(nextSelection, "nextSelection").clampTo(doc);
        return this;
    }

    /// Inserts plain text at the caret (replacing any active selection) using active/stored marks.
    public DocumentTransaction insertText(String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) return this;
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
        }
        var activeBlock = doc.blockAt(sel.focus().blockPath());
        if (activeBlock instanceof DocumentBlock.CodeBlock code) {
            int offset = Math.clamp(sel.focus().inlineOffset(), 0, code.code().length());
            String nextCode = code.code().substring(0, offset) + normalized + code.code().substring(offset);
            replaceBlockAt(sel.focus().blockPath(), code.withCode(nextCode));
            sel = DocumentSelection.collapsed(new DocumentPosition(sel.focus().blockPath(), offset + normalized.length()));
            markTyping("Type", MERGE_TYPING, normalized.length() == 1 && !normalized.equals("\n"));
            return this;
        }
        String[] lines = normalized.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                splitBlockInternal();
            }
            if (!lines[i].isEmpty()) {
                var marks = activeMarks();
                insertInlineAtCaret(new InlineNode.TextRun(lines[i], marks));
            }
        }
        markTyping("Type", MERGE_TYPING, lines.length == 1 && normalized.length() <= 2);
        return this;
    }

    /// Inserts an atomic inline node at the caret (replacing any active selection).
    public DocumentTransaction insertInline(InlineNode node) {
        Objects.requireNonNull(node, "node");
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
        }
        insertInlineAtCaret(node);
        label = "Insert Inline";
        mergeId = -1;
        return this;
    }

    /// Inserts a soft line break ({@link InlineNode.InlineBreak}) inside a text block, or {@code '\n'} in code blocks.
    public DocumentTransaction insertSoftBreak() {
        if (!sel.isCollapsed()) deleteSelectionInternal();
        var block = doc.blockAt(sel.focus().blockPath());
        if (block instanceof DocumentBlock.CodeBlock) {
            return insertText("\n");
        }
        insertInlineAtCaret(InlineNode.InlineBreak.INSTANCE);
        label = "Line Break";
        mergeId = -1;
        return this;
    }

    /// Deletes the active selection if non-collapsed.
    public DocumentTransaction deleteSelection() {
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
            label = "Delete";
            mergeId = -1;
        }
        return this;
    }

    /// Deletes backward from the caret according to {@code granularity}, or deletes the active selection.
    public DocumentTransaction deleteBackward(EditGranularity granularity) {
        Objects.requireNonNull(granularity, "granularity");
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
            label = "Delete";
            mergeId = -1;
            return this;
        }
        int[] path = sel.focus().blockPath();
        int offset = sel.focus().inlineOffset();
        var block = doc.blockAt(path);
        if (offset > 0) {
            String text = RichDocument.blockPlainText(block);
            int target = switch (granularity) {
                case GRAPHEME -> GraphemeBreaker.previousBoundary(text, offset);
                case WORD -> previousWordBoundary(text, offset);
                case LINE_START -> 0;
            };
            sel = DocumentSelection.range(new DocumentPosition(path, target), new DocumentPosition(path, offset));
            deleteSelectionInternal();
            markTyping("Delete", MERGE_BACKSPACE, granularity == EditGranularity.GRAPHEME);
            return this;
        }
        // At offset 0: unwrap list items before merging blocks.
        if (block instanceof DocumentBlock.ListItemBlock item) {
            if (item.indentLevel() > 0) {
                replaceBlockAt(path, item.withIndentLevel(item.indentLevel() - 1));
            } else {
                replaceBlockAt(path, new DocumentBlock.ParagraphBlock(item.id(), item.inlines(), item.style()));
            }
            label = "Unwrap List";
            mergeId = -1;
            return this;
        }
        // Exit blockquote if deleting at offset 0 of its first empty paragraph.
        if (path.length >= 2) {
            int[] parentPath = Arrays.copyOf(path, path.length - 1);
            var parent = doc.blockAt(parentPath);
            if (parent instanceof DocumentBlock.BlockquoteBlock quote && path[path.length - 1] == 0
                    && quote.children().size() == 1
                    && block instanceof DocumentBlock.TextContainerBlock tc
                    && InlineNode.totalLength(tc.inlines()) == 0) {
                replaceBlockAt(parentPath, new DocumentBlock.ParagraphBlock(tc.id(), List.of(), tc.style()));
                sel = DocumentSelection.collapsed(new DocumentPosition(parentPath, 0));
                label = "Exit Blockquote";
                mergeId = -1;
                return this;
            }
        }
        // Merge with previous sibling block inside the same container.
        int indexInParent = path[path.length - 1];
        if (indexInParent > 0) {
            var siblings = siblingList(path);
            var prev = siblings.get(indexInParent - 1);
            int[] prevPath = Arrays.copyOf(path, path.length);
            prevPath[prevPath.length - 1] = indexInParent - 1;
            if (prev instanceof DocumentBlock.TextContainerBlock prevTc
                    && block instanceof DocumentBlock.TextContainerBlock currTc) {
                int joinOffset = InlineNode.totalLength(prevTc.inlines());
                var combined = new ArrayList<InlineNode>(prevTc.inlines().size() + currTc.inlines().size());
                combined.addAll(prevTc.inlines());
                combined.addAll(currTc.inlines());
                var nextSiblings = new ArrayList<DocumentBlock>(siblings);
                nextSiblings.set(indexInParent - 1, prevTc.withInlines(combined));
                nextSiblings.remove(indexInParent);
                dirtyIds.add(prevTc.id());
                dirtyIds.add(currTc.id());
                replaceSiblingList(path, nextSiblings);
                sel = DocumentSelection.collapsed(new DocumentPosition(prevPath, joinOffset));
                label = "Merge Block";
                mergeId = -1;
            } else if (prev instanceof DocumentBlock.HorizontalRuleBlock
                    || prev instanceof DocumentBlock.PageBreakBlock
                    || prev instanceof DocumentBlock.ImageBlock) {
                var nextSiblings = new ArrayList<DocumentBlock>(siblings);
                nextSiblings.remove(indexInParent - 1);
                dirtyIds.add(prev.id());
                replaceSiblingList(path, nextSiblings);
                sel = DocumentSelection.collapsed(new DocumentPosition(prevPath, 0));
                label = "Delete Block";
                mergeId = -1;
            }
        }
        return this;
    }

    /// Deletes forward from the caret according to {@code granularity}, or deletes the active selection.
    public DocumentTransaction deleteForward(EditGranularity granularity) {
        Objects.requireNonNull(granularity, "granularity");
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
            label = "Delete";
            mergeId = -1;
            return this;
        }
        int[] path = sel.focus().blockPath();
        int offset = sel.focus().inlineOffset();
        var block = doc.blockAt(path);
        String text = RichDocument.blockPlainText(block);
        if (offset < text.length()) {
            int target = switch (granularity) {
                case GRAPHEME -> GraphemeBreaker.nextBoundary(text, offset);
                case WORD -> nextWordBoundary(text, offset);
                case LINE_START -> text.length();
            };
            sel = DocumentSelection.range(new DocumentPosition(path, offset), new DocumentPosition(path, target));
            deleteSelectionInternal();
            markTyping("Delete", MERGE_DELETE, granularity == EditGranularity.GRAPHEME);
            return this;
        }
        int indexInParent = path[path.length - 1];
        var siblings = siblingList(path);
        if (indexInParent + 1 < siblings.size()) {
            var next = siblings.get(indexInParent + 1);
            if (block instanceof DocumentBlock.TextContainerBlock currTc
                    && next instanceof DocumentBlock.TextContainerBlock nextTc) {
                var combined = new ArrayList<InlineNode>(currTc.inlines().size() + nextTc.inlines().size());
                combined.addAll(currTc.inlines());
                combined.addAll(nextTc.inlines());
                var nextSiblings = new ArrayList<DocumentBlock>(siblings);
                nextSiblings.set(indexInParent, currTc.withInlines(combined));
                nextSiblings.remove(indexInParent + 1);
                dirtyIds.add(currTc.id());
                dirtyIds.add(nextTc.id());
                replaceSiblingList(path, nextSiblings);
                label = "Merge Block";
                mergeId = -1;
            } else if (next instanceof DocumentBlock.HorizontalRuleBlock
                    || next instanceof DocumentBlock.PageBreakBlock
                    || next instanceof DocumentBlock.ImageBlock) {
                var nextSiblings = new ArrayList<DocumentBlock>(siblings);
                nextSiblings.remove(indexInParent + 1);
                dirtyIds.add(next.id());
                replaceSiblingList(path, nextSiblings);
                label = "Delete Block";
                mergeId = -1;
            }
        }
        return this;
    }

    /// Splits the block at the caret (`Enter`), honoring heading, list, code block, and blockquote rules.
    public DocumentTransaction splitBlock() {
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
        }
        splitBlockInternal();
        label = "New Paragraph";
        mergeId = -1;
        return this;
    }

    /// Converts every top-level/nested text block touched by the selection to a paragraph.
    public DocumentTransaction setParagraph() {
        return convertSelectedTextBlocks(tc -> new DocumentBlock.ParagraphBlock(tc.id(), tc.inlines(), ParagraphStyle.DEFAULT),
                "Paragraph");
    }

    /// Converts selected text blocks to headings of {@code level} (`1..6`).
    public DocumentTransaction setHeading(int level) {
        return convertSelectedTextBlocks(tc -> new DocumentBlock.HeadingBlock(tc.id(), level, tc.inlines(),
                ParagraphStyle.HEADING_DEFAULT), "Heading " + level);
    }

    /// Converts selected text blocks to list items of {@code kind}.
    public DocumentTransaction setListKind(DocumentBlock.ListKind kind) {
        return convertSelectedTextBlocks(tc -> {
            int indent = tc instanceof DocumentBlock.ListItemBlock li ? li.indentLevel() : 0;
            boolean checked = tc instanceof DocumentBlock.ListItemBlock li && li.checked();
            return new DocumentBlock.ListItemBlock(tc.id(), kind, indent, checked, tc.inlines(), ParagraphStyle.DEFAULT);
        }, "List");
    }

    /// Wraps selected top-level blocks in a {@link DocumentBlock.BlockquoteBlock} (or unwraps if already quoted).
    public DocumentTransaction toggleBlockquote() {
        int[] path = sel.focus().blockPath();
        if (path.length >= 2) {
            int[] parentPath = Arrays.copyOf(path, path.length - 1);
            if (doc.blockAt(parentPath) instanceof DocumentBlock.BlockquoteBlock quote) {
                var siblings = siblingList(parentPath);
                var next = new ArrayList<DocumentBlock>(siblings.size() - 1 + quote.children().size());
                int idx = parentPath[parentPath.length - 1];
                next.addAll(siblings.subList(0, idx));
                next.addAll(quote.children());
                next.addAll(siblings.subList(idx + 1, siblings.size()));
                for (var child : quote.children()) dirtyIds.add(child.id());
                dirtyIds.add(quote.id());
                replaceSiblingList(parentPath, next);
                int[] newPath = Arrays.copyOf(parentPath, parentPath.length);
                newPath[newPath.length - 1] = idx + path[path.length - 1];
                sel = DocumentSelection.collapsed(new DocumentPosition(newPath, sel.focus().inlineOffset()));
                label = "Remove Blockquote";
                mergeId = -1;
                return this;
            }
        }
        var block = doc.blockAt(path);
        var quote = new DocumentBlock.BlockquoteBlock(DocumentNodeId.next(), List.of(block), ParagraphStyle.DEFAULT);
        dirtyIds.add(quote.id());
        replaceBlockAt(path, quote);
        sel = DocumentSelection.collapsed(new DocumentPosition(RichDocument.append(path, 0), sel.focus().inlineOffset()));
        label = "Blockquote";
        mergeId = -1;
        return this;
    }

    /// Converts the active text block into a {@link DocumentBlock.CodeBlock} (or back into a paragraph).
    public DocumentTransaction toggleCodeBlock(String language) {
        int[] path = sel.focus().blockPath();
        var block = doc.blockAt(path);
        if (block instanceof DocumentBlock.CodeBlock code) {
            replaceBlockAt(path, new DocumentBlock.ParagraphBlock(code.id(),
                    code.code().isEmpty() ? List.of() : List.of(new InlineNode.TextRun(code.code(), TextMarkStyle.DEFAULT)),
                    ParagraphStyle.DEFAULT));
            label = "Paragraph";
        } else if (block instanceof DocumentBlock.TextContainerBlock tc) {
            replaceBlockAt(path, new DocumentBlock.CodeBlock(tc.id(), language,
                    InlineNode.plainText(tc.inlines()), ParagraphStyle.DEFAULT));
            label = "Code Block";
        }
        mergeId = -1;
        return this;
    }

    /// Increases list nesting depth for all selected {@link DocumentBlock.ListItemBlock}s (clamped to 8).
    public DocumentTransaction indentList() {
        return convertSelectedTextBlocks(tc -> tc instanceof DocumentBlock.ListItemBlock li
                ? li.withIndentLevel(Math.min(8, li.indentLevel() + 1)) : tc, "Indent List");
    }

    /// Decreases list nesting depth (or converts level-0 list items back to paragraphs).
    public DocumentTransaction outdentList() {
        return convertSelectedTextBlocks(tc -> {
            if (tc instanceof DocumentBlock.ListItemBlock li) {
                return li.indentLevel() > 0
                        ? li.withIndentLevel(li.indentLevel() - 1)
                        : new DocumentBlock.ParagraphBlock(li.id(), li.inlines(), li.style());
            }
            return tc;
        }, "Outdent List");
    }

    /// Toggles the completion state of a {@link DocumentBlock.ListKind#TASK} item at {@code path}.
    public DocumentTransaction toggleTaskChecked(int[] path) {
        if (doc.blockAt(path) instanceof DocumentBlock.ListItemBlock li && li.kind() == DocumentBlock.ListKind.TASK) {
            replaceBlockAt(path, li.withChecked(!li.checked()));
            label = "Toggle Task";
            mergeId = -1;
        }
        return this;
    }

    /// Toggles bold on the active selection or pending typing marks.
    public DocumentTransaction toggleBold() { return toggleFlag(TextMarkStyle::bold, TextMarkStyle::withBold, "Bold"); }

    /// Toggles italic on the active selection or pending typing marks.
    public DocumentTransaction toggleItalic() { return toggleFlag(TextMarkStyle::italic, TextMarkStyle::withItalic, "Italic"); }

    /// Toggles underline on the active selection or pending typing marks.
    public DocumentTransaction toggleUnderline() { return toggleFlag(TextMarkStyle::underline, TextMarkStyle::withUnderline, "Underline"); }

    /// Toggles strikethrough on the active selection or pending typing marks.
    public DocumentTransaction toggleStrikethrough() { return toggleFlag(TextMarkStyle::strikethrough, TextMarkStyle::withStrikethrough, "Strikethrough"); }

    /// Toggles inline code on the active selection or pending typing marks.
    public DocumentTransaction toggleCode() { return toggleFlag(TextMarkStyle::code, TextMarkStyle::withCode, "Code"); }

    /// Toggles superscript on the active selection or pending typing marks.
    public DocumentTransaction toggleSuperscript() { return toggleFlag(TextMarkStyle::superscript, TextMarkStyle::withSuperscript, "Superscript"); }

    /// Toggles subscript on the active selection or pending typing marks.
    public DocumentTransaction toggleSubscript() { return toggleFlag(TextMarkStyle::subscript, TextMarkStyle::withSubscript, "Subscript"); }

    /// Sets or clears hyperlink target on the active selection or stored marks.
    public DocumentTransaction setLink(@Nullable String href) {
        return applyMark(m -> m.withLinkHref(href), href == null ? "Remove Link" : "Link");
    }

    /// Clears all inline formatting marks on the active selection or stored marks.
    public DocumentTransaction clearMarks() {
        if (sel.isCollapsed()) {
            sel = sel.withStoredMarks(TextMarkStyle.DEFAULT);
            return this;
        }
        return applyMark(_ -> TextMarkStyle.DEFAULT, "Clear Formatting");
    }

    /// Applies an arbitrary {@link TextMarkStyle} transform to the active selection or stored marks.
    public DocumentTransaction applyMark(UnaryOperator<TextMarkStyle> updater) {
        return applyMark(updater, "Format");
    }

    /// Applies an arbitrary {@link TextMarkStyle} transform with an explicit undo label.
    public DocumentTransaction applyMark(UnaryOperator<TextMarkStyle> updater, String opLabel) {
        Objects.requireNonNull(updater, "updater");
        if (sel.isCollapsed()) {
            var current = activeMarks();
            sel = sel.withStoredMarks(updater.apply(current));
            return this;
        }
        var start = sel.start(doc);
        var end = sel.end(doc);
        for (int[] path : doc.linearEditablePaths()) {
            int cmpS = RichDocument.comparePathArrays(path, start.blockPath());
            int cmpE = RichDocument.comparePathArrays(path, end.blockPath());
            if (cmpS < 0) continue;
            if (cmpE > 0) break;
            if (doc.blockAt(path) instanceof DocumentBlock.TextContainerBlock tc) {
                int len = InlineNode.totalLength(tc.inlines());
                int lo = cmpS == 0 ? start.inlineOffset() : 0;
                int hi = cmpE == 0 ? end.inlineOffset() : len;
                if (lo < hi) {
                    replaceBlockAt(path, tc.withInlines(mapMarkRange(tc.inlines(), lo, hi, updater)));
                }
            }
        }
        this.label = opLabel;
        this.mergeId = -1;
        return this;
    }

    /// Updates {@link ParagraphStyle} on every block intersected by the selection.
    public DocumentTransaction updateParagraphStyle(UnaryOperator<ParagraphStyle> updater) {
        return updateParagraphStyle(updater, "Paragraph Style");
    }

    /// Updates {@link ParagraphStyle} with an explicit undo label.
    public DocumentTransaction updateParagraphStyle(UnaryOperator<ParagraphStyle> updater, String opLabel) {
        Objects.requireNonNull(updater, "updater");
        var paths = selectedEditablePaths();
        for (int[] path : paths) {
            var block = doc.blockAt(path);
            if (block instanceof DocumentBlock.TextContainerBlock tc) {
                var next = updater.apply(tc.style());
                if (!next.equals(tc.style())) replaceBlockAt(path, tc.withStyle(next));
            } else if (block instanceof DocumentBlock.CodeBlock code) {
                var next = updater.apply(code.style());
                if (!next.equals(code.style())) replaceBlockAt(path, code.withStyle(next));
            }
        }
        this.label = opLabel;
        this.mergeId = -1;
        return this;
    }

    /// Inserts a uniform empty table after the active top-level block (or replaces an empty paragraph).
    public DocumentTransaction insertTable(int rows, int cols) {
        var table = DocumentBlock.TableBlock.createEmpty(rows, cols, true);
        insertBlockAtCursor(table);
        int tableIdx = activeTopLevelInsertionIndex();
        var cellPath = new int[]{tableIdx, 0, 0, 0};
        if (doc.isValidEditablePath(cellPath)) {
            sel = DocumentSelection.collapsed(new DocumentPosition(cellPath, 0));
        }
        label = "Insert Table";
        mergeId = -1;
        return this;
    }

    /// Inserts a horizontal divider block after the current block.
    public DocumentTransaction insertHorizontalRule() {
        insertBlockAtCursor(DocumentBlock.HorizontalRuleBlock.create());
        label = "Insert Horizontal Rule";
        mergeId = -1;
        return this;
    }

    /// Inserts an explicit forced page break block after the current block.
    public DocumentTransaction insertPageBreak() {
        insertBlockAtCursor(DocumentBlock.PageBreakBlock.create());
        label = "Insert Page Break";
        mergeId = -1;
        return this;
    }

    /// Inserts an {@link DocumentBlock.ImageBlock} after the current block.
    public DocumentTransaction insertImageBlock(DocumentBlock.ImageBlock image) {
        Objects.requireNonNull(image, "image");
        insertBlockAtCursor(image);
        label = "Insert Image";
        mergeId = -1;
        return this;
    }

    /// Inserts a table row above or below the row containing the caret.
    public DocumentTransaction insertRow(boolean above) {
        var loc = activeTableCellLocation();
        if (loc == null) return this;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        int insertAt = above ? loc.row() : loc.row() + 1;
        var cells = new ArrayList<DocumentBlock.TableCellNode>(table.columnCount());
        for (int c = 0; c < table.columnCount(); c++) {
            cells.add(DocumentBlock.TableCellNode.empty());
        }
        var nextRows = new ArrayList<>(table.rows());
        nextRows.add(insertAt, new DocumentBlock.TableRowNode(DocumentNodeId.next(), false, cells));
        replaceBlockAt(loc.tablePath(), table.withRows(nextRows));
        int nextRow = above ? loc.row() + 1 : loc.row() + 1;
        int targetRow = Math.clamp(nextRow, 0, nextRows.size() - 1);
        sel = DocumentSelection.collapsed(new DocumentPosition(
                RichDocument.append(loc.tablePath(), targetRow, 0, 0), 0));
        label = "Insert Row";
        mergeId = -1;
        return this;
    }

    /// Inserts a table column left or right of the column containing the caret.
    public DocumentTransaction insertColumn(boolean left) {
        var loc = activeTableCellLocation();
        if (loc == null) return this;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        int insertCol = left ? loc.col() : loc.col() + 1;
        var nextWeights = new ArrayList<>(table.columnWeights());
        nextWeights.add(Math.clamp(insertCol, 0, nextWeights.size()), 1f);
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (var row : table.rows()) {
            var nextCells = new ArrayList<>(row.cells());
            int colPos = 0;
            int idx = nextCells.size();
            for (int i = 0; i < nextCells.size(); i++) {
                if (colPos >= insertCol) {
                    idx = i;
                    break;
                }
                colPos += nextCells.get(i).colSpan();
            }
            nextCells.add(idx, DocumentBlock.TableCellNode.empty());
            nextRows.add(row.withCells(nextCells));
        }
        replaceBlockAt(loc.tablePath(), new DocumentBlock.TableBlock(
                table.id(), nextRows, nextWeights, table.repeatHeaderRow(), table.borderWidth(), table.borderColor()));
        label = "Insert Column";
        mergeId = -1;
        return this;
    }

    /// Deletes the row containing the caret (keeps at least 1 row in the table).
    public DocumentTransaction deleteRow() {
        var loc = activeTableCellLocation();
        if (loc == null) return this;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        if (table.rows().size() <= 1) return this;
        var nextRows = new ArrayList<>(table.rows());
        nextRows.remove(loc.row());
        replaceBlockAt(loc.tablePath(), table.withRows(nextRows));
        int nextRow = Math.min(loc.row(), nextRows.size() - 1);
        sel = DocumentSelection.collapsed(new DocumentPosition(
                RichDocument.append(loc.tablePath(), nextRow, 0, 0), 0));
        label = "Delete Row";
        mergeId = -1;
        return this;
    }

    /// Deletes the column containing the caret (keeps at least 1 column in the table).
    public DocumentTransaction deleteColumn() {
        var loc = activeTableCellLocation();
        if (loc == null) return this;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        if (table.columnCount() <= 1) return this;
        int removeCol = loc.col();
        var nextWeights = new ArrayList<>(table.columnWeights());
        if (removeCol < nextWeights.size()) nextWeights.remove(removeCol);
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (var row : table.rows()) {
            var nextCells = new ArrayList<>(row.cells());
            int colPos = 0;
            for (int i = 0; i < nextCells.size(); i++) {
                var cell = nextCells.get(i);
                if (removeCol >= colPos && removeCol < colPos + cell.colSpan()) {
                    if (cell.colSpan() > 1) {
                        nextCells.set(i, new DocumentBlock.TableCellNode(cell.id(), cell.colSpan() - 1,
                                cell.rowSpan(), cell.blocks(), cell.background(), cell.verticalAlign()));
                    } else if (nextCells.size() > 1) {
                        nextCells.remove(i);
                    }
                    break;
                }
                colPos += cell.colSpan();
            }
            nextRows.add(row.withCells(nextCells));
        }
        replaceBlockAt(loc.tablePath(), new DocumentBlock.TableBlock(
                table.id(), nextRows, nextWeights, table.repeatHeaderRow(), table.borderWidth(), table.borderColor()));
        int nextCol = Math.min(removeCol, nextWeights.size() - 1);
        sel = DocumentSelection.collapsed(new DocumentPosition(
                RichDocument.append(loc.tablePath(), loc.row(), nextCol, 0), 0));
        label = "Delete Column";
        mergeId = -1;
        return this;
    }

    /// Merges cells covered by {@code range} into one spanning cell combining their blocks.
    public DocumentTransaction mergeCells(TableCellRange range) {
        Objects.requireNonNull(range, "range");
        if (!range.isMultiCell()) return this;
        if (!(doc.blockAt(range.tablePath()) instanceof DocumentBlock.TableBlock table)) return this;
        int minR = Math.clamp(range.minRow(), 0, table.rows().size() - 1);
        int maxR = Math.clamp(range.maxRow(), minR, table.rows().size() - 1);
        int minC = Math.clamp(range.minCol(), 0, table.columnCount() - 1);
        int maxC = Math.clamp(range.maxCol(), minC, table.columnCount() - 1);
        int spanRows = maxR - minR + 1;
        int spanCols = maxC - minC + 1;
        var mergedBlocks = new ArrayList<DocumentBlock>();
        @Nullable Color bg = null;
        var align = DocumentBlock.CellVerticalAlign.TOP;
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (int r = 0; r < table.rows().size(); r++) {
            var row = table.rows().get(r);
            if (r < minR || r > maxR) {
                nextRows.add(row);
                continue;
            }
            var nextCells = new ArrayList<DocumentBlock.TableCellNode>();
            for (int c = 0; c < row.cells().size(); c++) {
                var cell = row.cells().get(c);
                if (c >= minC && c <= maxC) {
                    if (bg == null && cell.background() != null) bg = cell.background();
                    if (r == minR && c == minC) align = cell.verticalAlign();
                    for (var b : cell.blocks()) {
                        boolean blank = b instanceof DocumentBlock.ParagraphBlock p
                                && InlineNode.totalLength(p.inlines()) == 0;
                        if (!blank) mergedBlocks.add(b);
                    }
                    if (r == minR && c == minC) {
                        // Placeholder replaced immediately below after gathering content.
                        nextCells.add(cell);
                    }
                } else {
                    nextCells.add(cell);
                }
            }
            nextRows.add(row.withCells(nextCells));
        }
        var targetRow = nextRows.get(minR);
        var targetCells = new ArrayList<>(targetRow.cells());
        int insertIdx = Math.min(minC, targetCells.size() - 1);
        var merged = new DocumentBlock.TableCellNode(
                DocumentNodeId.next(), spanCols, spanRows,
                mergedBlocks.isEmpty() ? List.of(DocumentBlock.ParagraphBlock.empty()) : mergedBlocks,
                bg, align);
        targetCells.set(insertIdx, merged);
        nextRows.set(minR, targetRow.withCells(targetCells));
        replaceBlockAt(range.tablePath(), table.withRows(nextRows));
        sel = DocumentSelection.collapsed(new DocumentPosition(
                RichDocument.append(range.tablePath(), minR, insertIdx, 0), 0));
        label = "Merge Cells";
        mergeId = -1;
        return this;
    }

    /// Splits a merged cell at {@code (row, cellIndex)} back into 1x1 cells.
    public DocumentTransaction splitCell(int[] tablePath, int rowIdx, int cellIdx) {
        if (!(doc.blockAt(tablePath) instanceof DocumentBlock.TableBlock table)) return this;
        var row = table.rows().get(rowIdx);
        var cell = row.cells().get(cellIdx);
        if (cell.colSpan() == 1 && cell.rowSpan() == 1) return this;
        var nextRows = new ArrayList<>(table.rows());
        var rowCells = new ArrayList<>(row.cells());
        rowCells.set(cellIdx, new DocumentBlock.TableCellNode(
                cell.id(), 1, 1, cell.blocks(), cell.background(), cell.verticalAlign()));
        for (int extra = 1; extra < cell.colSpan(); extra++) {
            rowCells.add(cellIdx + extra, DocumentBlock.TableCellNode.empty());
        }
        nextRows.set(rowIdx, row.withCells(rowCells));
        for (int dr = 1; dr < cell.rowSpan() && rowIdx + dr < nextRows.size(); dr++) {
            var below = nextRows.get(rowIdx + dr);
            var belowCells = new ArrayList<>(below.cells());
            int insertPos = Math.min(cellIdx, belowCells.size());
            for (int c = 0; c < cell.colSpan(); c++) {
                belowCells.add(insertPos + c, DocumentBlock.TableCellNode.empty());
            }
            nextRows.set(rowIdx + dr, below.withCells(belowCells));
        }
        replaceBlockAt(tablePath, table.withRows(nextRows));
        label = "Split Cell";
        mergeId = -1;
        return this;
    }

    /// Replaces column weights of the table at {@code tablePath}.
    public DocumentTransaction setColumnWeights(int[] tablePath, List<Float> weights) {
        if (!(doc.blockAt(tablePath) instanceof DocumentBlock.TableBlock table)) return this;
        replaceBlockAt(tablePath, table.withColumnWeights(weights));
        label = "Resize Column";
        mergeId = -1;
        return this;
    }

    /// Sets or clears background color on every cell covered by {@code range}.
    public DocumentTransaction setCellBackground(TableCellRange range, @Nullable Color background) {
        if (!(doc.blockAt(range.tablePath()) instanceof DocumentBlock.TableBlock table)) return this;
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (int r = 0; r < table.rows().size(); r++) {
            var row = table.rows().get(r);
            if (r < range.minRow() || r > range.maxRow()) {
                nextRows.add(row);
                continue;
            }
            var nextCells = new ArrayList<DocumentBlock.TableCellNode>(row.cells().size());
            for (int c = 0; c < row.cells().size(); c++) {
                var cell = row.cells().get(c);
                nextCells.add(c >= range.minCol() && c <= range.maxCol() ? cell.withBackground(background) : cell);
            }
            nextRows.add(row.withCells(nextCells));
        }
        replaceBlockAt(range.tablePath(), table.withRows(nextRows));
        label = "Cell Background";
        mergeId = -1;
        return this;
    }

    /// Inserts a pasted/decoded block fragment at the caret, merging leading/trailing paragraphs cleanly.
    public DocumentTransaction insertFragment(List<? extends DocumentBlock> fragment) {
        Objects.requireNonNull(fragment, "fragment");
        if (fragment.isEmpty()) return this;
        if (!sel.isCollapsed()) {
            deleteSelectionInternal();
        }
        if (fragment.size() == 1 && fragment.getFirst() instanceof DocumentBlock.ParagraphBlock single) {
            for (var node : single.inlines()) {
                insertInlineAtCaret(node);
            }
            label = "Paste";
            mergeId = -1;
            return this;
        }
        int[] path = sel.focus().blockPath();
        var current = doc.blockAt(path);
        var siblings = siblingList(path);
        int idx = path[path.length - 1];
        if (current instanceof DocumentBlock.TextContainerBlock tc) {
            int offset = sel.focus().inlineOffset();
            var before = InlineNode.slice(tc.inlines(), 0, offset);
            var after = InlineNode.slice(tc.inlines(), offset, InlineNode.totalLength(tc.inlines()));
            var nextSiblings = new ArrayList<DocumentBlock>(siblings.size() + fragment.size());
            nextSiblings.addAll(siblings.subList(0, idx));
            var first = fragment.getFirst();
            if (first instanceof DocumentBlock.TextContainerBlock firstTc) {
                var mergedFirst = new ArrayList<InlineNode>(before.size() + firstTc.inlines().size());
                mergedFirst.addAll(before);
                mergedFirst.addAll(firstTc.inlines());
                nextSiblings.add(tc.withInlines(mergedFirst));
                dirtyIds.add(tc.id());
            } else {
                nextSiblings.add(tc.withInlines(before));
                nextSiblings.add(first);
                dirtyIds.add(tc.id());
                dirtyIds.add(first.id());
            }
            for (int i = 1; i < fragment.size() - 1; i++) {
                nextSiblings.add(fragment.get(i));
                dirtyIds.add(fragment.get(i).id());
            }
            var last = fragment.getLast();
            int endIdx = nextSiblings.size();
            int endOffset;
            if (last instanceof DocumentBlock.TextContainerBlock lastTc) {
                var mergedLast = new ArrayList<InlineNode>(lastTc.inlines().size() + after.size());
                mergedLast.addAll(lastTc.inlines());
                mergedLast.addAll(after);
                nextSiblings.add(lastTc.withInlines(mergedLast));
                dirtyIds.add(lastTc.id());
                endOffset = InlineNode.totalLength(lastTc.inlines());
            } else {
                nextSiblings.add(last);
                dirtyIds.add(last.id());
                var trailing = new DocumentBlock.ParagraphBlock(DocumentNodeId.next(), after, ParagraphStyle.DEFAULT);
                nextSiblings.add(trailing);
                dirtyIds.add(trailing.id());
                endIdx = nextSiblings.size() - 1;
                endOffset = 0;
            }
            nextSiblings.addAll(siblings.subList(idx + 1, siblings.size()));
            replaceSiblingList(path, nextSiblings);
            int[] endPath = Arrays.copyOf(path, path.length);
            endPath[endPath.length - 1] = endIdx;
            sel = DocumentSelection.collapsed(new DocumentPosition(endPath, endOffset));
        } else {
            var nextSiblings = new ArrayList<DocumentBlock>(siblings);
            for (int i = 0; i < fragment.size(); i++) {
                nextSiblings.add(idx + 1 + i, fragment.get(i));
                dirtyIds.add(fragment.get(i).id());
            }
            replaceSiblingList(path, nextSiblings);
        }
        label = "Paste";
        mergeId = -1;
        return this;
    }

    /// Returns the effective {@link TextMarkStyle} at the current selection (preferring stored marks).
    private TextMarkStyle activeMarks() {
        if (sel.storedMarks() != null) return sel.storedMarks();
        return doc.markAt(sel.start(doc));
    }

    /// Sets typing label and merge ID when the change qualifies as a coalescible run.
    private void markTyping(String opLabel, int candidateMergeId, boolean coalescible) {
        this.label = opLabel;
        this.mergeId = coalescible && mergeId == -1 ? candidateMergeId : -1;
    }

    /// Performs selection deletion across single blocks, sibling blocks, or nested containers.
    private void deleteSelectionInternal() {
        if (sel.cellRange() != null && sel.cellRange().isMultiCell()) {
            var range = sel.cellRange();
            if (doc.blockAt(range.tablePath()) instanceof DocumentBlock.TableBlock table) {
                var nextRows = new ArrayList<>(table.rows());
                for (int r = range.minRow(); r <= range.maxRow() && r < nextRows.size(); r++) {
                    var row = nextRows.get(r);
                    var nextCells = new ArrayList<>(row.cells());
                    for (int c = range.minCol(); c <= range.maxCol() && c < nextCells.size(); c++) {
                        nextCells.set(c, nextCells.get(c).withBlocks(List.of(DocumentBlock.ParagraphBlock.empty())));
                    }
                    nextRows.set(r, row.withCells(nextCells));
                }
                replaceBlockAt(range.tablePath(), table.withRows(nextRows));
                sel = DocumentSelection.collapsed(new DocumentPosition(
                        RichDocument.append(range.tablePath(), range.minRow(), range.minCol(), 0), 0));
                return;
            }
        }
        var start = sel.start(doc);
        var end = sel.end(doc);
        if (start.sameBlock(end)) {
            int[] path = start.blockPath();
            var block = doc.blockAt(path);
            if (block instanceof DocumentBlock.TextContainerBlock tc) {
                int len = InlineNode.totalLength(tc.inlines());
                var left = InlineNode.slice(tc.inlines(), 0, start.inlineOffset());
                var right = InlineNode.slice(tc.inlines(), end.inlineOffset(), len);
                var merged = new ArrayList<InlineNode>(left.size() + right.size());
                merged.addAll(left);
                merged.addAll(right);
                replaceBlockAt(path, tc.withInlines(merged));
            } else if (block instanceof DocumentBlock.CodeBlock code) {
                String s = code.code();
                int lo = Math.clamp(start.inlineOffset(), 0, s.length());
                int hi = Math.clamp(end.inlineOffset(), lo, s.length());
                replaceBlockAt(path, code.withCode(s.substring(0, lo) + s.substring(hi)));
            }
            sel = DocumentSelection.collapsed(start);
            return;
        }
        // Same parent container deletion: merge start and end blocks directly and drop intermediate siblings.
        if (sameParent(start.blockPath(), end.blockPath())) {
            int[] startPath = start.blockPath();
            int startIdx = startPath[startPath.length - 1];
            int endIdx = end.blockPath()[end.blockPath().length - 1];
            var siblings = siblingList(startPath);
            var startBlock = siblings.get(startIdx);
            var endBlock = siblings.get(endIdx);
            var nextSiblings = new ArrayList<DocumentBlock>();
            nextSiblings.addAll(siblings.subList(0, startIdx));
            if (startBlock instanceof DocumentBlock.TextContainerBlock sTc
                    && endBlock instanceof DocumentBlock.TextContainerBlock eTc) {
                var left = InlineNode.slice(sTc.inlines(), 0, start.inlineOffset());
                var right = InlineNode.slice(eTc.inlines(), end.inlineOffset(), InlineNode.totalLength(eTc.inlines()));
                var combined = new ArrayList<InlineNode>(left.size() + right.size());
                combined.addAll(left);
                combined.addAll(right);
                nextSiblings.add(sTc.withInlines(combined));
                dirtyIds.add(sTc.id());
                dirtyIds.add(eTc.id());
            } else if (startBlock instanceof DocumentBlock.TextContainerBlock sTc) {
                nextSiblings.add(sTc.withInlines(InlineNode.slice(sTc.inlines(), 0, start.inlineOffset())));
                dirtyIds.add(sTc.id());
            } else {
                nextSiblings.add(DocumentBlock.ParagraphBlock.empty());
            }
            for (int i = startIdx + 1; i <= endIdx; i++) {
                dirtyIds.add(siblings.get(i).id());
            }
            nextSiblings.addAll(siblings.subList(endIdx + 1, siblings.size()));
            replaceSiblingList(startPath, nextSiblings);
            sel = DocumentSelection.collapsed(start);
            return;
        }
        // Cross-container deletion (e.g. spanning out of a blockquote or across table cells):
        // Trim start tail, clear interior editable leaves, trim end head, keeping container invariants intact.
        var paths = doc.linearEditablePaths();
        var toUpdate = new ArrayList<int[]>();
        for (int[] p : paths) {
            if (RichDocument.comparePathArrays(p, start.blockPath()) >= 0
                    && RichDocument.comparePathArrays(p, end.blockPath()) <= 0) {
                toUpdate.add(p);
            }
        }
        for (int[] p : toUpdate) {
            var b = doc.blockAt(p);
            int cmpS = RichDocument.comparePathArrays(p, start.blockPath());
            int cmpE = RichDocument.comparePathArrays(p, end.blockPath());
            if (b instanceof DocumentBlock.TextContainerBlock tc) {
                int len = InlineNode.totalLength(tc.inlines());
                var nextInlines = cmpS == 0
                        ? InlineNode.slice(tc.inlines(), 0, start.inlineOffset())
                        : cmpE == 0 ? InlineNode.slice(tc.inlines(), end.inlineOffset(), len) : List.<InlineNode>of();
                replaceBlockAt(p, tc.withInlines(nextInlines));
            } else if (b instanceof DocumentBlock.CodeBlock code) {
                String s = code.code();
                String nextCode = cmpS == 0 ? s.substring(0, Math.clamp(start.inlineOffset(), 0, s.length()))
                        : cmpE == 0 ? s.substring(Math.clamp(end.inlineOffset(), 0, s.length())) : "";
                replaceBlockAt(p, code.withCode(nextCode));
            }
        }
        // If start and end share top-level blockquote boundary, drop fully emptied top-level middle blocks.
        if (start.blockPath()[0] != end.blockPath()[0]
                && !(doc.blockAt(new int[]{start.blockPath()[0]}) instanceof DocumentBlock.TableBlock)
                && !(doc.blockAt(new int[]{end.blockPath()[0]}) instanceof DocumentBlock.TableBlock)) {
            int firstRoot = start.blockPath()[0];
            int lastRoot = end.blockPath()[0];
            if (lastRoot - firstRoot > 1) {
                var nextRoots = new ArrayList<DocumentBlock>(doc.blocks());
                for (int r = lastRoot - 1; r > firstRoot; r--) {
                    dirtyIds.add(nextRoots.get(r).id());
                    nextRoots.remove(r);
                }
                doc = doc.withBlocks(nextRoots);
                docChanged = true;
            }
        }
        sel = DocumentSelection.collapsed(start);
    }

    /// Inserts an inline node at the collapsed caret inside a {@link DocumentBlock.TextContainerBlock}.
    private void insertInlineAtCaret(InlineNode node) {
        int[] path = sel.focus().blockPath();
        var block = doc.blockAt(path);
        if (block instanceof DocumentBlock.TextContainerBlock tc) {
            int offset = Math.clamp(sel.focus().inlineOffset(), 0, InlineNode.totalLength(tc.inlines()));
            var before = InlineNode.slice(tc.inlines(), 0, offset);
            var after = InlineNode.slice(tc.inlines(), offset, InlineNode.totalLength(tc.inlines()));
            var next = new ArrayList<InlineNode>(before.size() + after.size() + 1);
            next.addAll(before);
            next.add(node);
            next.addAll(after);
            replaceBlockAt(path, tc.withInlines(next));
            sel = DocumentSelection.collapsed(new DocumentPosition(path, offset + node.inlineLength()));
        }
    }

    /// Splits the leaf block at the caret according to semantic block rules.
    private void splitBlockInternal() {
        int[] path = sel.focus().blockPath();
        var block = doc.blockAt(path);
        if (block instanceof DocumentBlock.CodeBlock code) {
            int offset = Math.clamp(sel.focus().inlineOffset(), 0, code.code().length());
            String nextCode = code.code().substring(0, offset) + "\n" + code.code().substring(offset);
            replaceBlockAt(path, code.withCode(nextCode));
            sel = DocumentSelection.collapsed(new DocumentPosition(path, offset + 1));
            return;
        }
        if (!(block instanceof DocumentBlock.TextContainerBlock tc)) return;
        int len = InlineNode.totalLength(tc.inlines());
        int offset = Math.clamp(sel.focus().inlineOffset(), 0, len);
        // Empty list item: outdent or unwrap to paragraph.
        if (tc instanceof DocumentBlock.ListItemBlock li && len == 0) {
            if (li.indentLevel() > 0) {
                replaceBlockAt(path, li.withIndentLevel(li.indentLevel() - 1));
            } else {
                replaceBlockAt(path, new DocumentBlock.ParagraphBlock(li.id(), List.of(), li.style()));
            }
            return;
        }
        // Empty trailing paragraph inside a blockquote: exit blockquote into a new sibling paragraph.
        if (len == 0 && path.length >= 2) {
            int[] parentPath = Arrays.copyOf(path, path.length - 1);
            if (doc.blockAt(parentPath) instanceof DocumentBlock.BlockquoteBlock quote
                    && path[path.length - 1] == quote.children().size() - 1) {
                var quoteSibs = siblingList(parentPath);
                int quoteIdx = parentPath[parentPath.length - 1];
                var nextQuoteSibs = new ArrayList<>(quoteSibs);
                if (quote.children().size() > 1) {
                    var trimmed = quote.children().subList(0, quote.children().size() - 1);
                    nextQuoteSibs.set(quoteIdx, quote.withChildren(trimmed));
                }
                var escaped = DocumentBlock.ParagraphBlock.empty();
                nextQuoteSibs.add(quoteIdx + 1, escaped);
                dirtyIds.add(quote.id());
                dirtyIds.add(escaped.id());
                replaceSiblingList(parentPath, nextQuoteSibs);
                int[] nextPath = Arrays.copyOf(parentPath, parentPath.length);
                nextPath[nextPath.length - 1] = quoteIdx + 1;
                sel = DocumentSelection.collapsed(new DocumentPosition(nextPath, 0));
                return;
            }
        }
        var before = InlineNode.slice(tc.inlines(), 0, offset);
        var after = InlineNode.slice(tc.inlines(), offset, len);
        var first = tc.withInlines(before);
        var nextId = DocumentNodeId.next();
        DocumentBlock second = switch (tc) {
            case DocumentBlock.ParagraphBlock p -> new DocumentBlock.ParagraphBlock(nextId, after, p.style());
            case DocumentBlock.HeadingBlock h -> offset == len
                    ? new DocumentBlock.ParagraphBlock(nextId, List.of(), ParagraphStyle.DEFAULT)
                    : new DocumentBlock.HeadingBlock(nextId, h.level(), after, h.style());
            case DocumentBlock.ListItemBlock li ->
                    new DocumentBlock.ListItemBlock(nextId, li.kind(), li.indentLevel(), false, after, li.style());
        };
        var siblings = siblingList(path);
        var nextSiblings = new ArrayList<DocumentBlock>(siblings.size() + 1);
        int idx = path[path.length - 1];
        nextSiblings.addAll(siblings.subList(0, idx));
        nextSiblings.add(first);
        nextSiblings.add(second);
        nextSiblings.addAll(siblings.subList(idx + 1, siblings.size()));
        dirtyIds.add(first.id());
        dirtyIds.add(second.id());
        replaceSiblingList(path, nextSiblings);
        int[] nextPath = Arrays.copyOf(path, path.length);
        nextPath[nextPath.length - 1] = idx + 1;
        sel = DocumentSelection.collapsed(new DocumentPosition(nextPath, 0));
    }

    /// Toggles a boolean flag mark across the selection or pending typing marks.
    private DocumentTransaction toggleFlag(
            java.util.function.Predicate<TextMarkStyle> getter,
            java.util.function.BiFunction<TextMarkStyle, Boolean, TextMarkStyle> setter,
            String opLabel) {
        if (sel.isCollapsed()) {
            var current = activeMarks();
            sel = sel.withStoredMarks(setter.apply(current, !getter.test(current)));
            return this;
        }
        boolean allOn = true;
        var start = sel.start(doc);
        var end = sel.end(doc);
        for (int[] path : doc.linearEditablePaths()) {
            int cmpS = RichDocument.comparePathArrays(path, start.blockPath());
            int cmpE = RichDocument.comparePathArrays(path, end.blockPath());
            if (cmpS < 0) continue;
            if (cmpE > 0) break;
            if (doc.blockAt(path) instanceof DocumentBlock.TextContainerBlock tc) {
                int len = InlineNode.totalLength(tc.inlines());
                int lo = cmpS == 0 ? start.inlineOffset() : 0;
                int hi = cmpE == 0 ? end.inlineOffset() : len;
                var slice = InlineNode.slice(tc.inlines(), lo, hi);
                for (var n : slice) {
                    if (n instanceof InlineNode.TextRun run && !getter.test(run.marks())) {
                        allOn = false;
                        break;
                    }
                    if (n instanceof InlineNode.InlineField f && !getter.test(f.marks())) {
                        allOn = false;
                        break;
                    }
                }
            }
            if (!allOn) break;
        }
        boolean nextValue = !allOn;
        return applyMark(m -> setter.apply(m, nextValue), opLabel);
    }

    /// Converts all text blocks intersected by the selection.
    private DocumentTransaction convertSelectedTextBlocks(
            UnaryOperator<DocumentBlock.TextContainerBlock> mapper, String opLabel) {
        for (int[] path : selectedEditablePaths()) {
            if (doc.blockAt(path) instanceof DocumentBlock.TextContainerBlock tc) {
                var next = mapper.apply(tc);
                if (!next.equals(tc)) replaceBlockAt(path, next);
            }
        }
        this.label = opLabel;
        this.mergeId = -1;
        return this;
    }

    /// Inserts a non-text block after the current top-level block (or replaces an empty top-level paragraph).
    private void insertBlockAtCursor(DocumentBlock newBlock) {
        int rootIdx = sel.focus().rootIndex();
        var nextRoots = new ArrayList<>(doc.blocks());
        var existing = nextRoots.get(rootIdx);
        if (existing instanceof DocumentBlock.ParagraphBlock p && InlineNode.totalLength(p.inlines()) == 0) {
            nextRoots.set(rootIdx, newBlock);
            dirtyIds.add(existing.id());
        } else {
            nextRoots.add(rootIdx + 1, newBlock);
        }
        dirtyIds.add(newBlock.id());
        doc = doc.withBlocks(nextRoots);
        docChanged = true;
    }

    /// Returns the index where a block inserted via {@link #insertBlockAtCursor} resides.
    private int activeTopLevelInsertionIndex() {
        int rootIdx = sel.focus().rootIndex();
        return Math.min(rootIdx, doc.blocks().size() - 1);
    }

    /// Returns all editable leaf block paths covered by the active selection.
    private List<int[]> selectedEditablePaths() {
        if (sel.isCollapsed()) return List.of(sel.focus().blockPath());
        var start = sel.start(doc);
        var end = sel.end(doc);
        var out = new ArrayList<int[]>();
        for (int[] p : doc.linearEditablePaths()) {
            if (RichDocument.comparePathArrays(p, start.blockPath()) >= 0
                    && RichDocument.comparePathArrays(p, end.blockPath()) <= 0) {
                out.add(p);
            }
        }
        return out;
    }

    /// Applies {@code updater} to all inline nodes overlapping {@code [lo, hi)}.
    private static List<InlineNode> mapMarkRange(
            List<InlineNode> inlines, int lo, int hi, UnaryOperator<TextMarkStyle> updater) {
        var out = new ArrayList<InlineNode>(inlines.size() + 2);
        int pos = 0;
        for (var node : inlines) {
            int len = node.inlineLength();
            int next = pos + len;
            if (next <= lo || pos >= hi) {
                out.add(node);
            } else if (node instanceof InlineNode.TextRun run) {
                int relLo = Math.max(0, lo - pos);
                int relHi = Math.min(len, hi - pos);
                if (relLo > 0) out.add(new InlineNode.TextRun(run.text().substring(0, relLo), run.marks()));
                out.add(new InlineNode.TextRun(run.text().substring(relLo, relHi), updater.apply(run.marks())));
                if (relHi < len) out.add(new InlineNode.TextRun(run.text().substring(relHi), run.marks()));
            } else if (node instanceof InlineNode.InlineField field) {
                out.add(new InlineNode.InlineField(field.kind(), updater.apply(field.marks())));
            } else {
                out.add(node);
            }
            pos = next;
        }
        return InlineNode.normalize(out);
    }

    /// Replaces the single block addressed by {@code path} while preserving sibling IDs and recording dirtiness.
    private void replaceBlockAt(int[] path, DocumentBlock replacement) {
        dirtyIds.add(replacement.id());
        var existing = doc.blockAt(path);
        dirtyIds.add(existing.id());
        var siblings = new ArrayList<>(siblingList(path));
        siblings.set(path[path.length - 1], replacement);
        replaceSiblingList(path, siblings);
    }

    /// Returns the list of siblings containing the block at {@code path}.
    private List<DocumentBlock> siblingList(int[] path) {
        if (path.length == 1) return doc.blocks();
        // Check if parent is a table cell (path ends with row, col, blockIdx) or a blockquote (path ends with childIdx).
        if (path.length >= 4) {
            int[] maybeTable = Arrays.copyOf(path, path.length - 3);
            if (isTablePath(maybeTable)) {
                var table = (DocumentBlock.TableBlock) doc.blockAt(maybeTable);
                return table.rows().get(path[path.length - 3]).cells().get(path[path.length - 2]).blocks();
            }
        }
        int[] quotePath = Arrays.copyOf(path, path.length - 1);
        var quote = (DocumentBlock.BlockquoteBlock) doc.blockAt(quotePath);
        return quote.children();
    }

    /// Replaces the sibling list containing {@code path} up to the document root.
    private void replaceSiblingList(int[] path, List<DocumentBlock> nextSiblings) {
        if (path.length == 1) {
            doc = doc.withBlocks(nextSiblings);
            docChanged = true;
            return;
        }
        if (path.length >= 4) {
            int[] maybeTable = Arrays.copyOf(path, path.length - 3);
            if (isTablePath(maybeTable)) {
                var table = (DocumentBlock.TableBlock) doc.blockAt(maybeTable);
                int rIdx = path[path.length - 3];
                int cIdx = path[path.length - 2];
                var row = table.rows().get(rIdx);
                var cell = row.cells().get(cIdx);
                var nextCells = new ArrayList<>(row.cells());
                nextCells.set(cIdx, cell.withBlocks(nextSiblings));
                var nextRows = new ArrayList<>(table.rows());
                nextRows.set(rIdx, row.withCells(nextCells));
                replaceBlockAt(maybeTable, table.withRows(nextRows));
                return;
            }
        }
        int[] quotePath = Arrays.copyOf(path, path.length - 1);
        var quote = (DocumentBlock.BlockquoteBlock) doc.blockAt(quotePath);
        replaceBlockAt(quotePath, quote.withChildren(nextSiblings));
    }

    /// Checks whether {@code path} addresses an existing {@link DocumentBlock.TableBlock}.
    private boolean isTablePath(int[] path) {
        if (path.length == 0) return false;
        try {
            return doc.blockAt(path) instanceof DocumentBlock.TableBlock;
        } catch (IndexOutOfBoundsException | IllegalArgumentException _) {
            return false;
        }
    }

    /// Resolved table path + row + cell index enclosing the current caret.
    private record TableCellLoc(int[] tablePath, int row, int col) {}

    /// Finds the innermost table cell enclosing the caret, or {@code null} if outside tables.
    private @Nullable TableCellLoc activeTableCellLocation() {
        int[] path = sel.focus().blockPath();
        for (int len = path.length - 3; len >= 1; len--) {
            int[] candidate = Arrays.copyOf(path, len);
            if (isTablePath(candidate)) {
                return new TableCellLoc(candidate, path[len], path[len + 1]);
            }
        }
        return null;
    }

    /// Returns {@code true} when both paths address direct siblings in the same container list.
    private static boolean sameParent(int[] a, int[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length - 1; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    /// Computes previous word boundary inside {@code text}.
    static int previousWordBoundary(String text, int offset) {
        int p = Math.clamp(offset, 0, text.length());
        while (p > 0 && Character.isWhitespace(Character.codePointBefore(text, p))) {
            p -= Character.charCount(Character.codePointBefore(text, p));
        }
        if (p == 0) return 0;
        boolean word = isWordChar(Character.codePointBefore(text, p));
        while (p > 0) {
            int cp = Character.codePointBefore(text, p);
            if (isWordChar(cp) != word || Character.isWhitespace(cp)) break;
            p -= Character.charCount(cp);
        }
        return p;
    }

    /// Computes next word boundary inside {@code text}.
    static int nextWordBoundary(String text, int offset) {
        int p = Math.clamp(offset, 0, text.length());
        while (p < text.length() && Character.isWhitespace(Character.codePointAt(text, p))) {
            p += Character.charCount(Character.codePointAt(text, p));
        }
        if (p >= text.length()) return text.length();
        boolean word = isWordChar(Character.codePointAt(text, p));
        while (p < text.length()) {
            int cp = Character.codePointAt(text, p);
            if (isWordChar(cp) != word || Character.isWhitespace(cp)) break;
            p += Character.charCount(cp);
        }
        return p;
    }

    /// Classifies code points belonging to word tokens (Unicode letters, digits, underscore).
    static boolean isWordChar(int codePoint) {
        return Character.isLetterOrDigit(codePoint) || codePoint == '_';
    }
}
