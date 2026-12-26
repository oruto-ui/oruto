package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.MacosPlatformHost;
import org.glavo.oruto.webview.system.WkWebViewEngineProvider;
import org.glavo.oruto.webview.system.internal.WkWebViewEngine;

/// Standalone main-thread AppKit test.
@NotNullByDefault
public final class WkWebViewLiveTest {
    /// Static entry point.
    private WkWebViewLiveTest() {}
    /// Tests NSView lifetime and WebKit on Thread 0.
    public static void main(String[] args) {
        try (var host = new MacosPlatformHost()) {
            WebView2LiveTest.slot(host);
            if (new WkWebViewEngineProvider().isAvailable(host)) {
                WebView2LiveTest.run(host, "wkwebview", WkWebViewEngine.supportsPrivateBrowsing(),
                        WkWebViewEngine.supportsCustomSchemes());
            }
        }
    }
}
