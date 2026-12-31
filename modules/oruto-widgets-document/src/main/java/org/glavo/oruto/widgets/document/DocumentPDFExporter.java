package org.glavo.oruto.widgets.document;

import java.util.Objects;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFExportOptions;
import org.glavo.oruto.print.PDFMetadata;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Lossless semantic vector PDF exporter rendering each {@link DocumentPage} directly into {@link PDFDocument}.
///
/// Reuses {@link DocumentPagePainter} identically to screen Print-Layout mode, emitting selectable
/// vector text, subsetted TrueType fonts, vector table rules, dynamic page numbers, and images
/// with zero mid-line cuts.
@NotNullByDefault
public final class DocumentPDFExporter {
    /// Utility container only.
    private DocumentPDFExporter() {}

    /// Paginates {@code document} and exports a multi-page vector {@link PDFDocument}.
    public static PDFDocument export(
            RichDocument document, PageSetup setup, Theme theme, Environment env) {
        Objects.requireNonNull(document, "document");
        var paginated = DocumentPaginator.paginate(document, setup, theme, env);
        var metadata = document.title() != null
                ? PDFMetadata.EMPTY.withTitle(document.title()).withCreator("Oruto Document")
                : PDFMetadata.EMPTY;
        return export(paginated, theme, metadata, PDFExportOptions.DEFAULT);
    }

    /// Exports an already-paginated {@link PaginatedDocument} with explicit metadata and compression options.
    public static PDFDocument export(
            PaginatedDocument paginated, Theme theme, PDFMetadata metadata, PDFExportOptions options) {
        Objects.requireNonNull(paginated, "paginated");
        Objects.requireNonNull(theme, "theme");
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(options, "options");
        var pdf = PDFDocument.create(metadata, options);
        var setup = paginated.setup();
        for (var page : paginated.pages()) {
            pdf.addPage(setup.pageSize(), setup.paperColor(),
                    canvas -> DocumentPagePainter.paint(page, setup, canvas, theme));
        }
        return pdf;
    }
}
