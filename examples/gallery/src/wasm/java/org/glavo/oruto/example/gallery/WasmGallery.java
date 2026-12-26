package org.glavo.oruto.example.gallery;

import org.glavo.oruto.app.wasm.WasmFontCatalog;
import org.glavo.oruto.app.wasm.WasmPresenter;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.ToastRequest;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.List;
import java.util.Locale;

/// Browser services for the shared gallery.
@NotNullByDefault
public final class WasmGallery {
    /// No instances.
    private WasmGallery() {}

    /// Leaves input and paint scheduling to the browser.
    public static void main(String[] args) {
        var state = new GalleryState();
        state.displayLocale(() -> Locale.forLanguageTag(language()));
        WasmLauncher.launch(state);
    }

    /// Resolves Automatic using the browser's preferred language.
    @JS.Coerce
    @JS("return navigator.language || 'en';")
    private static native String language();

    /// Adopts the canvas as the primary window and mounts the same rooms as the desktop application.
    static void mount(GalleryState state, WindowHostSession session, WindowSurface window, DemoFonts fonts,
                      WasmFontCatalog catalog, WasmPresenter presenter, ResourceLifecycleTracker tracker,
                      DemoImageStore images) {
        state.refreshText = () -> presenter.configureText(state.lcd.peek(), state.hinting.peek());
        var host = session.platformHost();
        var manager = new WindowManager(host, tracker, surface -> {
            throw new UnsupportedOperationException("The gallery owns a single browser canvas.");
        }, RenderThreadingMode.INLINE);
        var environment = GalleryShell.environment(state, fonts);
        manager.baseEnvironment(environment);
        var descriptor = new WindowDescriptor(state.messages().appTitle(), window.metrics().logicalSize(), true, false);
        manager.adopt("gallery", true, descriptor, window, session, presenter, false, null);
        var utility = new CaptureUtility(host, window, fonts, tracker, false, state);
        utility.attach(session, Runnable::run, () -> state.page.set(GalleryState.PAGE_DESKTOP));
        session.addCloseListener(utility::close);
        var picker = new WasmFontPicker(state, session, fonts, catalog);
        var choices = List.of(BackendOption.of("webgpu"), BackendOption.of("webgl2"), BackendOption.of("cpu"));
        var renderers = new GalleryShell.Renderers(id -> choices, option -> {
            presenter.select(option.id(), () ->
                    state.toasts.show(ToastRequest.warning(state.messages().switchFailed(option.label()))));
        });
        state.backendId.set(backendId(presenter));
        var pdf = new WasmPdfExport(state, fonts, images);
        var graphics = new WasmGraphics(state, session, images, pdf);
        var notes = new WasmNoteFiles(state, session);
        WasmFilePicker.bind(session, state, notes, graphics);
        var shell = new GalleryShell(state, session, window, fonts, utility, notes,
                new GalleryShell.FontActions(picker.active, picker::open, picker::load), renderers, null,
                graphics::build, pdf::chart);
        var root = Stack.create().children(shell.view(), picker.modal);
        session.setBackgroundColor(state.theme.peek().palette().canvas());
        session.mount(root, environment.with(WindowManager.CURRENT, manager));
        picker.observe(root);
        GalleryShell.observe(root, state, fonts, session, manager, picker.modal::close);
        root.mountScope().effect(() -> {
            String id = backendId(presenter);
            if (!id.equals(state.backendId.peek())) {
                session.runtime().scheduleAfterCommit(() -> state.backendId.set(id));
            }
        });
    }

    /// The software presenter remains active during an adapter request.
    private static String backendId(WasmPresenter presenter) {
        return switch (presenter.backend()) {
            case WEBGPU -> "webgpu";
            case WEBGL2 -> "webgl2";
            case CPU, REQUESTING -> "cpu";
        };
    }
}
