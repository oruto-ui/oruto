package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.print.PageSize;
import org.glavo.oruto.print.PdfDocument;
import org.glavo.oruto.print.PdfExportOptions;
import org.glavo.oruto.print.PdfMetadata;
import org.glavo.oruto.print.PdfResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.widgets.ToastRequest;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.function.Consumer;

/// Downloads single-page PDFs with the same resources used by the browser presenters.
@NotNullByDefault
final class WasmPdfExport {
    /// Current messages and notification target.
    private final GalleryState state;
    /// Shared font and image lookup.
    private final PdfResources resources;

    /// Resolves resources from the current gallery window.
    WasmPdfExport(GalleryState state, DemoFonts fonts, DemoImageStore images) {
        this.state = state;
        resources = PdfExporter.resources(fonts, images, null);
    }

    /// Exports a chart snapshot with selectable text.
    void chart(Scene scene) {
        download("oruto-chart-export.pdf", document -> document.addPage(scene));
    }

    /// Places the complete image on a matching page at 96 DPI.
    void image(DemoImageStore.CodecAsset asset) {
        var size = PageSize.ofLogicalPixels(asset.width(), asset.height());
        var bounds = new Rect(0, 0, asset.width(), asset.height());
        download("oruto-image.pdf", document -> document.addPage(size, Color.WHITE,
                canvas -> canvas.drawImage(asset.id(), bounds)));
    }

    /// Reports failures without discarding the current scene or image.
    private void download(String filename, Consumer<PdfDocument> addPage) {
        var messages = state.messages();
        try {
            var metadata = PdfMetadata.EMPTY.withTitle(messages.appTitle()).withCreator("Oruto Gallery");
            // Web Image lacks native zlib. Keep font subsetting enabled for selectable text.
            var options = new PdfExportOptions(false, true, false);
            var document = PdfDocument.create(metadata, options);
            addPage.accept(document);
            byte[] pdf = document.toByteArray(resources);
            WasmResources.download(filename, "application/pdf", pdf);
        } catch (RuntimeException failure) {
            System.err.println("PDF export failed. " + failure);
            state.toasts.show(ToastRequest.error(messages.pdfExportFailed(filename)));
            return;
        }
        state.toasts.show(ToastRequest.success(messages.pdfExported(filename)));
    }
}
