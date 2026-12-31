package org.glavo.oruto.widgets.document.tests;

import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.RichDocumentEditorWidget;
import org.glavo.oruto.widgets.document.TableCellRange;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless tests for interactive table navigation, auto-row creation, column resizing, and cell merging.
@NotNullByDefault
final class RichDocumentTableEditingTest {
    /// Verifies Tab steps through cells and auto-appends a row at the final cell, plus column resize and merge.
    @Test void tabNavigationAutoAppendResizeAndMergeCells() {
        var controller = new RichDocumentEditorController(RichDocument.empty());
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            platform.mount(widget, env);
            platform.commit();
            widget.requestFocus();
            platform.commit();

            controller.insertTable(2, 2);
            platform.commit();
            platform.pressKey(PhysicalKey.A, 0, "A");
            platform.pressKey(PhysicalKey.TAB, 0, null);
            platform.pressKey(PhysicalKey.B, 0, "B");
            platform.pressKey(PhysicalKey.TAB, 0, null);
            platform.pressKey(PhysicalKey.C, 0, "C");
            platform.pressKey(PhysicalKey.TAB, 0, null);
            platform.pressKey(PhysicalKey.D, 0, "D");
            // Tabbing from last cell (1,1) appends row 2 and moves caret to (2,0).
            platform.pressKey(PhysicalKey.TAB, 0, null);
            platform.commit();

            var table = (DocumentBlock.TableBlock) controller.document().peek().blocks().getFirst();
            assertEquals(3, table.rows().size());
            assertEquals(2, controller.selection().peek().focus().blockPath()[1]);
            assertEquals(0, controller.selection().peek().focus().blockPath()[2]);

            // Drag the middle vertical divider rightwards to resize columnWeights.
            float dividerX = 400f;
            var initialWeights = table.columnWeights();
            platform.drag(dividerX, 50f, dividerX + 80f, 50f, 4, PointerKind.MOUSE);
            platform.commit();
            var resized = (DocumentBlock.TableBlock) controller.document().peek().blocks().getFirst();
            assertTrue(resized.columnWeights().get(0) > initialWeights.get(0));
            assertTrue(resized.columnWeights().get(1) < initialWeights.get(1));

            // Single-step undo restores original column weights.
            assertTrue(controller.undoStack().undo());
            var restored = (DocumentBlock.TableBlock) controller.document().peek().blocks().getFirst();
            assertEquals(initialWeights, restored.columnWeights());

            // Multi-cell range merge + rasterize via CPURenderer.
            var range = new TableCellRange(new int[]{0}, 0, 0, 0, 1);
            controller.session().setSelection(DocumentSelection.cells(range));
            controller.session().apply(tx -> tx.mergeCells(range));
            platform.commit();
            var merged = (DocumentBlock.TableBlock) controller.document().peek().blocks().getFirst();
            assertEquals(2, merged.rows().get(0).cells().get(0).colSpan());
            platform.renderFrame();
        }
    }
}
