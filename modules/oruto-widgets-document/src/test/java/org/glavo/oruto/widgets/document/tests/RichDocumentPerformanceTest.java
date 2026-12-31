package org.glavo.oruto.widgets.document.tests;

import java.util.ArrayList;
import java.util.Locale;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentPosition;
import org.glavo.oruto.widgets.document.DocumentSelection;
import org.glavo.oruto.widgets.document.RichDocument;
import org.glavo.oruto.widgets.document.RichDocumentEditor;
import org.glavo.oruto.widgets.document.RichDocumentEditorController;
import org.glavo.oruto.widgets.document.RichDocumentEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Large-document incremental shaping cache and Fenwick viewport culling tests.
@NotNullByDefault
final class RichDocumentPerformanceTest {
    /// Verifies editing one paragraph in a 500-paragraph document reshapes only that block and paints only viewport blocks.
    @Test void fiveHundredParagraphDocumentCachesUntouchedBlocksAndCullsOffscreen() {
        var blocks = new ArrayList<DocumentBlock>(500);
        for (int i = 0; i < 500; i++) {
            blocks.add(DocumentBlock.ParagraphBlock.ofText("Paragraph " + i + " — lorem ipsum dolor sit amet."));
        }
        var doc = new RichDocument(0L, "Perf", blocks);
        var controller = new RichDocumentEditorController(doc);
        try (var platform = HeadlessTestPlatform.create(new Size(800f, 600f), 1f, Color.WHITE)) {
            var widget = (RichDocumentEditorWidget) RichDocumentEditor.of(controller).materialize();
            var env = Themes.light().environment()
                    .with(TextWidget.FONTS, DocumentTestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH);
            platform.mount(widget, env);
            platform.commit();
            platform.renderFrame();

            assertTrue(widget.lastPaintedRootBlockCount() < 40,
                    "Expected viewport culling to paint < 40 blocks, got " + widget.lastPaintedRootBlockCount());

            // Edit paragraph #250 and confirm nearly every sibling block is a layout cache hit.
            controller.session().setSelection(DocumentSelection.collapsed(DocumentPosition.topLevel(250, 5)));
            controller.session().insertText("!");
            platform.commit();

            assertTrue(widget.lastLayoutCacheHits() >= 498,
                    "Expected >= 498 cache hits out of 500 blocks, got " + widget.lastLayoutCacheHits());
            assertTrue(widget.lastLayoutShapedCount() <= 2,
                    "Expected <= 2 reshaped blocks, got " + widget.lastLayoutShapedCount());
        }
    }
}
