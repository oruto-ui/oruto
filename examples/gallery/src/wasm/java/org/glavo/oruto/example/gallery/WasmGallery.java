package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.ToastRequest;
import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/// Browser services for the shared gallery.
@NotNullByDefault
public final class WasmGallery {
    /// No instances.
    private WasmGallery() {}

    /// Leaves input and paint scheduling to the browser.
    public static void main(String[] args) {
        WasmLauncher.launch();
    }

    /// Resolves Automatic using the browser's preferred language.
    @JS.Coerce
    @JS("return navigator.language || 'en';")
    private static native String language();

    /// Adopts the canvas as the primary window and mounts the same rooms as the desktop application.
    static void mount(WindowHostSession session, WindowSurface window, DemoFonts fonts,
                      WasmPresenter presenter, ResourceLifecycleTracker tracker) {
        var state = new GalleryState();
        state.displayLocale(() -> Locale.forLanguageTag(language()));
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
        var picker = new BrowserFonts(state, session, fonts);
        var choices = List.of(BackendOption.of("webgpu"), BackendOption.of("cpu"));
        var renderers = new GalleryShell.Renderers(id -> choices, option -> {
            if (!option.gpu()) {
                presenter.useCpu();
            } else {
                presenter.requestWebGpu(() -> {
                    if (presenter.backend() == WasmPresenter.Backend.CPU) {
                        state.toasts.show(ToastRequest.warning(state.messages().switchFailed(option.label())));
                    }
                });
            }
        });
        state.backendId.set(backendId(presenter));
        var shell = new GalleryShell(state, session, window, fonts, utility, new WasmNoteFiles(state, session),
                new GalleryShell.FontActions(picker.active, picker::open, picker::load), renderers, null,
                () -> GraphicsPage.browser(state), scene -> WasmChartExport.download(scene, fonts, state));
        var root = Stack.create().children(shell.view(), picker.modal);
        session.setBackgroundColor(state.theme.peek().palette().canvas());
        session.mount(root, environment.with(WindowManager.CURRENT, manager));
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
        return presenter.backend() == WasmPresenter.Backend.WEBGPU ? "webgpu" : "cpu";
    }

    /// Reuses the font picker inside a focus-trapping modal on the single canvas.
    @NotNullByDefault
    private static final class BrowserFonts {
        /// Current preferences and text.
        private final GalleryState state;
        /// Rejects late file callbacks after the canvas closes.
        private final WindowHostSession session;
        /// Font catalog shared by all rooms.
        private final DemoFonts fonts;
        /// Trigger highlighted while the picker is open.
        private final Signal<@Nullable Widget> active = Signal.of(null);
        /// Content for the current trigger.
        private @Nullable Widget content;
        /// Inline substitute for the host popup.
        private final Modal modal = Modal.of(() -> Objects.requireNonNull(content)).framed(false)
                .maxWidth(360).maxHeight(408);

        /// Binds the picker to the lifetime of this window.
        BrowserFonts(GalleryState state, WindowHostSession session, DemoFonts fonts) {
            this.state = state;
            this.session = session;
            this.fonts = fonts;
        }

        /// Displays the catalog for the given UI, editor or specimen selector.
        void open(Widget owner, FontPicker.Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect) {
            var view = FontPicker.buildPopupContent(state, fonts, mode, selected, onSelect,
                    () -> load(onSelect), modal::close, () -> session.runtime().scheduleAfterCommit(() -> {
                        if (active.peek() == owner) {
                            active.set(null);
                            content = null;
                        }
                    }));
            content = Box.create().size(360, 408).child(view.root());
            active.set(owner);
            modal.title(state.messages().menuFont()).open();
        }

        /// Reads local fonts only after an explicit file selection.
        void load(Consumer<String> onLoaded) {
            WasmFilePicker.open(".ttf,.otf,.ttc,.otc", (name, bytes) -> {
                if (session.runtime().isClosed()) return;
                session.runtime().runEventBatch(() -> {
                    try {
                        var families = fonts.loadFontBytes(bytes, name);
                        state.fontCatalogRevision.inc();
                        onLoaded.accept(families.getFirst());
                        state.notifyUser(state.messages().fontLoaded(families.getFirst(), families.size()));
                    } catch (RuntimeException _) {
                        state.notifyUser(state.messages().fontLoadFailed(name));
                    }
                });
            }, () -> {}, name -> {
                if (!session.runtime().isClosed()) state.notifyUser(state.messages().fontLoadFailed(name));
            });
        }
    }
}
