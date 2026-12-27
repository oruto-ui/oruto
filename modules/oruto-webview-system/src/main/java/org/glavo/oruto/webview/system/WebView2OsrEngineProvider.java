package org.glavo.oruto.webview.system;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.webview.WebViewConfig;
import org.glavo.oruto.webview.spi.*;
import org.glavo.oruto.webview.system.internal.*;

/// Windowless WebView2 backed by Windows Graphics Capture.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebView2OsrEngineProvider implements WebViewEngineProvider {
    /// Service provider constructor.
    public WebView2OsrEngineProvider() {}
    /// Stable engine identifier.
    @Override public String id() { return "webview2-osr"; }
    /// Composites the browser inside the scene.
    @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.EXTERNAL_SURFACE_OSR; }
    /// Keep the native presentation as the default.
    @Override public int priority() { return 190; }
    /// Checks the platform before loading optional libraries.
    @Override public boolean isAvailable(PlatformHost host) {
        if (!new WebView2EngineProvider().isAvailable(host)) return false;
        try { return WebView2Capture.supported(); }
        catch (LinkageError unavailable) { return false; }
    }
    /// Creates a detached engine.
    @Override public OsrWebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
        if (!isAvailable(host)) throw new UnsupportedOperationException(id());
        return new WebView2Offscreen(config, callbacks);
    }
}
