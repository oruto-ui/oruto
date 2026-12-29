package org.glavo.oruto.widgets.editor.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.widgets.editor.LineColumn;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import java.util.Random;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks persistent editing independently of rendering.
@NotNullByDefault
final class PieceTableDocumentTest {
    /// CRLF can be formed by inserting a separate piece.
    @Test void lineIndex() {
        var doc = new PieceTableDocument("abc\ndef");
        var original = doc.snapshot();
        doc.insert(3, "\r");
        doc.delete(1, 2);
        var current = doc.insert(5, "\nx\n");
        assertEquals("ac\r\nd\nx\nef", current.fullText());
        assertEquals(4, current.lineCount());
        assertEquals(2, current.lineEndOffset(0));
        assertEquals(4, current.lineStartOffset(1));
        assertEquals(new LineColumn(0, 2), current.offsetToLineColumn(3));
        assertEquals(new LineColumn(3, 1), current.offsetToLineColumn(9));
        assertEquals(9, current.lineColumnToOffset(3, 1));
        assertEquals(4, current.nextGraphemeOffset(2));
        assertEquals("abc\ndef", original.fullText());
        assertEquals(0, original.editRevision());
        assertThrows(IndexOutOfBoundsException.class, () -> doc.delete(0, 99));
        assertSame(current, doc.snapshot());
    }

    /// Regional indicators, surrogate pairs and ZWJ sequences cross chunk boundaries.
    @Test void clusters() {
        var doc = new PieceTableDocument();
        for (var cluster : new String[]{"\uD83C\uDDE8\uD83C\uDDF3", "\uD83D\uDC69\u200D\uD83D\uDCBB", "a\u0301"}) {
            int start = doc.snapshot().length();
            for (char unit : cluster.toCharArray()) doc.insert(doc.snapshot().length(), String.valueOf(unit));
            var snapshot = doc.snapshot();
            assertEquals(snapshot.length(), snapshot.nextGraphemeOffset(start));
            assertEquals(start, snapshot.previousGraphemeOffset(snapshot.length()));
        }
    }

    /// Composition and cancellation never displace the redo branch.
    @Test void history() {
        var doc = new PieceTableDocument("hello");
        var base = doc.snapshot();
        doc.updatePreedit(5, 5, "nihao");
        doc.updatePreedit(5, 5, "\u4f60\u597d");
        assertSame(base, doc.snapshot());
        doc.applyCommittedEdit(5, 5, doc.preeditText(), 5, 2, 7, 7);
        assertFalse(doc.hasPreedit());
        var undo = doc.undo();
        assertNotNull(undo);
        assertEquals(5, undo.selectionStartUtf16());
        assertEquals(2, undo.selectionEndUtf16());
        assertEquals("hello", undo.snapshot().fullText());
        doc.updatePreedit(2, 5, "x");
        doc.clearPreedit();
        var redo = doc.redo();
        assertNotNull(redo);
        assertEquals(3, redo.snapshot().editRevision());
        assertEquals("hello\u4f60\u597d", redo.snapshot().fullText());
        doc.undo();
        doc.insert(0, "!");
        assertNull(doc.redo());
    }

    /// Differential check across skewed appends, middle splits and deletion.
    @Test void manyPieces() {
        var random = new Random(113);
        var expected = new StringBuilder();
        var doc = new PieceTableDocument();
        for (int i = 0; i < 5000; i++) {
            int a = i < 2000 ? expected.length() : random.nextInt(expected.length() + 1);
            int b = Math.min(expected.length(), a + random.nextInt(4));
            String text = switch (random.nextInt(4)) {
                case 0 -> "\n";
                case 1 -> "abc";
                case 2 -> "";
                default -> "xy";
            };
            expected.replace(a, b, text);
            var snapshot = doc.replace(a, b, text);
            if (i % 100 != 0) continue;
            assertEquals(expected.toString(), snapshot.fullText());
            var lines = expected.toString().split("\n", -1);
            assertEquals(lines.length, snapshot.lineCount());
            for (int j = 0; j < lines.length; j++) assertEquals(lines[j], snapshot.lineText(j));
        }
    }
}
