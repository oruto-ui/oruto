package org.glavo.oruto.widgets.document.tests;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.ime.IMECompositionClause;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.RichDocumentEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// End-to-end headless interaction tests for typing, formatting, selection, IME composition, and caret blinking.
@NotNullByDefault
final class RichDocumentEditorInteractionTest {
    /// Builds a headless environment with registered test fonts and active theme.
    private static Environment testEnv(HeadlessTestPlatform platform) {
        return Themes.light().environment()
                .with(TextWidget.FONTS, DocumentTestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.INTERACTION_HINTS,
                        InteractionHints.DEFAULT.withCaretBlinkInterval(Duration.ofMillis(500)));
    }

    /// Verifies typing, Ctrl+B stored bold mark, Enter split, Ctrl+Z undo, and double-click word selection.
    @Test void typingFormattingSplitUndoAndWordSelection() {
        var controller = new RichDocumentEditorController(RichDocument.empty());
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            platform.mount(widget, testEnv(platform));
            platform.commit();
            widget.requestFocus();
            platform.commit();

            platform.pressKey(PhysicalKey.H, 0, "h");
            platform.pressKey(PhysicalKey.I, 0, "i");
            platform.pressKey(PhysicalKey.B, KeyEvent.CTRL, null);
            platform.pressKey(PhysicalKey.X, 0, "!");
            platform.pressKey(PhysicalKey.ENTER, 0, null);
            platform.pressKey(PhysicalKey.A, 0, "ok");

            var doc = controller.document().peek();
            assertEquals(2, doc.blocks().size());
            var p0 = (DocumentBlock.ParagraphBlock) doc.blocks().get(0);
            assertEquals("hi!", InlineNode.plainText(p0.inlines()));
            var bangRun = (InlineNode.TextRun) p0.inlines().get(1);
            assertTrue(bangRun.marks().bold());
            assertEquals("ok", ((DocumentBlock.ParagraphBlock) doc.blocks().get(1)).inlines().getFirst() instanceof InlineNode.TextRun r ? r.text() : "");

            // Undo typing on second paragraph.
            platform.pressKey(PhysicalKey.Z, KeyEvent.CTRL, null);
            assertEquals("hi!\n", controller.document().peek().toPlainText());

            // Double click first word area and drag across paragraphs to delete selection.
            platform.click(40f, 34f);
            platform.click(40f, 34f);
            platform.commit();
            assertFalse(controller.selection().peek().isCollapsed());

            platform.drag(36f, 34f, 60f, 80f, 4, PointerKind.MOUSE);
            platform.commit();
            assertFalse(controller.document().peek().blocks().isEmpty());
        }
    }

    /// Verifies IME preedit renders transiently without mutating RichDocument and commit inherits bold marks.
    @Test void imePreeditIsTransientAndCommitInheritsActiveMarks() {
        var controller = new RichDocumentEditorController(RichDocument.empty());
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            platform.mount(widget, testEnv(platform));
            platform.commit();
            widget.requestFocus();
            platform.commit();

            controller.session().toggleBold();
            widget.applyIMEEvent(new IMEEvent(
                    IMEEventKind.START_COMPOSITION, "nihao", -1, -1,
                    List.of(new IMECompositionClause(0, 5, true)), 5, 5));
            platform.commit();

            assertTrue(widget.hasPreedit());
            assertEquals("", controller.document().peek().toPlainText(),
                    "Active IME preedit must never mutate RichDocument");
            var anchor = widget.imeAnchor();
            assertTrue(anchor.caretLogical().width() > 0f && anchor.caretLogical().height() > 0f);
            platform.renderFrame();

            widget.applyIMEEvent(new IMEEvent(
                    IMEEventKind.COMMIT, "你好", -1, -1, List.of(), 2, 2));
            platform.commit();
            assertFalse(widget.hasPreedit());
            var p = (DocumentBlock.ParagraphBlock) controller.document().peek().blocks().getFirst();
            assertEquals("你好", InlineNode.plainText(p.inlines()));
            assertTrue(((InlineNode.TextRun) p.inlines().getFirst()).marks().bold());
        }
    }

    /// Verifies DeadlineScheduler-driven caret blinking honors blur and REDUCED_MOTION with zero idle tickers.
    @Test void caretBlinkUsesDeadlineSchedulerAndRespectsReducedMotion() {
        var controller = new RichDocumentEditorController(RichDocument.ofPlainText("Blink test"));
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            platform.mount(widget, testEnv(platform));
            platform.commit();
            assertEquals(0, platform.runtime().activeTickers());

            widget.requestFocus();
            platform.commit();
            assertTrue(widget.isCaretVisible());
            assertEquals(0, platform.runtime().activeTickers(), "Blink must use DeadlineScheduler, not FrameTicker");

            platform.advanceTime(Duration.ofMillis(510));
            platform.commit();
            assertFalse(widget.isCaretVisible());

            // Blur immediately stops blink cycle.
            widget.focusLost();
            platform.commit();
            assertEquals(0, platform.runtime().activeTickers());
        }

        // Under REDUCED_MOTION, caret remains solid with zero scheduled blink transitions.
        var reducedController = new RichDocumentEditorController(RichDocument.ofPlainText("Static caret"));
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(reducedController).materialize();
            platform.mount(widget, testEnv(platform).with(Environment.REDUCED_MOTION, true));
            platform.commit();
            widget.requestFocus();
            platform.commit();
            platform.advanceTime(Duration.ofMillis(1200));
            platform.commit();
            assertTrue(widget.isCaretVisible());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Disabling an enclosing ancestor blocks edits and semantic SET_TEXT without mutating isReadOnly().
    @Test void ancestorDisabledBlocksEditsAndSetText() {
        var controller = new RichDocumentEditorController(RichDocument.ofPlainText("Original"));
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            var wrapper = org.glavo.oruto.core.widgets.BoxWidget.create().child(widget);
            wrapper.disabled(true);
            platform.mount(wrapper, testEnv(platform));
            platform.commit();

            assertFalse(widget.isReadOnly());
            assertFalse(widget.acceptsEdits());
            var node = platform.runtime().semanticsBus().node(widget, null);
            assertNotNull(node);
            platform.performAction(node, org.glavo.oruto.core.semantics.SemanticAction.SET_TEXT, "Injected");
            assertEquals("Original", controller.document().peek().toPlainText());
        }
    }
}
