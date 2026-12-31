package org.glavo.oruto.widgets.document.tests;

import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentPosition;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.FormattingToolbar;
import org.glavo.oruto.widgets.document.InlineNode;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.TextMarkStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests lazy multi-format clipboard I/O and reactive {@link FormattingToolbar} integration.
@NotNullByDefault
final class RichDocumentClipboardAndToolbarTest {
    /// Simple in-memory clipboard retaining lazy providers until read.
    private static final class MemoryClipboard implements ClipboardCapability {
        /// Latest written transfer snapshot.
        private DataTransfer current = DataTransfer.empty();

        @Override public void write(DataTransfer transfer) { this.current = transfer; }
        @Override public java.util.concurrent.CompletableFuture<DataTransfer> readAsync() {
            return java.util.concurrent.CompletableFuture.completedFuture(current);
        }
        @Override public boolean hasFormat(String mimeType) { return current.hasMime(mimeType); }
    }

    /// Verifies copy emits lazy TEXT_HTML + TEXT_PLAIN and rich vs plain paste behave accurately.
    @Test void lazyMultiFormatCopyAndRichVsPlainPaste() {
        var clipboard = new MemoryClipboard();
        var controller = new RichDocumentEditorController(RichDocument.empty());
        controller.session().apply(tx -> tx.insertText("plain ").applyMark(
                _ -> TextMarkStyle.DEFAULT.withBold(true).withLinkHref("https://oruto.dev")).insertText("Oruto"));

        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH)
                    .with(Environment.CLIPBOARD, clipboard);
            platform.mount(RichDocumentEditor.of(controller).materialize(), env);
            platform.commit();

            // Select "Oruto" and copy lazily.
            controller.session().setSelection(DocumentSelection.range(
                    DocumentPosition.topLevel(0, 6), DocumentPosition.topLevel(0, 11)));
            assertTrue(controller.copy());
            assertTrue(clipboard.current.hasMime(DataTransfer.TEXT_HTML));
            assertTrue(clipboard.current.hasMime(DataTransfer.TEXT_PLAIN));
            assertTrue(clipboard.current.isLazy(DataTransfer.TEXT_HTML));
            assertTrue(clipboard.current.isLazy(DataTransfer.TEXT_PLAIN));

            // Rich paste preserves bold + link mark.
            controller.session().setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(0, 0)));
            assertTrue(controller.paste(false));
            var para = (DocumentBlock.ParagraphBlock) controller.document().peek().blocks().getFirst();
            var pastedRun = (InlineNode.TextRun) para.inlines().getFirst();
            assertEquals("Oruto", pastedRun.text());
            assertTrue(pastedRun.marks().bold());
            assertEquals("https://oruto.dev", pastedRun.marks().linkHref());

            // Plain paste strips marks cleanly.
            controller.session().setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(0, 0)));
            assertTrue(controller.paste(true));
            var afterPlain = (DocumentBlock.ParagraphBlock) controller.document().peek().blocks().getFirst();
            var plainRun = (InlineNode.TextRun) afterPlain.inlines().getFirst();
            assertFalse(plainRun.marks().bold());
            assertNull(plainRun.marks().linkHref());
        }
    }

    /// Verifies clicking FormattingToolbar Bold updates selection marks and returns focus to the editor.
    @Test void formattingToolbarUpdatesMarksAndRestoresFocus() {
        var controller = new RichDocumentEditorController(RichDocument.ofPlainText("Toolbar test"));
        try (var platform = HeadlessTestPlatform.create(new Size(900f, 600f), 1f, Color.WHITE)) {
            var root = Flex.block(
                    FormattingToolbar.of(controller),
                    Flex.grow(1f, RichDocumentEditor.of(controller)))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .materialize();
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            platform.mount(root, env);
            platform.commit();

            controller.selectAll();
            platform.click(platform.requireByTestTag("doc.toolbar.bold"));
            platform.commit();

            var para = (DocumentBlock.ParagraphBlock) controller.document().peek().blocks().getFirst();
            assertTrue(((InlineNode.TextRun) para.inlines().getFirst()).marks().bold());
            var focused = platform.runtime().focusManager().currentFocus();
            assertNotNull(focused);
            assertEquals(SemanticRole.TEXT_FIELD, focused.widget().semanticRole());
        }
    }
}
