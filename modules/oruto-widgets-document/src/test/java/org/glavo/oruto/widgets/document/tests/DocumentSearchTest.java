package org.glavo.oruto.widgets.document.tests;

import java.util.List;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.DocumentSearch;
import org.glavo.oruto.widgets.document.DocumentSession;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.ParagraphStyle;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests for cross-block literal, whole-word, and regex search/replace.
@NotNullByDefault
final class DocumentSearchTest {
    /// Verifies search spans paragraphs and table cells and honors case, whole-word, and regex flags.
    @Test void searchModesAcrossParagraphsAndTables() {
        var bold = TextMarkStyle.DEFAULT.withBold(true);
        var p = new DocumentBlock.ParagraphBlock(DocumentNodeId.next(),
                List.of(new InlineNode.TextRun("Cat catalog CAT", bold)), ParagraphStyle.DEFAULT);
        var table = DocumentBlock.TableBlock.createEmpty(1, 2, false);
        var cell0 = table.rows().getFirst().cells().get(0)
                .withBlocks(List.of(DocumentBlock.ParagraphBlock.ofText("cat inside cell")));
        var updatedTable = table.withRows(List.of(
                table.rows().getFirst().withCells(List.of(cell0, table.rows().getFirst().cells().get(1)))));
        var doc = RichDocument.of(p, updatedTable);

        assertEquals(4, DocumentSearch.findAll(doc, "cat", DocumentSearch.SearchOptions.DEFAULT).size());
        assertEquals(1, DocumentSearch.findAll(doc, "CAT",
                new DocumentSearch.SearchOptions(true, false, false)).size());
        assertEquals(3, DocumentSearch.findAll(doc, "cat",
                new DocumentSearch.SearchOptions(false, true, false)).size());
        assertEquals(4, DocumentSearch.findAll(doc, "c[a-z]+t",
                new DocumentSearch.SearchOptions(false, false, true)).size());
        assertEquals(1, DocumentSearch.findAll(doc, "c\\w{5}g",
                new DocumentSearch.SearchOptions(false, false, true)).size());
    }

    /// Verifies replaceAll executes as a single atomic UndoStack macro preserving inline marks.
    @Test void replaceAllIsSingleUndoStepAndPreservesMarks() {
        var bold = TextMarkStyle.DEFAULT.withBold(true);
        var doc = RichDocument.of(
                new DocumentBlock.ParagraphBlock(DocumentNodeId.next(),
                        List.of(new InlineNode.TextRun("foo bar foo", bold)), ParagraphStyle.DEFAULT),
                DocumentBlock.ParagraphBlock.ofText("another foo"));
        var session = new DocumentSession(doc);
        int replaced = DocumentSearch.replaceAll(session, "foo", "baz", DocumentSearch.SearchOptions.DEFAULT);
        assertEquals(3, replaced);
        assertEquals("baz bar baz\nanother baz", session.document().peek().toPlainText());

        var firstPara = (DocumentBlock.ParagraphBlock) session.document().peek().blocks().getFirst();
        assertTrue(((InlineNode.TextRun) firstPara.inlines().getFirst()).marks().bold());

        assertEquals(1, session.undoStack().count());
        assertTrue(session.undoStack().undo());
        assertEquals("foo bar foo\nanother foo", session.document().peek().toPlainText());
    }
}
