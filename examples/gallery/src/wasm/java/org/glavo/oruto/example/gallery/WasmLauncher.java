package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;

/// Single-canvas bootstrap for the browser-local gallery.
@NotNullByDefault
final class WasmLauncher {
    /// No instances.
    private WasmLauncher() {}

    /// Stable fallback order independent of response timing.
    private static final @Unmodifiable List<String> FONTS = List.of("NotoSansMongolian-Regular.ttf",
            "fonts/GallerySansCJK-Regular.ttf", "fonts/GallerySansArabic-Regular.ttf", "fonts/GalleryEmoji-Regular.ttf");

    /// Loads application fonts before negotiating a renderer and mounting the gallery.
    static void launch() {
        loadNext(new ArrayList<>());
    }

    /// Stops on the first missing or malformed asset.
    private static void loadNext(List<FontFace> faces) {
        String path = FONTS.get(faces.size());
        WasmResources.fetch(path, bytes -> {
            try {
                faces.add(FontFace.parse(MemorySegment.ofArray(bytes)));
            } catch (FontException _) {
                loadFailed("Invalid font data. Check " + path + ".");
                return;
            }
            if (faces.size() < FONTS.size()) loadNext(faces);
            else open(List.copyOf(faces));
        }, WasmLauncher::loadFailed);
    }

    /// Displays a failed font request in place of the canvas.
    @JS.Coerce
    @JS(args = {"message"}, value = """
            const error = document.createElement("p");
            error.setAttribute("role", "alert");
            error.textContent = "Could not load the application font. " + message;
            document.getElementById("oruto").replaceWith(error);
            """)
    private static native void loadFailed(String message);

    /// Allows explicit software rendering without requesting a GPU adapter.
    @JS.Coerce
    @JS("return new URLSearchParams(location.search).get('renderer') === 'cpu';")
    private static native boolean softwareOnly();

    /// Shares the font manager between shaping, painting and export.
    private static void open(@Unmodifiable List<FontFace> faces) {
        var tracker = new ResourceLifecycleTracker();
        var fonts = new DemoFonts(faces, tracker);
        var resources = fonts.resources(ImageResourceResolver.EMPTY);
        var canvas = WasmCanvas.open("oruto");
        var ui = new UiRuntime();
        var presenter = new WasmPresenter(canvas, resources, tracker);
        Runnable start = () -> {
            try {
                var session = new WindowHostSession(canvas.host(), canvas.window(), ui,
                        presenter, tracker, RenderThreadingMode.INLINE);
                presenter.attach(session);
                session.addCloseListener(fonts::close);
                WasmGallery.mount(session, canvas.window(), fonts, presenter, tracker);
            } catch (RuntimeException | Error failure) {
                canvas.close();
                throw failure;
            }
        };
        if (softwareOnly()) start.run();
        else presenter.requestWebGpu(start);
    }
}
