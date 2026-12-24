package cloud.oruto.webview;

import org.jetbrains.annotations.*;
import cloud.oruto.core.component.*;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.widgets.NativeViewWidget;
import cloud.oruto.spi.nativeview.NativeViewSlotConfig;
import cloud.oruto.webview.spi.*;
import java.util.Objects;

/// Builds the presentation selected by the controller.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebViewWidget extends Component {
    /// Retained application controller.
    private final WebViewController controller;

    /// One-shot navigation after the first layout.
    private @Nullable Runnable cancel;

    /// Uses an application-owned controller.
    public WebViewWidget(WebViewController controller) { this.controller = Objects.requireNonNull(controller); }
    /// Creates an automatically selected controller.
    public WebViewWidget(WebViewConfig config) { this(new WebViewController(config)); }
    /// Uses an explicit provider.
    public WebViewWidget(WebViewConfig config, WebViewEngineProvider provider) {
        this(new WebViewController(config, provider));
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
            controller.disconnect();
        });
        if (engine instanceof OsrWebViewEngine osr) return new OsrWebViewHost(controller, osr);
        var nativeEngine = (NativeHostWebViewEngine) engine;
        return new NativeViewWidget(new NativeViewSlotConfig("WebView", controller.config.transparentBackground()))
                .onAttached(handle -> { nativeEngine.attach(handle);
                    cancel = session.observeEmbedding(() -> {
                        if (cancel != null) cancel.run();
                        cancel = null;
                        controller.start();
                    }); })
                .onDetached(nativeEngine::detach);
    }
}
