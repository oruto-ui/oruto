package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.print.PageOptions;
import org.glavo.oruto.print.PDFDocument;
import org.glavo.oruto.print.PDFImageData;
import org.glavo.oruto.print.PDFMetadata;
import org.glavo.oruto.print.PDFPixelFormat;
import org.glavo.oruto.print.PDFResources;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts Oruto Gallery fonts, images, and external surfaces to {@link PDFResources} for vector PDF export.
@NotNullByDefault
final class PdfExporter {
    /// Utility container only.
    private PdfExporter() {}

    /// Builds a {@link PDFResources} adapter backed by the active gallery font manager, image store, and session.
    static PDFResources resources(DemoFonts fonts, DemoImageStore imageStore, @Nullable WindowHostSession session) {
        return new PDFResources(
                fonts.manager()::resolveFace,
                id -> {
                    @Nullable SceneImageView view = imageStore.resolve(id);
                    if (view == null) return null;
                    var fmt = view.pixelFormat() == ScenePixelFormat.BGRA8_UNORM
                            ? PDFPixelFormat.BGRA8_UNORM : PDFPixelFormat.RGBA8_UNORM;
                    return new PDFImageData(view.segment(), view.width(), view.height(), view.strideBytes(),
                            fmt, view.alphaMode() == SceneAlphaMode.PREMULTIPLIED);
                },
                id -> {
                    if (session == null) return null;
                    @Nullable ExternalPixelFrame frame = session.resolveExternalPixelFrame(id);
                    if (frame == null) return null;
                    var fmt = switch (frame.format()) {
                        case RGBA8_UNORM -> PDFPixelFormat.RGBA8_UNORM;
                        case BGRA8_UNORM -> PDFPixelFormat.BGRA8_UNORM;
                        default -> null;
                    };
                    if (fmt == null) return null;
                    return new PDFImageData(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                            fmt, frame.premultipliedAlpha());
                },
                fonts.manager().colorResolver());
    }

    /// Exports an immutable scene snapshot to a vector PDF file on disk.
    static void exportFile(Scene scene, Path destination, String title, DemoFonts fonts, DemoImageStore imageStore,
                           @Nullable WindowHostSession session) throws IOException {
        var meta = PDFMetadata.EMPTY
                .withTitle(title)
                .withCreator("Oruto Gallery")
                .withCreationDate(Instant.now());
        PDFDocument.create(meta)
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .writeTo(destination, resources(fonts, imageStore, session));
    }
}
