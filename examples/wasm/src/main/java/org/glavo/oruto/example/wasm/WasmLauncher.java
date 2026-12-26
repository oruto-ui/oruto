package org.glavo.oruto.example.wasm;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.scene.OutlineAdapter;
import org.glavo.oruto.font.FontException;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.MemorySegment;
import java.util.function.BiConsumer;

/// Shared single-canvas bootstrap for the browser examples.
@NotNullByDefault
public final class WasmLauncher {
    /// No instances.
    private WasmLauncher() {}

    /// Delivers the window and font chain on the browser thread after loading the external font.
    public static void launch(BiConsumer<WindowHostSession, FontFallbackChain> mount) {
        WasmResources.fetch("NotoSansMongolian-Regular.ttf", bytes -> open(bytes, mount), WasmLauncher::loadFailed);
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

    /// Keeps the same face registered for layout and outline rendering.
    private static void open(byte[] bytes, BiConsumer<WindowHostSession, FontFallbackChain> mount) {
        FontFace face;
        try {
            face = FontFace.parse(MemorySegment.ofArray(bytes));
        } catch (FontException _) {
            loadFailed("Invalid font data. Check the deployed font file.");
            return;
        }
        var id = new FontResourceId(1);
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(id), () -> {});
        var resources = new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) ->
                id.equals(font) && face.emitOutline(glyph, size, true, new OutlineAdapter(sink)));
        var canvas = WasmCanvas.open("oruto");
        try {
            var presenter = SurfacePresenter.cpu(new CpuSurfacePresenter(resources, 1));
            var session = new WindowHostSession(canvas.host(), canvas.window(), new UiRuntime(),
                    presenter, tracker, RenderThreadingMode.INLINE);
            mount.accept(session, FontFallbackChain.of(new FontEntry(id, face)));
        } catch (RuntimeException | Error failure) {
            canvas.close();
            throw failure;
        }
    }
}
