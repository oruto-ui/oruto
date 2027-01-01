package org.glavo.oruto.webview.system;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.webview.WebViewConfig;
import org.glavo.oruto.webview.spi.*;
import org.glavo.oruto.webview.system.internal.*;

/// Native WkWebView provider for a compatible desktop host.
@NotNullByDefault
public final class WKWebViewEngineProvider implements WebViewEngineProvider {
    /// Service provider constructor.
    public WKWebViewEngineProvider() {}
    /// Stable engine identifier.
    @Override public String id() { return "wkwebview"; }
    /// Uses a platform-owned child view.
    @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.NATIVE_VIEW_HOST; }
    /// Prefer system engines on supported desktops.
    @Override public int priority() { return 200; }
    /// Checks the platform before loading optional libraries.
    @Override public boolean isAvailable(PlatformHost host) {
        return host.name().equals("macos") && WKWebViewEngine.isAvailable();
    }
    /// Creates a detached engine.
    @Override public NativeHostWebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
        if (!isAvailable(host)) throw new UnsupportedOperationException(id());
        return new WKWebViewEngine(config, callbacks);
    }
}
