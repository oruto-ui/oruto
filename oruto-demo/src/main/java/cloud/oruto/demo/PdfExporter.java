package cloud.oruto.demo;

import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.print.PageOptions;
import cloud.oruto.print.PdfDocument;
import cloud.oruto.print.PdfImageData;
import cloud.oruto.print.PdfMetadata;
import cloud.oruto.print.PdfPixelFormat;
import cloud.oruto.print.PdfResources;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.ImageView;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.external.ExternalPixelFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts Oruto Gallery fonts, images, and external surfaces to {@link PdfResources} for vector PDF export.
@NotNullByDefault
final class PdfExporter {
    /// Utility container only.
    private PdfExporter() {}

    /// Builds a {@link PdfResources} adapter backed by the active gallery font manager, image store, and session.
    static PdfResources resources(DemoFonts fonts, DemoImageStore imageStore, @Nullable WindowHostSession session) {
        return new PdfResources(
                fonts.manager()::resolveFace,
                id -> {
                    @Nullable ImageView view = imageStore.resolve(id);
                    if (view == null) return null;
                    var fmt = view.pixelFormat() == CpuPixelFormat.BGRA8_UNORM
                            ? PdfPixelFormat.BGRA8_UNORM : PdfPixelFormat.RGBA8_UNORM;
                    return new PdfImageData(view.segment(), view.width(), view.height(), view.strideBytes(),
                            fmt, view.alphaMode() == CpuAlphaMode.PREMULTIPLIED);
                },
                id -> {
                    if (session == null) return null;
                    @Nullable ExternalPixelFrame frame = session.resolveExternalPixelFrame(id);
                    if (frame == null) return null;
                    var fmt = switch (frame.format()) {
                        case RGBA8_UNORM -> PdfPixelFormat.RGBA8_UNORM;
                        case BGRA8_UNORM -> PdfPixelFormat.BGRA8_UNORM;
                        default -> null;
                    };
                    if (fmt == null) return null;
                    return new PdfImageData(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                            fmt, frame.premultipliedAlpha());
                });
    }

    /// Exports an immutable scene snapshot to a single-page vector PDF byte array.
    static byte[] exportBytes(Scene scene, String title, DemoFonts fonts, DemoImageStore imageStore,
                              @Nullable WindowHostSession session) {
        var meta = PdfMetadata.EMPTY
                .withTitle(title)
                .withCreator("Oruto Gallery")
                .withCreationDate(Instant.now());
        return PdfDocument.create(meta)
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .toByteArray(resources(fonts, imageStore, session));
    }

    /// Exports an immutable scene snapshot to a vector PDF file on disk.
    static void exportFile(Scene scene, Path destination, String title, DemoFonts fonts, DemoImageStore imageStore,
                           @Nullable WindowHostSession session) throws IOException {
        var meta = PdfMetadata.EMPTY
                .withTitle(title)
                .withCreator("Oruto Gallery")
                .withCreationDate(Instant.now());
        PdfDocument.create(meta)
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .writeTo(destination, resources(fonts, imageStore, session));
    }
}
