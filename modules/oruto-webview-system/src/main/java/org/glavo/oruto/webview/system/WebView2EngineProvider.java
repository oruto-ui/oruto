package org.glavo.oruto.webview.system;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.webview.WebViewConfig;
import org.glavo.oruto.webview.spi.*;
import org.glavo.oruto.webview.system.internal.*;

/// Native WebView2 provider for a compatible desktop host.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebView2EngineProvider implements WebViewEngineProvider {
    /// Service provider constructor.
    public WebView2EngineProvider() {}
    /// Stable engine identifier.
    @Override public String id() { return "webview2"; }
    /// Uses a platform-owned child view.
    @Override public WebViewPresentationMode presentationMode() { return WebViewPresentationMode.NATIVE_VIEW_HOST; }
    /// Prefer system engines on supported desktops.
    @Override public int priority() { return 200; }
    /// Checks the platform before loading optional libraries.
    @Override public boolean isAvailable(PlatformHost host) {
        return java.lang.foreign.ValueLayout.ADDRESS.byteSize() == 8 && host.name().equals("Win32") && WebView2Locator.locateRuntime() != null;
    }
    /// Creates a detached engine.
    @Override public NativeHostWebViewEngine create(WebViewConfig config, PlatformHost host, WebViewHostCallbacks callbacks) {
        if (!isAvailable(host)) throw new UnsupportedOperationException(id());
        return new WebView2Engine.Native(config, callbacks);
    }
}
