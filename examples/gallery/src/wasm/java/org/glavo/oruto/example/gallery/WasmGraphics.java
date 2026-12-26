package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.platform.wasm.WasmImages;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns asynchronous image samples across visits to the graphics page.
@NotNullByDefault
final class WasmGraphics {
    /// Shared page controls.
    private final GalleryState state;
    /// Window owning the asynchronous work.
    private final WindowHostSession session;
    /// Image snapshots shared by all presenters.
    private final DemoImageStore images;
    /// Browser PNG sample once decoded.
    private final Signal<DemoImageStore.@Nullable CodecAsset> png = Signal.of(null);
    /// Suppresses duplicate requests while the sample is being built.
    private boolean pending;

    /// Binds the browser codecs to one gallery window.
    WasmGraphics(GalleryState state, WindowHostSession session, DemoImageStore images) {
        this.state = state;
        this.session = session;
        this.images = images;
    }

    /// Starts the browser PNG round trip on first visit.
    Widget build() {
        if (!pending && png.peek() == null) {
            pending = true;
            int width = DemoImageStore.ARTWORK_WIDTH;
            int height = DemoImageStore.ARTWORK_HEIGHT;
            WasmImages.encodePng(width, height, DemoImageStore.generateArtworkPixels(), encoded -> {
                if (session.runtime().isClosed()) return;
                WasmImages.decode(encoded, width * height, decoded -> {
                    pending = false;
                    if (session.runtime().isClosed()) return;
                    session.runtime().runEventBatch(() -> png.set(images.browserPng(
                            decoded.pixels(), encoded.length, decoded.decodeMicros())));
                }, this::failed);
            }, this::failed);
        }
        return GraphicsPage.browser(state, images, png);
    }

    /// Keeps QOI available and allows a later visit to retry.
    private void failed(String error) {
        pending = false;
        System.err.println("PNG sample failed. " + error);
    }
}
