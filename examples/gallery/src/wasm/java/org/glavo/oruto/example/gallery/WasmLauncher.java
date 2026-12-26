package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

/// Implements the gallery's SYSTEM_REQUIRED policy before creating a canvas or renderer.
@NotNullByDefault
final class WasmLauncher {
    /// No instances.
    private WasmLauncher() {}

    /// Checks an existing grant silently. Only the page's button can initiate a permission request.
    static void launch(GalleryState state) {
        var messages = state.messages();
        if (!WasmLocalFonts.isSupported()) {
            showPrompt(messages.locale().toLanguageTag(), messages.fontAccessUnsupported(), "", true, () -> {});
            return;
        }
        query(state, false);
    }

    /// Keeps permission requests on the initiating browser event stack.
    private static void query(GalleryState state, boolean prompt) {
        WasmLocalFonts.query(prompt, entries -> {
            if (entries.isEmpty()) {
                requestAccess(state, prompt);
                return;
            }
            var catalog = new WasmFontCatalog(entries);
            catalog.loadPrimary(state.locale.peek(),
                    (family, face) -> open(state, catalog, family, face), () -> requestAccess(state, true));
        });
    }

    /// Leaves the application unmounted until access and a readable primary face are both available.
    private static void requestAccess(GalleryState state, boolean retry) {
        var m = state.messages();
        showPrompt(m.locale().toLanguageTag(), retry ? m.fontAccessFailed() : m.fontAccessRequired(),
                retry ? m.fontAccessRetry() : m.fontAccess(), retry, () -> query(state, true));
    }

    /// Uses browser text for permission instructions before Oruto has any font data.
    @JS.Coerce
    @JS(args = {"language", "message", "action", "failed", "request"}, value = """
            document.documentElement.lang = language;
            const startup = document.getElementById("startup");
            startup.dir = "auto";
            const text = document.getElementById("startup-message");
            text.dir = "auto";
            text.setAttribute("role", failed ? "alert" : "status");
            text.textContent = message;
            const progress = startup.querySelector("progress");
            progress.hidden = true;
            const button = document.getElementById("font-access");
            button.textContent = action;
            button.hidden = !action;
            button.disabled = !action;
            button.onclick = () => {
                button.disabled = true;
                button.hidden = true;
                text.removeAttribute("role");
                text.textContent = "";
                progress.hidden = false;
                request();
            };
            if (action) button.focus();
            """)
    private static native void showPrompt(String language, String message, String action, boolean failed, Runnable request);

    /// Removes the startup controls and makes the canvas keyboard-accessible.
    @JS("""
            document.getElementById("startup").remove();
            const canvas = document.getElementById("oruto");
            canvas.inert = false;
            canvas.tabIndex = 0;
            """)
    private static native void enableCanvas();

    /// Allows explicit software rendering without requesting a GPU adapter.
    @JS.Coerce
    @JS("return new URLSearchParams(location.search).get('renderer') === 'cpu';")
    private static native boolean softwareOnly();

    /// Shares the font manager between shaping, painting and export.
    private static void open(GalleryState state, WasmFontCatalog catalog, String family, FontFace face) {
        var tracker = new ResourceLifecycleTracker();
        var fonts = new DemoFonts(family, face, tracker);
        fonts.installLocalFamilies(catalog.families);
        fonts.updateLocalMetadata(family, face);
        enableCanvas();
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
                WasmGallery.mount(state, session, canvas.window(), fonts, catalog, presenter, tracker);
            } catch (RuntimeException | Error failure) {
                canvas.close();
                throw failure;
            }
        };
        if (softwareOnly()) start.run();
        else presenter.requestWebGpu(start);
    }
}
