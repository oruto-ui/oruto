package org.glavo.oruto.widgets.document.tests;

import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentPosition;
import org.glavo.oruto.widgets.document.DocumentRuler;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.PageSetup;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.RichDocumentEditorWidget;
import org.glavo.oruto.widgets.document.RichDocumentViewMode;
import org.glavo.oruto.widgets.document.RulerUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless integration tests for Print-Layout paginated mode and draggable {@link DocumentRuler}.
@NotNullByDefault
final class PaginatedEditorAndRulerTest {
    /// Verifies multi-page Print Layout renders cleanly, supports cross-page Up navigation, and updates indents/tabs via ruler.
    @Test void paginatedModeCrossPageNavigationAndRulerHandles() {
        var doc = RichDocument.of(
                DocumentBlock.ParagraphBlock.ofText("First page text"),
                DocumentBlock.PageBreakBlock.create(),
                DocumentBlock.ParagraphBlock.ofText("Second page text"));
        var controller = new RichDocumentEditorController(doc);
        controller.pageSetup().set(PageSetup.DEFAULT);
        controller.viewMode().set(RichDocumentViewMode.PAGINATED);

        try (var platform = HeadlessTestPlatform.create(new Size(960f, 900f), 1f, Color.WHITE)) {
            var root = Flex.block(
                    DocumentRuler.of(controller).unit(RulerUnit.CENTIMETERS),
                    Flex.grow(1f, RichDocumentEditor.of(controller)))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .materialize();
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            platform.mount(root, env);
            platform.commit();

            assertEquals(2, controller.totalPageCount().peek());
            assertEquals(0, platform.runtime().activeTickers());
            platform.renderFrame();

            // Place caret on page 2 (block index 2) and press Up to cross back onto page 1 (block index 0).
            controller.session().setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(2, 0)));
            var editor = (RichDocumentEditorWidget) root.children().get(1);
            editor.requestFocus();
            platform.commit();
            controller.scrollToPage(1);
            platform.commit();
            platform.pressKey(PhysicalKey.UP, 0, null);
            assertEquals(0, controller.selection().peek().focus().rootIndex(),
                    "Pressing Up from top of page 2 must cross seamlessly onto page 1");

            // Drag the ruler first-line indent handle rightwards and verify active paragraph style updates & undoes.
            float pageW = PageSetup.DEFAULT.pageWidthPx();
            float trackStart = Math.max(0f, (960f - pageW) * 0.5f) + PageSetup.DEFAULT.marginLeftPx();
            platform.drag(trackStart, 6f, trackStart + 40f, 6f, 4, PointerKind.MOUSE);
            platform.commit();
            assertTrue(controller.activeParagraphStyle().peek().firstLineIndent() > 20f,
                    "Dragging first-line indent handle must update ParagraphStyle.firstLineIndent");
            assertTrue(controller.undoStack().undo());
            assertEquals(0f, controller.activeParagraphStyle().peek().firstLineIndent());

            // Click on the ruler track to add a custom TabStop.
            platform.click(trackStart + 120f, 14f);
            platform.commit();
            var stops = controller.activeParagraphStyle().peek().tabStops();
            assertNotNull(stops);
            assertFalse(stops.positions().isEmpty());
        }
    }

    /// Ruler and editor must resolve pointer hits in local coordinates when mounted below a 48dp toolbar offset.
    @Test void pointerCoordinatesWorkBelowToolbarOffset() {
        var doc = RichDocument.of(
                DocumentBlock.ParagraphBlock.ofText("Alpha line"),
                DocumentBlock.ParagraphBlock.ofText("Beta line"));
        var controller = new RichDocumentEditorController(doc);
        controller.pageSetup().set(PageSetup.DEFAULT);
        controller.viewMode().set(RichDocumentViewMode.PAGINATED);

        try (var platform = HeadlessTestPlatform.create(new Size(960f, 900f), 1f, Color.WHITE)) {
            var toolbar = org.glavo.oruto.core.widgets.Box.create().size(960f, 48f);
            var root = Flex.block(
                    toolbar,
                    DocumentRuler.of(controller).unit(RulerUnit.CENTIMETERS),
                    Flex.grow(1f, RichDocumentEditor.of(controller)))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .materialize();
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            platform.mount(root, env);
            platform.commit();

            float pageW = PageSetup.DEFAULT.pageWidthPx();
            float trackStart = Math.max(0f, (960f - pageW) * 0.5f) + PageSetup.DEFAULT.marginLeftPx();
            // Ruler starts at y = 48dp below the toolbar.
            platform.drag(trackStart, 48f + 6f, trackStart + 40f, 48f + 6f, 4, PointerKind.MOUSE);
            platform.commit();
            assertTrue(controller.activeParagraphStyle().peek().firstLineIndent() > 20f,
                    "Dragging ruler handle below a 48dp toolbar must update firstLineIndent");

            // Click on the editor below the toolbar + ruler.
            var editorBounds = root.children().get(2).layoutGeometry().logicalBounds();
            platform.click(trackStart + 10f, editorBounds.y() + PageSetup.DEFAULT.marginTopPx() + 8f);
            platform.commit();
            assertEquals(0, controller.selection().peek().focus().rootIndex(),
                    "Clicking first line of editor below a 48dp toolbar must hit block 0");
            assertTrue(controller.selection().peek().focus().inlineOffset() >= 0);

            // Disabled ruler must ignore pointer clicks.
            var ruler = root.children().get(1);
            int beforeTabs = controller.activeParagraphStyle().peek().tabStops() == null
                    ? 0 : controller.activeParagraphStyle().peek().tabStops().positions().size();
            ruler.disabled(true);
            platform.commit();
            platform.click(trackStart + 140f, 48f + 14f);
            platform.commit();
            int afterTabs = controller.activeParagraphStyle().peek().tabStops() == null
                    ? 0 : controller.activeParagraphStyle().peek().tabStops().positions().size();
            assertEquals(beforeTabs, afterTabs, "Disabled ruler must ignore pointer clicks");
        }
    }
}
