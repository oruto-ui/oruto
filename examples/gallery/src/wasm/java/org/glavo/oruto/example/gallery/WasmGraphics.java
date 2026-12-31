package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.platform.wasm.WasmImages;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.core.toast.ToastRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns asynchronous image samples across visits to the graphics page.
@NotNullByDefault
final class WasmGraphics implements GraphicsPage.ImageActions {
    /// Maximum encoded image payload accepted from picker, drops, or paste (8 MiB).
    static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    /// Shared page controls.
    private final GalleryState state;
    /// Window owning the asynchronous work.
    private final WindowHostSession session;
    /// Image snapshots shared by all presenters.
    private final DemoImageStore images;
    /// Downloads the currently displayed sample.
    private final WasmPDFExport pdf;
    /// Browser PNG sample once decoded.
    private final Signal<DemoImageStore.@Nullable CodecAsset> png = Signal.of(null);
    /// Suppresses duplicate requests while the sample is being built.
    private boolean pending;

    /// Only the latest file selection may replace the preview.
    private int request;

    /// Binds the browser codecs to one gallery window.
    WasmGraphics(GalleryState state, WindowHostSession session, DemoImageStore images, WasmPDFExport pdf) {
        this.state = state;
        this.session = session;
        this.images = images;
        this.pdf = pdf;
    }

    /// Starts the browser PNG round trip on first visit.
    WidgetSpec build() {
        if (!pending && png.peek() == null) {
            pending = true;
            int width = DemoImageStore.ARTWORK_WIDTH;
            int height = DemoImageStore.ARTWORK_HEIGHT;
            WasmImages.encodePNG(width, height, DemoImageStore.generateArtworkPixels(), encoded -> {
                if (session.runtime().isClosed()) return;
                WasmImages.decode(encoded, width * height, decoded -> {
                    pending = false;
                    if (session.runtime().isClosed()) return;
                    session.runtime().runEventBatch(() -> png.set(images.browserPNG(
                            decoded.pixels(), encoded.length, decoded.decodeMicros())));
                }, this::failed);
            }, this::failed);
        }
        return GraphicsPage.browser(state, session, this::blockUIThread, images, png, this);
    }

    /// Browsers cannot sleep on the event loop. Match the desktop stall on the browser clock.
    private void blockUIThread() {
        var host = session.platformHost();
        long start = host.nanoTime();
        while (host.nanoTime() - start < 500_000_000L) {
            // Intentionally occupy the browser's UI thread for the stress test.
        }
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

    /// Opens a local image without uploading its contents.
    @Override public void open() {
        int current = ++request;
        @Nullable var files = transfer();
        if (files == null) {
            rejected(current, "");
            return;
        }
        var openRequest = FileOpenRequest.of(state.messages().dkOpenDlg())
                .withMimeTypes("image/png", "image/jpeg", "image/webp")
                .withMaxBytes(MAX_IMAGE_BYTES);
        files.openFile(null, openRequest).whenComplete((payload, failure) -> {
            if (!active(current)) return;
            if (failure != null) rejected(current, "");
            else if (payload != null) decodePayload(current, payload);
        });
    }

    /// Decodes a dropped or pasted file with the same limits as an explicit selection.
    void open(FileTransferPayload payload) {
        decodePayload(++request, payload);
    }

    /// Reports a dropped or pasted image that exceeded limits or could not be read.
    void rejected(String name) {
        rejected(++request, name);
    }

    /// Validates the binary signature before invoking the browser image decoder.
    private void decodePayload(int current, FileTransferPayload payload) {
        String name = payload.fileName();
        byte[] bytes = payload.copyBytes();
        @Nullable var format = format(bytes);
        if (format == null) {
            rejected(current, name);
            return;
        }
        WasmImages.decode(bytes, 4_194_304, image -> {
            if (!active(current)) return;
            session.runtime().runEventBatch(() -> images.replaceImage(format, bytes.length, image.decodeMicros(),
                    image.width(), image.height(), image.pixels()));
        }, _ -> rejected(current, name));
    }

    /// A later sample selection takes precedence over pending decodes.
    @Override public void reset() {
        request++;
        images.setImported(null);
    }

    /// Exports the full image independently of preview cropping and scaling.
    @Override public void export(DemoImageStore.CodecAsset asset) {
        pdf.image(asset);
    }

    /// Identifies supported raster containers by signature, regardless of the file extension.
    private static @Nullable ImageFormat format(byte[] bytes) {
        if (bytes.length < 12) return null;
        var header = java.nio.ByteBuffer.wrap(bytes);
        if (header.getLong(0) == 0x89504e470d0a1a0aL) return ImageFormat.PNG;
        if ((header.getInt(0) >>> 8) == 0xffd8ff) return ImageFormat.JPEG;
        if (header.getInt(0) == 0x52494646 && header.getInt(8) == 0x57454250) return ImageFormat.WEBP;
        return null;
    }

    /// Ignores late callbacks after a new selection or window teardown.
    private boolean active(int current) {
        return current == request && !session.runtime().isClosed();
    }

    /// Preserves the last valid preview on read or decode failure.
    private void rejected(int current, String name) {
        if (active(current)) session.runtime().runEventBatch(() -> state.toasts.show(ToastRequest.error(
                name.isEmpty() ? state.messages().dkPickerFailed() : state.messages().dkOpenFailed(name))));
    }

    /// Keeps QOI available and allows a later visit to retry.
    private void failed(String error) {
        pending = false;
        System.err.println("PNG sample failed. " + error);
    }
}
