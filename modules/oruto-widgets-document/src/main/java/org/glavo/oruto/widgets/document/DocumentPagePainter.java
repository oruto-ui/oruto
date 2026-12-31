package org.glavo.oruto.widgets.document;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared WYSIWYG vector page painter rendering a single {@link DocumentPage} onto any {@link Canvas}.
///
/// Used identically by {@link RichDocumentEditorWidget} in {@link RichDocumentViewMode#PAGINATED} mode
/// and by {@link DocumentPDFExporter} for exact screen-to-PDF parity.
@NotNullByDefault
final class DocumentPagePainter {
    /// Utility container only.
    private DocumentPagePainter() {}

    /// Paints a page with static print options (no interactive selection or caret).
    static void paint(DocumentPage page, PageSetup setup, Canvas canvas, Theme theme) {
        paint(page, setup, canvas, theme, DocumentBlockPainter.PaintOptions.STATIC);
    }

    /// Paints a page (paper fill, optional column rules, headers, body fragments, footers) at origin {@code (0, 0)}.
    static void paint(
            DocumentPage page, PageSetup setup, Canvas canvas, Theme theme,
            DocumentBlockPainter.PaintOptions options
    ) {
        var paperRect = new Rect(0f, 0f, page.logicalSize().width(), page.logicalSize().height());
        canvas.fillRect(paperRect, Brush.solid(setup.paperColor()));

        // Optional inter-column hairline rules.
        if (setup.columnCount() > 1 && setup.columnRule()) {
            var body = setup.bodyRectPx(page.pageIndex());
            for (int c = 1; c < setup.columnCount(); c++) {
                var col = setup.columnRectPx(body, c);
                float ruleX = col.x() - setup.columnGap() * 0.5f;
                canvas.fillRect(new Rect(ruleX, body.y(), 0.75f, body.height()),
                        Brush.solid(theme.palette().borderSubtle()));
            }
        }

        // Optional header/footer divider rules.
        boolean suppressHF = setup.differentFirstPage() && page.pageIndex() == 0;
        if (!suppressHF && setup.header() != null && setup.header().showRule()) {
            float ry = page.contentRect().y() + setup.header().reservedHeight() - 4f;
            canvas.fillRect(new Rect(page.contentRect().x(), ry, page.contentRect().width(), 0.75f),
                    Brush.solid(theme.palette().borderSubtle()));
        }
        if (!suppressHF && setup.footer() != null && setup.footer().showRule()) {
            float ry = page.contentRect().maxY() - setup.footer().reservedHeight() + 2f;
            canvas.fillRect(new Rect(page.contentRect().x(), ry, page.contentRect().width(), 0.75f),
                    Brush.solid(theme.palette().borderSubtle()));
        }

        for (var frag : page.headerFragments()) {
            paintFragment(frag, canvas, theme, DocumentBlockPainter.PaintOptions.STATIC);
        }
        for (var frag : page.bodyFragments()) {
            paintFragment(frag, canvas, theme, options);
        }
        for (var frag : page.footerFragments()) {
            paintFragment(frag, canvas, theme, DocumentBlockPainter.PaintOptions.STATIC);
        }
    }

    /// Paints a single {@link PageFragment} at its page-local {@link PageFragment#bounds()}.
    static void paintFragment(
            PageFragment frag, Canvas canvas, Theme theme, DocumentBlockPainter.PaintOptions options
    ) {
        var r = frag.bounds();
        switch (frag) {
            case PageFragment.TextFragment tf -> DocumentBlockPainter.paintTextBlock(
                    tf.source(), canvas, r.x(), r.y(),
                    tf.firstLine(), tf.endLine(), tf.firstFragment(), theme, options);
            case PageFragment.CodeFragment cf -> DocumentBlockPainter.paintCodeBlock(
                    cf.source(), canvas, r.x(), r.y(),
                    cf.firstLine(), cf.endLine(), true, theme, options);
            case PageFragment.TableFragment tb -> DocumentBlockPainter.paintTableSlice(
                    tb.source(), canvas, r.x(), r.y(),
                    tb.firstRow(), tb.endRow(), tb.repeatHeaderRow(), theme, options);
            case PageFragment.BlockquoteFragment qf -> {
                canvas.fillRect(new Rect(r.x() + 2f, r.y() + 2f, 3f, Math.max(8f, r.height() - 4f)),
                        Brush.solid(theme.palette().accent()));
                for (var child : qf.children()) {
                    paintFragment(child, canvas, theme, options);
                }
            }
            case PageFragment.ImageFragment im -> DocumentBlockPainter.paintImageBlock(
                    im.source(), canvas, r.x(), r.y(), theme);
            case PageFragment.RuleFragment rf -> {
                if (rf.bounds().height() > 0f) {
                    float midY = r.y() + r.height() * 0.5f;
                    canvas.fillRect(new Rect(r.x(), midY, r.width(), 1f),
                            Brush.solid(theme.palette().border()));
                }
            }
        }
    }
}
