package org.glavo.oruto.widgets.document.tests;

import java.util.List;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.DocumentPosition;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.DocumentSession;
import org.glavo.oruto.widgets.document.EditGranularity;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TableCellRange;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests covering AST normalization invariants, transactions, selection, tables, and UndoStack coalescing.
@NotNullByDefault
final class RichDocumentTransactionTest {
    /// Verifies empty runs are dropped and adjacent identical TextRuns coalesce automatically.
    @Test void normalizationDropsEmptyRunsAndMergesAdjacentMarks() {
        var bold = TextMarkStyle.DEFAULT.withBold(true);
        var normalized = InlineNode.normalize(List.of(
                new InlineNode.TextRun("", TextMarkStyle.DEFAULT),
                new InlineNode.TextRun("Hel", bold),
                new InlineNode.TextRun("", bold),
                new InlineNode.TextRun("lo", bold),
                new InlineNode.TextRun("!", TextMarkStyle.DEFAULT)));
        assertEquals(2, normalized.size());
        assertEquals(new InlineNode.TextRun("Hello", bold), normalized.get(0));
        assertEquals(new InlineNode.TextRun("!", TextMarkStyle.DEFAULT), normalized.get(1));

        // Empty block lists always fall back to a single empty paragraph.
        var emptyDoc = new RichDocument(0L, null, List.of());
        assertEquals(1, emptyDoc.blocks().size());
        assertInstanceOf(DocumentBlock.ParagraphBlock.class, emptyDoc.blocks().getFirst());
    }

    /// Verifies unmodified blocks keep their exact DocumentNodeId across single-block edits.
    @Test void untouchedBlockNodeIdsArePreservedAcrossEdits() {
        var p0 = DocumentBlock.ParagraphBlock.ofText("Alpha");
        var p1 = DocumentBlock.ParagraphBlock.ofText("Beta");
        var p2 = DocumentBlock.ParagraphBlock.ofText("Gamma");
        var session = new DocumentSession(RichDocument.of(p0, p1, p2));

        session.setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(1, 4)));
        session.insertText("!");

        var doc = session.document().peek();
        assertEquals(p0.id(), doc.blocks().get(0).id());
        assertEquals(p1.id(), doc.blocks().get(1).id());
        assertEquals(p2.id(), doc.blocks().get(2).id());
        assertEquals("Alpha\nBeta!\nGamma", doc.toPlainText());
    }

    /// Verifies stored marks apply to subsequent typed text and clear upon caret jump.
    @Test void storedMarksApplyOnTypingAndClearOnCaretMove() {
        var session = new DocumentSession(RichDocument.empty());
        session.toggleBold();
        assertTrue(session.activeMarks().peek().bold());
        session.insertText("hi");

        var para = (DocumentBlock.ParagraphBlock) session.document().peek().blocks().getFirst();
        assertEquals(1, para.inlines().size());
        var run = (InlineNode.TextRun) para.inlines().getFirst();
        assertEquals("hi", run.text());
        assertTrue(run.marks().bold());

        session.setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(0, 0)));
        assertNull(session.selection().peek().storedMarks());
    }

    /// Verifies cross-block deletion merges the start and end blocks while preserving AST invariants.
    @Test void crossBlockDeletionMergesParagraphAndHeading() {
        var p = DocumentBlock.ParagraphBlock.ofText("Hello ");
        var h = DocumentBlock.HeadingBlock.ofText(2, "World!");
        var session = new DocumentSession(RichDocument.of(p, h));

        session.setSelection(DocumentSelection.range(
                DocumentPosition.topLevel(0, 3),
                DocumentPosition.topLevel(1, 3)));
        session.deleteSelection();

        var doc = session.document().peek();
        assertEquals(1, doc.blocks().size());
        assertEquals("Helld!", doc.toPlainText());
    }

    /// Verifies heading end split yields a paragraph and empty list item Enter outdents then unwraps.
    @Test void blockSplittingRulesForHeadingAndList() {
        var h = DocumentBlock.HeadingBlock.ofText(1, "Title");
        var session = new DocumentSession(RichDocument.of(h));
        session.setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(0, 5)));
        session.splitBlock();
        assertEquals(2, session.document().peek().blocks().size());
        assertInstanceOf(DocumentBlock.HeadingBlock.class, session.document().peek().blocks().get(0));
        assertInstanceOf(DocumentBlock.ParagraphBlock.class, session.document().peek().blocks().get(1));

        var listSession = new DocumentSession(RichDocument.of(
                DocumentBlock.ListItemBlock.ofText(DocumentBlock.ListKind.BULLET, 1, false, "")));
        listSession.splitBlock();
        var afterFirst = (DocumentBlock.ListItemBlock) listSession.document().peek().blocks().getFirst();
        assertEquals(0, afterFirst.indentLevel());
        listSession.splitBlock();
        assertInstanceOf(DocumentBlock.ParagraphBlock.class, listSession.document().peek().blocks().getFirst());
    }

    /// Verifies table editing, row/column insertion, cell merge/split, and full undo/redo equality.
    @Test void tableOperationsAndUndoRedoRoundTrip() {
        var session = new DocumentSession(RichDocument.empty());
        session.insertTable(3, 3);
        var afterInsert = session.document().peek();
        assertInstanceOf(DocumentBlock.TableBlock.class, afterInsert.blocks().getFirst());

        // Type into (0, 0).
        session.insertText("Header");
        // Insert row below and column right.
        session.apply(tx -> tx.insertRow(false));
        session.apply(tx -> tx.insertColumn(false));
        var expanded = (DocumentBlock.TableBlock) session.document().peek().blocks().getFirst();
        assertEquals(4, expanded.rows().size());
        assertEquals(4, expanded.columnCount());

        // Merge 2x2 cells in rows 1..2, cols 0..1.
        var snapshotBeforeMerge = session.document().peek();
        var range = new TableCellRange(new int[]{0}, 1, 0, 2, 1);
        session.apply(tx -> tx.mergeCells(range));
        var merged = (DocumentBlock.TableBlock) session.document().peek().blocks().getFirst();
        var spanCell = merged.rows().get(1).cells().get(0);
        assertEquals(2, spanCell.colSpan());
        assertEquals(2, spanCell.rowSpan());

        // Undo merge restores exact pre-merge AST.
        assertTrue(session.undoStack().undo());
        assertEquals(snapshotBeforeMerge.blocks(), session.document().peek().blocks());

        // Redo reapplies merge cleanly.
        assertTrue(session.undoStack().redo());
        var reMerged = (DocumentBlock.TableBlock) session.document().peek().blocks().getFirst();
        assertEquals(2, reMerged.rows().get(1).cells().get(0).colSpan());

        // Split restores 1x1 cells.
        session.apply(tx -> tx.splitCell(new int[]{0}, 1, 0));
        var split = (DocumentBlock.TableBlock) session.document().peek().blocks().getFirst();
        assertEquals(1, split.rows().get(1).cells().get(0).colSpan());
        assertEquals(1, split.rows().get(1).cells().get(0).rowSpan());
    }

    /// Verifies consecutive single-character typing coalesces into one undo step and respects markSaved().
    @Test void typingCoalescingAndDirtyCheckpoint() {
        var session = new DocumentSession(RichDocument.empty());
        assertFalse(session.isDirty());
        session.insertText("a");
        session.insertText("b");
        session.insertText("c");
        assertEquals(1, session.undoStack().count());
        assertTrue(session.isDirty());

        session.markSaved();
        assertFalse(session.isDirty());

        // Typing after markSaved() must NOT merge across the clean checkpoint.
        session.insertText("d");
        assertEquals(2, session.undoStack().count());
        assertTrue(session.isDirty());

        assertTrue(session.undoStack().undo());
        assertEquals("abc", session.document().peek().toPlainText());
        assertFalse(session.isDirty());

        // Backward deletion removes one grapheme cluster at a time.
        session.deleteBackward(EditGranularity.GRAPHEME);
        assertEquals("ab", session.document().peek().toPlainText());
    }

    /// Verifies nested blockquote empty-trailing-paragraph Enter escapes back to top level.
    @Test void enterOnTrailingEmptyBlockquoteParagraphExitsQuote() {
        var quote = new DocumentBlock.BlockquoteBlock(
                DocumentNodeId.next(),
                List.of(DocumentBlock.ParagraphBlock.ofText("Quote"), DocumentBlock.ParagraphBlock.empty()),
                ParagraphStyle.DEFAULT);
        var session = new DocumentSession(RichDocument.of(quote));
        session.setSelection(DocumentSelection.collapsed(new DocumentPosition(new int[]{0, 1}, 0)));
        session.splitBlock();

        var doc = session.document().peek();
        assertEquals(2, doc.blocks().size());
        assertInstanceOf(DocumentBlock.BlockquoteBlock.class, doc.blocks().get(0));
        assertInstanceOf(DocumentBlock.ParagraphBlock.class, doc.blocks().get(1));
        assertEquals(new DocumentPosition(new int[]{1}, 0), session.selection().peek().focus());
    }
}
