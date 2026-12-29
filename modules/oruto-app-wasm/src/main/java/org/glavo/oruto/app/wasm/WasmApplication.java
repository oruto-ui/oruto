package org.glavo.oruto.app.wasm;

import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.font.SvgGlyphRendererProvider;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.ServiceLoader;

/// One browser canvas and its application resources. All operations run on the browser thread.
/// Closing the window or leaving the page closes the application.
@NotNullByDefault
public final class WasmApplication implements AutoCloseable {
    /// Mounts application content after renderer negotiation.
    @NotNullByDefault
    @FunctionalInterface
    public interface Mount {
        /// Called once on the browser thread with the active session.
        void mount(WindowHostSession session, WindowSurface window, WasmPresenter presenter);
    }

    /// Resource lifetimes span renderer changes.
    private final ResourceLifecycleTracker tracker = new ResourceLifecycleTracker();
    /// Releases owned resources in reverse registration order.
    private final ArrayDeque<Runnable> releases = new ArrayDeque<>();
    /// Attached before GPU negotiation so closing a pending request also releases application resources.
    private @Nullable WindowHostSession session;
    /// Prevents duplicate starts and late callbacks.
    private boolean closed;

    /// Starts a new unmounted scope.
    public WasmApplication() {}

    /// Ledger for faces, images and external producers owned by this application.
    public ResourceLifecycleTracker tracker() { return tracker; }

    /// Creates an application-owned font catalog with OpenType SVG support.
    public FontManager createFontManager(SystemFontProvider provider) {
        if (closed) throw new IllegalStateException("Application closed");
        var fonts = new FontManager(provider, tracker);
        ServiceLoader.load(SvgGlyphRendererProvider.class).findFirst()
                .ifPresent(svgProvider -> fonts.setSvgGlyphRenderer(svgProvider.create()));
        onClose(fonts::close);
        return fonts;
    }

    /// Adds a release action, including during setup before the window exists.
    public void onClose(Runnable release) {
        if (closed) throw new IllegalStateException("Application closed");
        releases.push(Objects.requireNonNull(release));
    }

    /// Opens once, then calls mount after renderer selection. Use auto, cpu, webgpu or webgl2.
    /// The asset directory must end in a slash. Return to the browser after calling this method.
    public void start(String canvasId, String assetBase, String renderer, SceneRenderResources resources,
                      Mount mount) {
        if (closed || session != null) throw new IllegalStateException("Application already started or closed");
        try {
            if (!assetBase.endsWith("/")) throw new IllegalArgumentException("Missing trailing slash in asset base");
            var canvas = WasmCanvas.open(canvasId);
            onClose(canvas::close);
            var presenter = new WasmPresenter(canvas, assetBase, resources, tracker);
            var ui = new UiRuntime();
            WindowHostSession window;
            try {
                window = new WindowHostSession(canvas.host(), canvas.window(), ui, presenter, tracker,
                        RenderThreadingMode.INLINE);
            } catch (RuntimeException | Error failure) {
                ui.close();
                throw failure;
            }
            session = window;
            presenter.attach(window);
            window.addCloseListener(this::release);
            presenter.start(renderer, () -> {
                if (closed) return;
                try {
                    mount.mount(window, canvas.window(), presenter);
                } catch (RuntimeException | Error failure) {
                    abort(failure);
                    throw failure;
                }
            });
        } catch (RuntimeException | Error failure) {
            abort(failure);
            throw failure;
        }
    }

    /// Keeps the original setup failure if cleanup also fails.
    private void abort(Throwable failure) {
        try {
            close();
        } catch (RuntimeException | Error cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    /// Releases every registered resource once even when another release throws.
    private void release() {
        if (closed) return;
        closed = true;
        session = null;
        @Nullable Throwable failure = null;
        while (!releases.isEmpty()) {
            try {
                releases.pop().run();
            } catch (RuntimeException | Error error) {
                if (failure == null) failure = error;
                else if (failure != error) failure.addSuppressed(error);
            }
        }
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException error) throw error;
    }

    /// Cancels pending negotiation and closes the window, or releases an unmounted scope.
    @Override public void close() {
        if (closed) return;
        if (session == null) release();
        else session.close();
    }
}
