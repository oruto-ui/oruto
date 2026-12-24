package cloud.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.platform.macos.MacosPlatformHost;

/// Standalone main-thread AppKit test.
@NotNullByDefault
public final class WkWebViewLiveTest {
    /// Static entry point.
    private WkWebViewLiveTest() {}
    /// Tests NSView lifetime and WebKit on Thread 0.
    public static void main(String[] args) {
        try (var host = new MacosPlatformHost()) {
            WebView2LiveTest.slot(host);
            WebView2LiveTest.run(host, "wkwebview");
        }
    }
}
