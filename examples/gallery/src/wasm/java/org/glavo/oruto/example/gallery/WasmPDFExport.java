package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.print.PageSize;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFExportOptions;
import org.glavo.oruto.print.PDFMetadata;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.core.toast.ToastRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/// Downloads single-page PDFs with the same resources used by the browser presenters.
@NotNullByDefault
final class WasmPDFExport {
    /// Current messages and notification target.
    private final GalleryState state;
    /// Window owning the file transfer capability.
    private final WindowHostSession session;
    /// Shared font and image lookup.
    private final PDFResources resources;

    /// Resolves resources from the current gallery window.
    WasmPDFExport(GalleryState state, WindowHostSession session, DemoFonts fonts, DemoImageStore images) {
        this.state = state;
        this.session = session;
        resources = PDFExporter.resources(fonts, images, null);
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

    /// Resolves the active file transfer capability from the environment or platform host.
    private @Nullable FileTransferCapability transfer() {
        @Nullable var root = session.runtime().root();
        if (root != null) {
            @Nullable var bound = root.environment().get(Environment.FILE_TRANSFER);
            if (bound != null) return bound;
        }
        return session.platformHost().queryCapability(FileTransferCapability.class);
    }

    /// Reports failures without discarding the current scene or image.
    private void download(String filename, Consumer<PDFDocument> addPage) {
        var messages = state.messages();
        try {
            @Nullable var files = transfer();
            if (files == null) throw new IllegalStateException("File transfer capability unavailable");
            var metadata = PDFMetadata.EMPTY.withTitle(messages.appTitle()).withCreator("Oruto Gallery");
            // Web Image lacks native zlib. Keep font subsetting enabled for selectable text.
            var options = new PDFExportOptions(false, true, false);
            var document = PDFDocument.create(metadata, options);
            addPage.accept(document);
            byte[] pdf = document.toByteArray(resources);
            var request = FileSaveRequest.of(messages.appTitle(), filename, "application/pdf",
                    new FileFilter("PDF", List.of("pdf")));
            files.saveFile(null, request, pdf).whenComplete((_, failure) -> {
                if (session.runtime().isClosed()) return;
                if (failure != null) {
                    System.err.println("PDF export failed. " + failure);
                    state.toasts.show(ToastRequest.error(messages.pdfExportFailed(filename)));
                } else {
                    state.toasts.show(ToastRequest.success(messages.pdfExported(filename)));
                }
            });
        } catch (RuntimeException failure) {
            System.err.println("PDF export failed. " + failure);
            state.toasts.show(ToastRequest.error(messages.pdfExportFailed(filename)));
        }
    }
}
