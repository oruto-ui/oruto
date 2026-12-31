package org.glavo.oruto.widgets.document.tests;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.print.PDFExternalSurfaceResolver;
import org.glavo.oruto.print.PDFImageResolver;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.print.PageMargins;
import org.glavo.oruto.print.PageSize;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.document.DocumentBlock;
import org.glavo.oruto.widgets.document.DocumentNodeId;
import org.glavo.oruto.widgets.document.DocumentPDFExporter;
import org.glavo.oruto.widgets.document.DocumentPaginator;
import org.glavo.oruto.widgets.document.HeaderFooter;
import org.glavo.oruto.widgets.document.PageSetup;
import org.glavo.oruto.widgets.document.RichDocument;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verification tests for lossless semantic vector PDF export via {@link DocumentPDFExporter}.
@NotNullByDefault
final class DocumentPDFExporterTest {
    /// Exports a multi-page document with heading, repeating-header table, and page-number footers to PDF 1.7 bytes.
    @Test void exportsValidMultiPageVectorPDFMatchingPageCount() {
        var rows = new ArrayList<DocumentBlock.TableRowNode>(36);
        for (int r = 0; r < 36; r++) {
            rows.add(new DocumentBlock.TableRowNode(DocumentNodeId.next(), r == 0, List.of(
                    new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                            List.of(DocumentBlock.ParagraphBlock.ofText("Item " + r)),
                            null, DocumentBlock.CellVerticalAlign.TOP),
                    new DocumentBlock.TableCellNode(DocumentNodeId.next(), 1, 1,
                            List.of(DocumentBlock.ParagraphBlock.ofText("Metric " + (r * 10))),
                            null, DocumentBlock.CellVerticalAlign.TOP))));
        }
        var doc = new RichDocument(0L, "Export Report", List.of(
                DocumentBlock.HeadingBlock.ofText(1, "Quarterly Summary"),
                DocumentBlock.ParagraphBlock.ofText("Semantic vector output with crisp TrueType glyphs."),
                new DocumentBlock.TableBlock(DocumentNodeId.next(), rows, List.of(1f, 1f), true, 1f, null)));

        var setup = PageSetup.DEFAULT
                .withPageSize(PageSize.A4)
                .withMargins(PageMargins.all(54f))
                .withHeaderFooter(
                        HeaderFooter.ofText("Report Header", TextAlign.START, true),
                        HeaderFooter.pageNumberFooter(),
                        false);
        var env = Themes.light().environment()
                .with(TextWidget.FONTS, DocumentTestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);
        var theme = Themes.light();
        var paginated = DocumentPaginator.paginate(doc, setup, theme, env);
        assertTrue(paginated.pageCount() >= 2);

        var pdf = DocumentPDFExporter.export(doc, setup, theme, env);
        var resources = new PDFResources(
                id -> id.equals(DocumentTestFonts.resourceId()) ? DocumentTestFonts.face() : null,
                PDFImageResolver.EMPTY,
                PDFExternalSurfaceResolver.EMPTY);
        byte[] bytes = pdf.toByteArray(resources);
        String ascii = new String(bytes, StandardCharsets.ISO_8859_1);
        assertTrue(ascii.startsWith("%PDF-1.7"), "Expected PDF 1.7 header");
        assertTrue(ascii.contains("/Count " + paginated.pageCount()),
                "PDF page /Count must match PaginatedDocument.pageCount()");
        assertTrue(ascii.contains("/FontFile2") || ascii.contains("/BaseFont"),
                "Expected embedded vector font structures");
        assertTrue(ascii.contains("stream\n"), "Expected non-empty content streams");
    }
}
