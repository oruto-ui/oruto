package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.MacOSPlatformHost;
import org.glavo.oruto.webview.system.WKWebViewEngineProvider;
import org.glavo.oruto.webview.system.internal.WKWebViewEngine;

/// Standalone main-thread AppKit test.
@NotNullByDefault
public final class WkWebViewLiveTest {
    /// Static entry point.
    private WkWebViewLiveTest() {}
    /// Tests NSView lifetime and WebKit on Thread 0.
    public static void main(String[] args) {
        try (var host = new MacOSPlatformHost()) {
            WebView2LiveTest.slot(host);
            if (new WKWebViewEngineProvider().isAvailable(host)) {
                WebView2LiveTest.run(host, "wkwebview", WKWebViewEngine.supportsPrivateBrowsing(),
                        WKWebViewEngine.supportsCustomSchemes());
            }
        }
    }
}
