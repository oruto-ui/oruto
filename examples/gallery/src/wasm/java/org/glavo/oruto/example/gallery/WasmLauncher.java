package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.platform.wasm.WasmFontPolicy;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

/// Applies the distribution font policy before creating a canvas or renderer.
@NotNullByDefault
final class WasmLauncher {
    /// No instances.
    private WasmLauncher() {}

    /// The build selects a policy and packages only the files it permits.
    @JS.Coerce
    @JS("return document.documentElement.dataset.fontPolicy;")
    private static native String fontPolicy();

    /// Never prompts on startup. Optional system access remains available in the font picker.
    static void launch(GalleryState state) {
        var policy = WasmFontPolicy.valueOf(fontPolicy());
        var catalog = new WasmFontCatalog(policy);
        if (policy.allowsSystemFonts() && WasmLocalFonts.isSupported()) {
            query(state, catalog, false);
        } else if (policy.allowsBundledFonts()) {
            start(state, catalog);
        } else {
            var messages = state.messages();
            showPrompt(messages.locale().toLanguageTag(), messages.fontAccessUnsupported(), "", true, () -> {});
        }
    }

    /// Keeps explicit permission requests on the initiating browser event stack.
    private static void query(GalleryState state, WasmFontCatalog catalog, boolean prompt) {
        WasmLocalFonts.query(prompt, entries -> {
            if (entries.isEmpty() && !catalog.policy.allowsBundledFonts()) {
                requestAccess(state, prompt);
                return;
            }
            catalog.install(entries);
            start(state, catalog);
        });
    }

    /// Tries authorized UI families first, then the primary application face when available.
    private static void start(GalleryState state, WasmFontCatalog catalog) {
        catalog.loadPrimary(state.locale.peek(), (family, face) -> open(state, catalog, family, face), () -> {
            if (!catalog.policy.allowsBundledFonts()) {
                requestAccess(state, true);
                return;
            }
            var m = state.messages();
            showPrompt(m.locale().toLanguageTag(), m.fontLoadFailed("NotoSansMongolian-Regular.ttf"),
                    m.fontAccessRetry(), true, () -> start(state, catalog));
        });
    }

    /// Keeps a system-only application on the startup page until it has a usable font.
    private static void requestAccess(GalleryState state, boolean retry) {
        var m = state.messages();
        showPrompt(m.locale().toLanguageTag(), retry ? m.fontAccessFailed() : m.fontAccessRequired(),
                retry ? m.fontAccessRetry() : m.fontAccess(), retry,
                () -> query(state, new WasmFontCatalog(WasmFontPolicy.SYSTEM_REQUIRED), true));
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

    /// Chooses the initial renderer independently of the font policy.
    @JS.Coerce
    @JS("return new URLSearchParams(location.search).get('renderer') || 'auto';")
    private static native String renderer();

    /// Shares the font manager between shaping, painting and export.
    private static void open(GalleryState state, WasmFontCatalog catalog, String family, FontFace face) {
        var tracker = new ResourceLifecycleTracker();
        var fonts = new DemoFonts(family, face, tracker);
        catalog.publish(fonts);
        fonts.updateLocalMetadata(family, face);
        enableCanvas();
        var images = new DemoImageStore(tracker, ImageResourceResolver.EMPTY);
        var resources = fonts.resources(images);
        var canvas = WasmCanvas.open("oruto");
        var ui = new UiRuntime();
        var presenter = new WasmPresenter(canvas, resources, tracker);
        Runnable start = () -> {
            try {
                var session = new WindowHostSession(canvas.host(), canvas.window(), ui,
                        presenter, tracker, RenderThreadingMode.INLINE);
                presenter.attach(session);
                session.addCloseListener(fonts::close);
                session.addCloseListener(images::close);
                WasmGallery.mount(state, session, canvas.window(), fonts, catalog, presenter, tracker, images);
            } catch (RuntimeException | Error failure) {
                canvas.close();
                throw failure;
            }
        };
        presenter.start(renderer(), start);
    }
}
