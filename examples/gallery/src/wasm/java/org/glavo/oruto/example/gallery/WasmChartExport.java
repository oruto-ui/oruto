package org.glavo.oruto.example.gallery;

import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.print.PdfDocument;
import org.glavo.oruto.print.PdfExportOptions;
import org.glavo.oruto.print.PdfImageResolver;
import org.glavo.oruto.print.PdfMetadata;
import org.glavo.oruto.print.PdfResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.widgets.ToastRequest;
import org.jetbrains.annotations.NotNullByDefault;

/// Exports chart snapshots as single-page vector PDFs in the browser.
@NotNullByDefault
final class WasmChartExport {
    /// No instances.
    private WasmChartExport() {}

    /// Requests a download using the same fonts that shaped the chart labels.
    static void download(Scene scene, FontFallbackChain fonts, GalleryState state) {
        var messages = state.messages();
        String filename = "oruto-chart-export.pdf";
        try {
            var resources = new PdfResources(id -> {
                for (var font : fonts.entries()) {
                    if (font.id().equals(id)) return font.face();
                }
                return null;
            }, PdfImageResolver.EMPTY);
            var metadata = PdfMetadata.EMPTY.withTitle(messages.appTitle()).withCreator("Oruto Gallery");
            // Web Image lacks native zlib. Keep font subsetting enabled for selectable text.
            var options = new PdfExportOptions(false, true, false);
            var pdf = PdfDocument.create(metadata, options).addPage(scene).toByteArray(resources);
            WasmResources.download(filename, "application/pdf", pdf);
        } catch (RuntimeException failure) {
            System.err.println("Chart export failed. " + failure);
            state.toasts.show(ToastRequest.error(messages.pdfExportFailed(filename)));
            return;
        }
        state.toasts.show(ToastRequest.success(messages.pdfExported(filename)));
    }
}
