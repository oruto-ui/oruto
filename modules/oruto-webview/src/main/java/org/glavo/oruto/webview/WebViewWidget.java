package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.NativeViewWidget;
import org.glavo.oruto.spi.nativeview.NativeViewSlotConfig;
import org.glavo.oruto.webview.spi.*;
import java.util.Objects;

/// Builds the presentation selected by the controller.
@NotNullByDefault
public final class WebViewWidget extends Component {
    /// Retained application controller.
    private final WebViewController controller;
    /// True when this widget allocated {@link #controller} and should close it on unmount.
    private final boolean ownsController;

    /// Application accelerators checked before embedded native key handling.
    private @Nullable java.util.function.Predicate<org.glavo.oruto.spi.surface.HostKeyEvent> accelerators;

    /// Configures host shortcuts before mounting.
    public WebViewWidget acceleratorPreemptor(@Nullable java.util.function.Predicate<org.glavo.oruto.spi.surface.HostKeyEvent> value) {
        checkBeforeMount();
        accelerators = value;
        return this;
    }

    /// One-shot navigation after the first layout.
    private @Nullable Runnable cancel;

    /// Uses an application-owned controller.
    public WebViewWidget(WebViewController controller) {
        this.controller = Objects.requireNonNull(controller);
        this.ownsController = false;
    }
    /// Creates an automatically selected controller owned by this widget.
    public WebViewWidget(WebViewConfig config) {
        this.controller = new WebViewController(config);
        this.ownsController = true;
    }
    /// Uses an explicit provider with a controller owned by this widget.
    public WebViewWidget(WebViewConfig config, WebViewEngineProvider provider) {
        this.controller = new WebViewController(config, provider);
        this.ownsController = true;
    }
    /// Navigation controls.
    public WebViewController controller() { return controller; }

    /// Attaches the appropriate host for the current platform.
    @Override protected Widget build(BuildContext cx) {
        var session = Objects.requireNonNull(cx.environment().get(WindowHostSession.CURRENT), "Window session required");
        var engine = controller.connect(session.platformHost());
        cx.scope().onDispose(() -> {
            if (cancel != null) cancel.run();
            cancel = null;
            if (ownsController) controller.close();
            else controller.disconnect();
        });
        if (engine instanceof OSRWebViewEngine osr) return new OSRWebViewHostWidget(controller, osr);
        if (session.nativeViews() == null) {
            controller.disconnect();
            return org.glavo.oruto.core.widgets.BoxWidget.create();
        }
        var nativeEngine = (NativeHostWebViewEngine) engine;
        return new NativeViewWidget(new NativeViewSlotConfig("WebView", controller.config.transparentBackground()))
                .acceleratorPreemptor(accelerators)
                .onAttached(handle -> {
                    nativeEngine.attach(handle);
                    cancel = session.observeEmbedding(() -> {
                        if (cancel != null) cancel.run();
                        cancel = null;
                        controller.start();
                    });
                })
                .onDetached(nativeEngine::detach);
    }
}
